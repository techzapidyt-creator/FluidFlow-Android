package com.fluidflow.app.render

import android.content.Context
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import com.fluidflow.app.interaction.FluidInteractionController
import com.fluidflow.app.interaction.InteractionState

/**
 * Full-screen OpenGL ES 3.0 surface that hosts the fluid simulation canvas.
 *
 * Touch input is interpreted by [FluidInteractionController] on the UI thread
 * and forwarded to [FluidRenderer] as GL-thread commands. The solver advances
 * only while the user is touching; on release the velocity field is cleared so
 * no autonomous motion can continue.
 */
class FluidSurfaceView(context: Context) : GLSurfaceView(context) {

    internal val renderer = FluidRenderer()

    private val controller = FluidInteractionController()

    /** Reports IDLE / TOUCHING / RELEASED to the UI. */
    var onInteractionStateChanged: ((InteractionState) -> Unit)? = null

    private var paused = false
    private var settleAction: Runnable? = null

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        isFocusable = true
        isFocusableInTouchMode = true
    }

    val isPaused: Boolean
        get() = paused

    fun setPaused(value: Boolean) {
        if (paused == value) return
        paused = value
        renderer.paused = value
        if (value) {
            // Freeze immediately: end any gesture and drop residual velocity.
            controller.onUp()
            controller.onFrame()
            renderer.enqueue(RenderCommand.StopInput(clearVelocity = true))
            settleAction?.let { removeCallbacks(it) }
            settleAction = null
            onInteractionStateChanged?.invoke(InteractionState.IDLE)
        }
    }

    fun setBrushRadius(radiusUv: Float) {
        controller.brushRadius = radiusUv
    }

    fun setSensitivity(multiplier: Float) {
        controller.sensitivity = multiplier
    }

    fun setBrushColor(argb: Int) {
        val red = ((argb shr 16) and 0xFF) / 255f
        val green = ((argb shr 8) and 0xFF) / 255f
        val blue = (argb and 0xFF) / 255f
        // Slight gamma lift keeps the dye vivid against the dark background.
        brushColor = floatArrayOf(
            Math.pow(red.toDouble(), 1.6).toFloat(),
            Math.pow(green.toDouble(), 1.6).toFloat(),
            Math.pow(blue.toDouble(), 1.6).toFloat()
        )
    }

    private var brushColor = floatArrayOf(0.09f, 0.71f, 1f)

    /** Clears the canvas and returns the interaction to IDLE. */
    fun resetCanvas() {
        controller.reset()
        renderer.enqueue(RenderCommand.Reset)
        settleAction?.let { removeCallbacks(it) }
        settleAction = null
        onInteractionStateChanged?.invoke(InteractionState.IDLE)
    }

    /** Releases GPU resources. Call from the owning activity's onDestroy. */
    fun release() {
        queueEvent { renderer.release() }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        controller.aspect = if (h == 0) 1f else w.toFloat() / h.toFloat()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (paused) return true
        val width = width.toFloat()
        val height = height.toFloat()
        if (width <= 0f || height <= 0f) return true

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                settleAction?.let { removeCallbacks(it) }
                settleAction = null
                emit(controller.onDown(uvX(event.x, width), uvY(event.y, height), event.eventTime))
                onInteractionStateChanged?.invoke(InteractionState.TOUCHING)
            }

            MotionEvent.ACTION_MOVE -> {
                // Historical samples keep fast drags smooth instead of dotted.
                for (index in 0 until event.historySize) {
                    emit(
                        controller.onMove(
                            uvX(event.getHistoricalX(index), width),
                            uvY(event.getHistoricalY(index), height),
                            event.getHistoricalEventTime(index)
                        )
                    )
                }
                emit(controller.onMove(uvX(event.x, width), uvY(event.y, height), event.eventTime))
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                controller.onUp()
                renderer.enqueue(RenderCommand.StopInput(clearVelocity = true))
                onInteractionStateChanged?.invoke(InteractionState.RELEASED)
                scheduleSettle()
            }
        }
        return true
    }

    private fun scheduleSettle() {
        val action = Runnable {
            controller.onFrame()
            settleAction = null
            onInteractionStateChanged?.invoke(controller.state)
        }
        settleAction = action
        postDelayed(action, RELEASE_DISPLAY_MS)
    }

    private fun emit(samples: List<com.fluidflow.app.interaction.SplatSample>) {
        samples.forEachIndexed { index, sample ->
            // Velocity is injected once per event at the newest position, while
            // dye covers every interpolated step so the trail stays continuous.
            val injectVelocity = index == samples.lastIndex
            renderer.enqueue(
                RenderCommand.Splat(
                    x = sample.x,
                    y = sample.y,
                    dx = if (injectVelocity) sample.dx else 0f,
                    dy = if (injectVelocity) sample.dy else 0f,
                    radius = sample.radius,
                    color = brushColor
                )
            )
        }
    }

    private fun uvX(x: Float, width: Float): Float = (x / width).coerceIn(0f, 1f)

    private fun uvY(y: Float, height: Float): Float = (1f - y / height).coerceIn(0f, 1f)

    private companion object {
        const val RELEASE_DISPLAY_MS = 450L
    }
}
