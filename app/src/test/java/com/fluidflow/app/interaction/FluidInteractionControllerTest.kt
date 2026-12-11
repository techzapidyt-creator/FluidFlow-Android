package com.fluidflow.app.interaction

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

class FluidInteractionControllerTest {

    private lateinit var controller: FluidInteractionController

    @Before
    fun setUp() {
        controller = FluidInteractionController()
        controller.aspect = 1f
        controller.brushRadius = 0.02f
        controller.sensitivity = 1f
    }

    @Test
    fun startsIdleAndDoesNotEmitWithoutTouch() {
        assertEquals(InteractionState.IDLE, controller.state)
        assertTrue(controller.onMove(0.5f, 0.5f, 1_000L).isEmpty())
        assertTrue(controller.onUp().isEmpty())
        assertEquals(InteractionState.IDLE, controller.state)
    }

    @Test
    fun touchDownEntersTouchingStateAndEmitsOneSplash() {
        val samples = controller.onDown(0.3f, 0.4f, 0L)
        assertEquals(InteractionState.TOUCHING, controller.state)
        assertEquals(1, samples.size)
        assertEquals(0.3f, samples[0].x, 1e-6f)
        assertEquals(0.4f, samples[0].y, 1e-6f)
        assertEquals(0f, samples[0].dx, 1e-6f)
        assertEquals(0f, samples[0].dy, 1e-6f)
    }

    @Test
    fun releaseStopsInputImmediately() {
        controller.onDown(0.2f, 0.2f, 0L)
        controller.onMove(0.5f, 0.5f, 100L)
        assertTrue(controller.onUp().isEmpty())
        assertEquals(InteractionState.RELEASED, controller.state)

        // No samples may be injected after release, whatever the idle time.
        assertTrue(controller.onMove(0.7f, 0.7f, 200L).isEmpty())
        assertTrue(controller.onMove(0.9f, 0.9f, 5_000L).isEmpty())
        assertEquals(InteractionState.RELEASED, controller.state)
    }

    @Test
    fun releasedSettlesToIdleOnNextFrame() {
        controller.onDown(0.2f, 0.2f, 0L)
        controller.onUp()
        controller.onFrame()
        assertEquals(InteractionState.IDLE, controller.state)
        assertTrue(controller.onMove(0.6f, 0.6f, 100L).isEmpty())
    }

    @Test
    fun longDragIsInterpolatedIntoContinuousTrail() {
        controller.onDown(0.1f, 0.5f, 0L)
        val samples = controller.onMove(0.9f, 0.5f, 120L)

        assertTrue("expected several interpolated samples", samples.size > 5)
        // Samples march monotonically from start to end with no gaps.
        for (index in 1 until samples.size) {
            assertTrue(samples[index].x > samples[index - 1].x)
        }
        assertEquals(0.9f, samples.last().x, 1e-4f)
        assertEquals(0.5f, samples.last().y, 1e-4f)
        for (sample in samples) {
            assertEquals(0.02f, sample.radius, 1e-6f)
            assertTrue(abs(sample.dx) > 0f)
        }
    }

    @Test
    fun slowMoveStillMovesAlongFingerDirection() {
        controller.onDown(0.5f, 0.5f, 0L)
        val samples = controller.onMove(0.52f, 0.5f, 200L)
        assertTrue(samples.isNotEmpty())
        assertTrue("velocity follows the drag direction", samples.last().dx > 0f)
        assertTrue("no vertical velocity for a horizontal drag", abs(samples.last().dy) < 1e-5f)
    }

    @Test
    fun fastMoveClampsVelocityButKeepsTrail() {
        controller.onDown(0f, 0f, 0L)
        val samples = controller.onMove(1f, 1f, 1L)
        assertTrue(samples.isNotEmpty())
        assertTrue(abs(samples.last().dx) <= 220f + 1e-3f)
        assertTrue(abs(samples.last().dy) <= 220f + 1e-3f)
        assertTrue("velocity must be clamped to a stable maximum", abs(samples.last().dx) == 220f)
    }

    @Test
    fun sensitivityScalesInjectedVelocity() {
        val low = velocityFor(sensitivity = 0.5f)
        val high = velocityFor(sensitivity = 2f)
        assertTrue("higher sensitivity must produce faster flow", high > low * 2f)
    }

    @Test
    fun consecutiveGesturesResumeNormally() {
        controller.onDown(0.1f, 0.1f, 0L)
        controller.onMove(0.3f, 0.1f, 50L)
        controller.onUp()
        controller.onFrame()
        assertEquals(InteractionState.IDLE, controller.state)

        val second = controller.onDown(0.6f, 0.6f, 1_000L)
        assertEquals(InteractionState.TOUCHING, controller.state)
        assertEquals(1, second.size)
        val moved = controller.onMove(0.7f, 0.6f, 1_050L)
        assertTrue(moved.isNotEmpty())
        assertEquals(InteractionState.TOUCHING, controller.state)
    }

    @Test
    fun aspectScalesHorizontalVelocityOnly() {
        controller.aspect = 2f
        controller.onDown(0.2f, 0.5f, 0L)
        val horizontal = controller.onMove(0.4f, 0.5f, 100L)
        controller.onUp()
        controller.reset()

        controller.onDown(0.5f, 0.2f, 0L)
        val vertical = controller.onMove(0.5f, 0.4f, 100L)

        assertTrue(horizontal.last().dx > vertical.last().dy)
    }

    @Test
    fun settingsAreClampedToSafeRanges() {
        controller.sensitivity = 99f
        assertEquals(FluidInteractionController.MAX_SENSITIVITY, controller.sensitivity, 1e-6f)
        controller.sensitivity = -5f
        assertEquals(FluidInteractionController.MIN_SENSITIVITY, controller.sensitivity, 1e-6f)

        controller.brushRadius = 5f
        assertEquals(FluidInteractionController.MAX_BRUSH_RADIUS, controller.brushRadius, 1e-6f)
        controller.brushRadius = 0f
        assertEquals(FluidInteractionController.MIN_BRUSH_RADIUS, controller.brushRadius, 1e-6f)
    }

    private fun velocityFor(sensitivity: Float): Float {
        controller.sensitivity = sensitivity
        controller.onDown(0.1f, 0.5f, 0L)
        val samples = controller.onMove(0.2f, 0.5f, 100L)
        controller.onUp()
        controller.reset()
        return samples.last().dx
    }
}
