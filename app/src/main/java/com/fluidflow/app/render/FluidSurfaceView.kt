package com.fluidflow.app.render

import android.content.Context
import android.opengl.GLSurfaceView
import android.util.Log
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Full-screen OpenGL ES 3.0 surface that hosts the fluid simulation canvas.
 *
 * The view itself owns no simulation state. It prepares the EGL context and
 * forwards lifecycle and size information to its renderer so that GPU
 * resources can be created and released at the right times.
 */
class FluidSurfaceView(context: Context) : GLSurfaceView(context) {

    private val renderer = FluidRenderer()

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        isFocusable = true
        isFocusableInTouchMode = true
    }

    /** Releases GPU resources. Call from the owning activity's onDestroy. */
    fun release() {
        queueEvent { renderer.release() }
    }

    /**
     * Minimal renderer for the Step 1 foundation: it opens a GLES 3.0 context
     * and clears the canvas to the app's dark background colour.
     */
    private class FluidRenderer : Renderer {

        @Volatile
        private var released = false

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            val version = android.opengl.GLES30.glGetString(android.opengl.GLES30.GL_VERSION)
            Log.i(TAG, "OpenGL ES context created: $version")
            android.opengl.GLES30.glClearColor(0.027f, 0.035f, 0.055f, 1f)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            android.opengl.GLES30.glViewport(0, 0, width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            if (released) return
            android.opengl.GLES30.glClear(android.opengl.GLES30.GL_COLOR_BUFFER_BIT)
        }

        fun release() {
            released = true
        }
    }

    private companion object {
        const val TAG = "FluidSurfaceView"
    }
}
