package com.fluidflow.app.render

import android.opengl.GLES30
import android.util.Log
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * GPU stable-fluids solver.
 *
 * The fields live in half-float textures:
 *  - velocity (RG16F packed in RGBA16F) and dye (RGBA16F), both ping-ponged
 *  - divergence, curl and pressure (single / ping-pong scalar targets)
 *
 * All work happens on the GL thread. Call [resize] when the surface changes
 * and [release] when the context goes away.
 */
internal class FluidSimulation {

    private val quad = FullScreenQuad()

    private val splatProgram = ShaderProgram(Shaders.VERTEX, Shaders.SPLAT)
    private val advectionProgram = ShaderProgram(Shaders.VERTEX, Shaders.ADVECTION)
    private val divergenceProgram = ShaderProgram(Shaders.VERTEX, Shaders.DIVERGENCE)
    private val curlProgram = ShaderProgram(Shaders.VERTEX, Shaders.CURL)
    private val vorticityProgram = ShaderProgram(Shaders.VERTEX, Shaders.VORTICITY)
    private val pressureProgram = ShaderProgram(Shaders.VERTEX, Shaders.PRESSURE)
    private val gradientProgram = ShaderProgram(Shaders.VERTEX, Shaders.GRADIENT_SUBTRACT)

    private var velocity = PingPongField(1, 1)
    private var dye = PingPongField(1, 1)
    private var pressure = PingPongField(1, 1)
    private val divergence = FrameBuffer(1, 1)
    private val curl = FrameBuffer(1, 1)

    var isReady = false
        private set

    var surfaceWidth = 0
        private set
    var surfaceHeight = 0
        private set

    val aspectRatio: Float
        get() = if (surfaceHeight == 0) 1f else surfaceWidth.toFloat() / surfaceHeight

    /** Creates or resizes every field to match the given surface size. */
    fun resize(screenWidth: Int, screenHeight: Int) {
        if (screenWidth <= 0 || screenHeight <= 0) return
        if (screenWidth == surfaceWidth && screenHeight == surfaceHeight && isReady) return

        surfaceWidth = screenWidth
        surfaceHeight = screenHeight

        val (simWidth, simHeight) = resolutionFor(screenWidth, screenHeight, FluidConfig.SIM_RESOLUTION)
        val (dyeWidth, dyeHeight) = resolutionFor(screenWidth, screenHeight, FluidConfig.DYE_RESOLUTION)

        velocity.resize(simWidth, simHeight)
        divergence.resize(simWidth, simHeight)
        curl.resize(simWidth, simHeight)
        pressure.resize(simWidth, simHeight)
        dye.resize(dyeWidth, dyeHeight)

        isReady = true
        // Fresh textures contain undefined data; start from a clean, dark canvas.
        clearVelocity()
        dye.read.clear()
        dye.write.clear()
        Log.i(TAG, "Simulation ready: velocity ${simWidth}x$simHeight, dye ${dyeWidth}x$dyeHeight")
    }

    /**
     * Injects dye and velocity at a normalised position.
     *
     * @param x horizontal position in UV space (0..1)
     * @param y vertical position in UV space (0..1, bottom-up)
     * @param dx horizontal velocity in UV units per second
     * @param dy vertical velocity in UV units per second
     * @param color linear RGB dye colour
     * @param radius brush radius in UV units
     */
    fun splat(
        x: Float,
        y: Float,
        dx: Float,
        dy: Float,
        color: FloatArray,
        radius: Float
    ) {
        if (!isReady) return
        val safeRadius = max(radius, 1e-4f)
        val luminance = color[0] * 0.2126f + color[1] * 0.7152f + color[2] * 0.0722f
        val dyeStrength = 0.10f + 0.20f * luminance

        // Velocity field.
        splatProgram.use()
        setTexelSize(splatProgram, velocity.read)
        splatProgram.setFloat("uAspect", aspectRatio)
        splatProgram.setVec3("uColor", dx, dy, 0f)
        splatProgram.setVec2("uPoint", x, y)
        splatProgram.setFloat("uRadius", safeRadius * safeRadius)
        velocity.read.bindTexture(0)
        splatProgram.setInt("uTarget", 0)
        renderInto(splatProgram, velocity.write)
        velocity.swap()

        // Dye field.
        splatProgram.use()
        setTexelSize(splatProgram, dye.read)
        splatProgram.setFloat("uAspect", aspectRatio)
        splatProgram.setVec3(
            "uColor",
            color[0] * dyeStrength,
            color[1] * dyeStrength,
            color[2] * dyeStrength
        )
        splatProgram.setVec2("uPoint", x, y)
        splatProgram.setFloat("uRadius", safeRadius * safeRadius)
        dye.read.bindTexture(0)
        splatProgram.setInt("uTarget", 0)
        renderInto(splatProgram, dye.write)
        dye.swap()
    }

    /** Advances the simulation by [dt] seconds. */
    fun step(dt: Float) {
        if (!isReady || dt <= 0f) return
        val delta = dt.coerceIn(0.001f, FluidConfig.MAX_DT)

        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)

        // Vorticity confinement: compute curl, then apply the confinement force.
        curlProgram.use()
        setTexelSize(curlProgram, velocity.read)
        velocity.read.bindTexture(0)
        curlProgram.setInt("uVelocity", 0)
        renderInto(curlProgram, curl)

        vorticityProgram.use()
        setTexelSize(vorticityProgram, velocity.read)
        vorticityProgram.setFloat("uCurlStrength", FluidConfig.CURL_STRENGTH)
        vorticityProgram.setFloat("uDt", delta)
        velocity.read.bindTexture(0)
        vorticityProgram.setInt("uVelocity", 0)
        curl.bindTexture(1)
        vorticityProgram.setInt("uCurl", 1)
        renderInto(vorticityProgram, velocity.write)
        velocity.swap()

        // Divergence of the velocity field.
        divergenceProgram.use()
        setTexelSize(divergenceProgram, velocity.read)
        velocity.read.bindTexture(0)
        divergenceProgram.setInt("uVelocity", 0)
        renderInto(divergenceProgram, divergence)

        // Clear pressure, then relax the Poisson equation.
        pressure.read.clear()
        pressure.write.clear()
        pressureProgram.use()
        setTexelSize(pressureProgram, pressure.read)
        pressureProgram.setInt("uDivergence", 1)
        divergence.bindTexture(1)
        repeat(FluidConfig.PRESSURE_ITERATIONS) {
            pressure.read.bindTexture(0)
            pressureProgram.setInt("uPressure", 0)
            renderInto(pressureProgram, pressure.write)
            pressure.swap()
        }

        // Subtract the pressure gradient to make the field divergence free.
        gradientProgram.use()
        setTexelSize(gradientProgram, velocity.read)
        pressure.read.bindTexture(0)
        gradientProgram.setInt("uPressure", 0)
        velocity.read.bindTexture(1)
        gradientProgram.setInt("uVelocity", 1)
        renderInto(gradientProgram, velocity.write)
        velocity.swap()

        // Advect velocity, then dye, through the velocity field.
        advectVelocity(delta)
        advectDye(delta)
    }

    private fun advectVelocity(dt: Float) {
        advectionProgram.use()
        setTexelSize(advectionProgram, velocity.read)
        advectionProgram.setVec2(
            "uVelocityTexelSize",
            1f / velocity.read.width,
            1f / velocity.read.height
        )
        advectionProgram.setFloat("uDt", dt)
        advectionProgram.setFloat("uDissipation", FluidConfig.VELOCITY_DISSIPATION)
        velocity.read.bindTexture(0)
        advectionProgram.setInt("uVelocity", 0)
        velocity.read.bindTexture(1)
        advectionProgram.setInt("uSource", 1)
        renderInto(advectionProgram, velocity.write)
        velocity.swap()
    }

    private fun advectDye(dt: Float) {
        advectionProgram.use()
        setTexelSize(advectionProgram, dye.read)
        advectionProgram.setVec2(
            "uVelocityTexelSize",
            1f / velocity.read.width,
            1f / velocity.read.height
        )
        advectionProgram.setFloat("uDt", dt)
        advectionProgram.setFloat("uDissipation", FluidConfig.DYE_DISSIPATION)
        velocity.read.bindTexture(0)
        advectionProgram.setInt("uVelocity", 0)
        dye.read.bindTexture(1)
        advectionProgram.setInt("uSource", 1)
        renderInto(advectionProgram, dye.write)
        dye.swap()
    }

    /** Binds the dye texture for the display pass. */
    fun bindDyeTexture(unit: Int) {
        dye.read.bindTexture(unit)
    }

    /** Drops all velocity so the fluid stops moving immediately. */
    fun clearVelocity() {
        if (!isReady) return
        velocity.read.clear()
        velocity.write.clear()
        pressure.read.clear()
        pressure.write.clear()
        divergence.clear()
        curl.clear()
    }

    /** Drops velocity and dye, leaving an empty canvas. */
    fun reset() {
        if (!isReady) return
        clearVelocity()
        dye.read.clear()
        dye.write.clear()
    }

    fun release() {
        velocity.release()
        dye.release()
        pressure.release()
        divergence.release()
        curl.release()
        quad.release()
        splatProgram.release()
        advectionProgram.release()
        divergenceProgram.release()
        curlProgram.release()
        vorticityProgram.release()
        pressureProgram.release()
        gradientProgram.release()
        isReady = false
    }

    private fun setTexelSize(program: ShaderProgram, field: FrameBuffer) {
        program.setVec2("uTexelSize", 1f / field.width, 1f / field.height)
    }

    private fun renderInto(program: ShaderProgram, target: FrameBuffer) {
        target.begin()
        program.use()
        quad.draw()
    }

    private fun resolutionFor(width: Int, height: Int, target: Int): Pair<Int, Int> {
        val aspect = width.toFloat() / height.toFloat()
        return if (aspect >= 1f) {
            target to max(1, (target / aspect).roundToInt())
        } else {
            max(1, (target * aspect).roundToInt()) to target
        }
    }

    /** A pair of framebuffers used as read/write for a field. */
    private class PingPongField(width: Int, height: Int) {
        var read = FrameBuffer(width, height)
        var write = FrameBuffer(width, height)

        fun resize(width: Int, height: Int) {
            read.resize(width, height)
            write.resize(width, height)
        }

        fun swap() {
            val previousRead = read
            read = write
            write = previousRead
        }

        fun release() {
            read.release()
            write.release()
        }
    }

    private companion object {
        const val TAG = "FluidSimulation"
    }
}
