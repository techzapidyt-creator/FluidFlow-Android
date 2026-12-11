package com.fluidflow.app.interaction

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/** Explicit pointer states of the canvas. */
enum class InteractionState {
    /** No contact. The fluid receives no input and does not advance. */
    IDLE,

    /** A pointer is down; movement injects velocity and dye. */
    TOUCHING,

    /** The pointer went up. Input has stopped and the field is frozen. */
    RELEASED
}

/** One injection of dye (and optionally velocity) at a canvas position. */
data class SplatSample(
    val x: Float,
    val y: Float,
    val dx: Float,
    val dy: Float,
    val radius: Float
)

/**
 * Pure-Kotlin gesture interpreter. It converts touch samples into a dense,
 * evenly spaced list of [SplatSample]s so a fast drag still produces a
 * continuous trail, and it enforces the rule that nothing is injected when the
 * pointer is not down.
 *
 * All coordinates and velocities are in UV space (0..1, y pointing up).
 */
class FluidInteractionController {

    var state: InteractionState = InteractionState.IDLE
        private set

    /** Horizontal/vertical UV correction so the trail follows the finger. */
    var aspect: Float = 1f

    /** User multiplier applied to the finger velocity. */
    var sensitivity: Float = 1f
        set(value) {
            field = value.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY)
        }

    /** Brush radius in UV units. */
    var brushRadius: Float = DEFAULT_BRUSH_RADIUS
        set(value) {
            field = value.coerceIn(MIN_BRUSH_RADIUS, MAX_BRUSH_RADIUS)
        }

    private var lastX = 0f
    private var lastY = 0f
    private var lastTimeMs = 0L
    private var hasLastSample = false

    /** Begins a gesture. Returns the initial zero-velocity splash point. */
    fun onDown(x: Float, y: Float, timeMs: Long): List<SplatSample> {
        state = InteractionState.TOUCHING
        lastX = x
        lastY = y
        lastTimeMs = timeMs
        hasLastSample = true
        return listOf(SplatSample(x, y, 0f, 0f, brushRadius))
    }

    /** Continues a gesture. Returns interpolated splats along the finger path. */
    fun onMove(x: Float, y: Float, timeMs: Long): List<SplatSample> {
        if (state != InteractionState.TOUCHING || !hasLastSample) return emptyList()

        val deltaX = x - lastX
        val deltaY = y - lastY
        if (abs(deltaX) < EPSILON && abs(deltaY) < EPSILON) {
            lastTimeMs = timeMs
            return emptyList()
        }

        val elapsedMs = max(1L, timeMs - lastTimeMs)
        val dt = elapsedMs / 1000f

        // Convert screen-space finger velocity into simulation velocity.
        var velocityX = deltaX / dt * RENDER_SPEED_GAIN * sensitivity
        var velocityY = deltaY / dt * RENDER_SPEED_GAIN * sensitivity
        velocityX = velocityX.coerceIn(-MAX_VELOCITY, MAX_VELOCITY) * aspect
        velocityY = velocityY.coerceIn(-MAX_VELOCITY, MAX_VELOCITY)

        val distance = hypot(deltaX, deltaY)
        val spacing = max(brushRadius * 0.5f, MIN_SPACING)
        val segments = (distance / spacing).toInt().coerceIn(1, MAX_SEGMENTS)

        val samples = ArrayList<SplatSample>(segments)
        for (index in 1..segments) {
            val t = index / segments.toFloat()
            samples.add(
                SplatSample(
                    x = lastX + deltaX * t,
                    y = lastY + deltaY * t,
                    dx = velocityX,
                    dy = velocityY,
                    radius = brushRadius
                )
            )
        }

        lastX = x
        lastY = y
        lastTimeMs = timeMs
        return samples
    }

    /** Ends a gesture. Never returns splats: input stops immediately. */
    fun onUp(): List<SplatSample> {
        if (state == InteractionState.TOUCHING) {
            state = InteractionState.RELEASED
        }
        hasLastSample = false
        return emptyList()
    }

    /** Called once after a release has been observed; settles to [InteractionState.IDLE]. */
    fun onFrame() {
        if (state == InteractionState.RELEASED) {
            state = InteractionState.IDLE
        }
    }

    /** Abandons any gesture without injecting anything. */
    fun reset() {
        state = InteractionState.IDLE
        hasLastSample = false
        lastX = 0f
        lastY = 0f
        lastTimeMs = 0L
    }

    companion object {
        const val MIN_SENSITIVITY = 0.2f
        const val MAX_SENSITIVITY = 2.5f
        const val DEFAULT_SENSITIVITY = 1f

        const val MIN_BRUSH_RADIUS = 0.006f
        const val MAX_BRUSH_RADIUS = 0.055f
        const val DEFAULT_BRUSH_RADIUS = 0.022f

        /** Finger speed (UV/s) to simulation velocity (texels/s). */
        private const val RENDER_SPEED_GAIN = 42f
        private const val MAX_VELOCITY = 220f
        private const val MAX_SEGMENTS = 32
        private const val MIN_SPACING = 0.0015f
        private const val EPSILON = 1e-5f
    }
}
