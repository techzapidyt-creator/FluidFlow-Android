package com.fluidflow.app.render

import android.content.Context
import android.opengl.GLSurfaceView
import android.view.MotionEvent
import com.fluidflow.app.interaction.FluidInteractionController
import com.fluidflow.app.interaction.InteractionState
import com.fluidflow.app.interaction.SplatSample
import java.util.Random

/**
 * Full-screen OpenGL ES 3.0 surface that hosts the fluid canvas.
 *
 * Touch input is interpreted by [FluidInteractionController] on the UI thread
 * and forwarded to [FluidRenderer] as GL-thread commands. Nothing moves until
 * the user touches the screen: after release the velocity field is cleared, so
 * the paint stays exactly where it was put.
 *
 * In the default automatic mode each stroke picks a new hue and the hue drifts
 * along the finger path, which gives the mixed tie-dye look of the O Relax
 * fluid screen.
 */
class FluidSurfaceView(context: Context) : GLSurfaceView(context) {

    internal val renderer = FluidRenderer()

    private val controller = FluidInteractionController()
    private val random = Random()

    /** Reports IDLE / TOUCHING / RELEASED to the UI. */
    var onInteractionStateChanged: ((InteractionState) -> Unit)? = null

    private var settleAction: Runnable? = null

    private var autoColor = true
    private var strokeHue = 0.52f
    private var fixedColor = floatArrayOf(0.09f, 0.71f, 1f)

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        isFocusable = true
        isFocusableInTouchMode = true
    }

    fun setBrushRadius(radiusUv: Float) {
        controller.brushRadius = radiusUv
    }

    fun setSensitivity(multiplier: Float) {
        controller.sensitivity = multiplier
    }

    /** Uses one fixed colour instead of the automatic rainbow. */
    fun setBrushColor(argb: Int) {
        autoColor = false
        val red = ((argb shr 16) and 0xFF) / 255f
        val green = ((argb shr 8) and 0xFF) / 255f
        val blue = (argb and 0xFF) / 255f
        fixedColor = floatArrayOf(
            Math.pow(red.toDouble(), 1.6).toFloat(),
            Math.pow(green.toDouble(), 1.6).toFloat(),
            Math.pow(blue.toDouble(), 1.6).toFloat()
        )
    }

    /** Returns to the automatic rainbow colour. */
    fun setAutoColor() {
        autoColor = true
    }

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
        val width = width.toFloat()
        val height = height.toFloat()
        if (width <= 0f || height <= 0f) return true

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                settleAction?.let { removeCallbacks(it) }
                settleAction = null
                strokeHue = (strokeHue + 0.13f + random.nextFloat() * 0.11f) % 1f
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

    private fun emit(samples: List<SplatSample>) {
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
                    color = colorFor(index)
                )
            )
        }
    }

    /** Hue drifts with each step so one drag paints a gradient of colour. */
    private fun colorFor(step: Int): FloatArray {
        if (!autoColor) return fixedColor
        val hue = (strokeHue + step * HUE_STEP) % 1f
        return hsvToRgb(hue, SATURATION, VALUE)
    }

    private fun hsvToRgb(hue: Float, saturation: Float, value: Float): FloatArray {
        val scaled = (hue % 1f + 1f) % 1f * 6f
        val sector = scaled.toInt()
        val fraction = scaled - sector
        val p = value * (1f - saturation)
        val q = value * (1f - saturation * fraction)
        val t = value * (1f - saturation * (1f - fraction))
        return when (sector % 6) {
            0 -> floatArrayOf(value, t, p)
            1 -> floatArrayOf(q, value, p)
            2 -> floatArrayOf(p, value, t)
            3 -> floatArrayOf(p, q, value)
            4 -> floatArrayOf(t, p, value)
            else -> floatArrayOf(value, p, q)
        }
    }

    private fun uvX(x: Float, width: Float): Float = (x / width).coerceIn(0f, 1f)

    private fun uvY(y: Float, height: Float): Float = (1f - y / height).coerceIn(0f, 1f)

    private companion object {
        const val RELEASE_DISPLAY_MS = 450L
        const val HUE_STEP = 0.007f
        const val SATURATION = 0.92f
        const val VALUE = 1f
    }
}
