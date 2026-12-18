package id.noval.robotlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovalServoModelTest {
    @Test
    fun angleMapsToGenericServoPulseEndpointsAndCenter() {
        assertEquals(500, NovalServoModel.pulseWidthMicros(0))
        assertEquals(1_500, NovalServoModel.pulseWidthMicros(90))
        assertEquals(2_500, NovalServoModel.pulseWidthMicros(180))
    }

    @Test
    fun angleCommandIsClampedBeforePulseGeneration() {
        assertEquals(500, NovalServoModel.pulseWidthMicros(-20))
        assertEquals(2_500, NovalServoModel.pulseWidthMicros(240))
    }

    @Test
    fun servoControlPulseRepeatsEveryTwentyMilliseconds() {
        assertTrue(NovalServoModel.signalHighAt(90, 0L))
        assertTrue(NovalServoModel.signalHighAt(90, 1_499L))
        assertFalse(NovalServoModel.signalHighAt(90, 1_500L))
        assertTrue(NovalServoModel.signalHighAt(90, 20_000L))
    }

    @Test
    fun pulseWidthConvertsBackToClampedAngle() {
        assertEquals(0.0, NovalServoModel.angleFromPulseWidthMicros(100), 0.0)
        assertEquals(90.0, NovalServoModel.angleFromPulseWidthMicros(1_500), 1e-9)
        assertEquals(180.0, NovalServoModel.angleFromPulseWidthMicros(4_000), 0.0)
    }

    @Test
    fun servoMovesAtNominalRateAndDoesNotTeleport() {
        val next = NovalServoModel.advancePosition(0.0, 90.0, 20_000L)
        assertEquals(10.0, next, 1e-9)
    }

    @Test
    fun servoMotionDoesNotOvershootTarget() {
        assertEquals(17.0, NovalServoModel.advancePosition(10.0, 17.0, 1_000_000L), 0.0)
        assertEquals(10.0, NovalServoModel.advancePosition(17.0, 10.0, 1_000_000L), 0.0)
    }

    @Test
    fun zeroOrNegativeElapsedTimeDoesNotMoveServo() {
        assertEquals(12.0, NovalServoModel.advancePosition(12.0, 90.0, 0L), 0.0)
        assertEquals(12.0, NovalServoModel.advancePosition(12.0, 90.0, -5L), 0.0)
    }

    @Test
    fun invalidSpeedAndNonFiniteInputsAreHandledSafely() {
        assertEquals(12.0, NovalServoModel.advancePosition(12.0, 90.0, 100_000L, 0.0), 0.0)
        assertEquals(12.0, NovalServoModel.advancePosition(12.0, Double.NaN, 100_000L), 0.0)
        assertEquals(0.0, NovalServoModel.advancePosition(Double.NaN, 90.0, 100_000L), 0.0)
    }

    @Test
    fun estimateReportsMotionAndRemainingTime() {
        val estimate = NovalServoModel.estimate(30.0, 90.0)
        assertTrue(estimate.moving)
        assertEquals(60.0, estimate.remainingAngleDegrees, 0.0)
        assertEquals(120L, estimate.estimatedRemainingMillis)
        assertFalse(NovalServoModel.estimate(90.0, 90.0).moving)
    }
}
