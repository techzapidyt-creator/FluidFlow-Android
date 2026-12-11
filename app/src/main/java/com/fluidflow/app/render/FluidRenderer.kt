package com.fluidflow.app.render

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.Log
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/** Commands passed from the UI thread to the GL thread. */
internal sealed interface RenderCommand {
    data class Splat(
        val x: Float,
        val y: Float,
        val dx: Float,
        val dy: Float,
        val radius: Float,
        val color: FloatArray
    ) : RenderCommand

    /** Stops input and freezes the velocity field. */
    data class StopInput(val clearVelocity: Boolean) : RenderCommand

    data object Reset : RenderCommand
}

/**
 * Owns the fluid simulation and draws it to the window.
 *
 * Input commands are queued from the UI thread and consumed at the start of a
 * frame, so no simulation work happens outside the GL thread. The solver only
 * steps while the user is actively touching the canvas; after release the
 * velocity field is cleared and the dye is displayed unchanged.
 */
internal class FluidRenderer : GLSurfaceView.Renderer {

    private var simulation: FluidSimulation? = null
    private var displayProgram: ShaderProgram? = null
    private var displayQuad: FullScreenQuad? = null

    private var surfaceWidth = 1
    private var surfaceHeight = 1
    private var lastFrameNanos = 0L

    private val lock = Any()
    private val pendingCommands = ArrayDeque<RenderCommand>()

    @Volatile
    var paused = false

    @Volatile
    private var released = false

    /** True while the pointer is down and the solver should advance. */
    private var inputActive = false

    fun enqueue(command: RenderCommand) {
        synchronized(lock) { pendingCommands.addLast(command) }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        if (released) return
        simulation?.release()
        displayProgram?.release()
        displayQuad?.release()

        simulation = FluidSimulation()
        displayProgram = ShaderProgram(Shaders.VERTEX, Shaders.DISPLAY)
        displayQuad = FullScreenQuad()

        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        lastFrameNanos = 0L
        // A fresh context must never inherit a running pointer state.
        inputActive = false

        val version = GLES30.glGetString(GLES30.GL_VERSION)
        val halfFloat = GLES30.glGetString(GLES30.GL_EXTENSIONS)
            ?.contains("GL_EXT_color_buffer_half_float") == true
        Log.i(TAG, "GL context ready ($version), half-float targets: $halfFloat")
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        if (released) return
        surfaceWidth = width.coerceAtLeast(1)
        surfaceHeight = height.coerceAtLeast(1)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        simulation?.resize(surfaceWidth, surfaceHeight)
        lastFrameNanos = 0L
    }

    override fun onDrawFrame(gl: GL10?) {
        if (released) return
        val sim = simulation ?: return

        val commands = synchronized(lock) {
            if (pendingCommands.isEmpty()) {
                emptyList()
            } else {
                val copy = pendingCommands.toList()
                pendingCommands.clear()
                copy
            }
        }
        for (command in commands) {
            when (command) {
                is RenderCommand.Splat -> {
                    sim.splat(
                        command.x, command.y, command.dx, command.dy,
                        command.color, command.radius
                    )
                    inputActive = true
                }

                is RenderCommand.StopInput -> {
                    inputActive = false
                    if (command.clearVelocity) sim.clearVelocity()
                    lastFrameNanos = 0L
                }

                RenderCommand.Reset -> {
                    sim.reset()
                    lastFrameNanos = 0L
                }
            }
        }

        if (sim.isReady && inputActive && !paused) {
            val now = System.nanoTime()
            val dt = if (lastFrameNanos == 0L) {
                1f / 60f
            } else {
                (now - lastFrameNanos) / 1_000_000_000f
            }
            lastFrameNanos = now
            sim.step(dt)
        } else {
            lastFrameNanos = 0L
        }

        drawFrame(sim)
    }

    private fun drawFrame(sim: FluidSimulation) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, surfaceWidth, surfaceHeight)
        GLES30.glClearColor(0.012f, 0.016f, 0.026f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

        val program = displayProgram ?: return
        val quad = displayQuad ?: return
        program.use()
        sim.bindDyeTexture(0)
        program.setInt("uTexture", 0)
        quad.draw()
    }

    fun release() {
        released = true
        simulation?.release()
        simulation = null
        displayProgram?.release()
        displayProgram = null
        displayQuad?.release()
        displayQuad = null
    }

    private companion object {
        const val TAG = "FluidRenderer"
    }
}
