package com.fluidflow.app.render

import android.content.Context
import android.opengl.GLSurfaceView

/**
 * Full-screen OpenGL ES 3.0 surface that hosts the fluid simulation canvas.
 *
 * The view owns no simulation state. It prepares the EGL context and forwards
 * lifecycle, size and input events to [FluidRenderer], which performs all GPU
 * work on the GL thread.
 */
class FluidSurfaceView(context: Context) : GLSurfaceView(context) {

    internal val renderer = FluidRenderer()

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        isFocusable = true
        isFocusableInTouchMode = true
        setWillNotDraw(true)
    }

    /** Releases GPU resources. Call from the owning activity's onDestroy. */
    fun release() {
        queueEvent { renderer.release() }
    }
}
