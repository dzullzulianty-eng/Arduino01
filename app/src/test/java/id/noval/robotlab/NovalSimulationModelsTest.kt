package id.noval.robotlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NovalSimulationModelsTest {
    @Test
    fun clockStartsAtZeroAndTracksMonotonicWallTime() {
        var now = 1_000_000_000L
        val clock = NovalSimulationClock { now }
        clock.reset()
        assertEquals(0L, clock.micros())
        now += 250_000L
        assertEquals(250L, clock.micros())
        now += 1_750_000L
        assertEquals(2L, clock.millis())
    }

    @Test
    fun explicitDelayAndWallTimeUseTheGreaterTimelineWithoutDoubleCounting() {
        var now = 5_000_000_000L
        val clock = NovalSimulationClock { now }
        clock.reset()
        clock.advanceMicros(10_000L)
        assertEquals(10_000L, clock.micros())
        now += 3_000_000L
        assertEquals(10_000L, clock.micros())
        now += 20_000_000L
        assertEquals(23_000L, clock.micros())
        clock.advanceMicros(50_000L)
        assertEquals(73_000L, clock.micros())
    }

    @Test
    fun clockIgnoresNegativeAdvanceAndSaturatesInsteadOfOverflowing() {
        var now = 0L
        val clock = NovalSimulationClock { now }
        clock.reset()
        clock.advanceMicros(-10L)
        assertEquals(0L, clock.micros())
        clock.advanceMicros(Long.MAX_VALUE)
        clock.advanceMicros(1L)
        assertEquals(Long.MAX_VALUE, clock.micros())
    }

    @Test
    fun hcSr04EchoWidthMatchesRoundTripTravelTimeAtTwentyCelsius() {
        val pulse = NovalHcSr04Model.echoPulseMicros(100, 20.0)
        assertEquals(5_824L, pulse)
    }

    @Test
    fun hcSr04TimingChangesWithAirTemperature() {
        val cold = NovalHcSr04Model.echoPulseMicros(100, 0.0)!!
        val warm = NovalHcSr04Model.echoPulseMicros(100, 40.0)!!
        assertEquals(true, cold > warm)
    }

    @Test
    fun hcSr04RejectsOutOfRangeTargetsAndInvalidTemperatures() {
        assertNull(NovalHcSr04Model.echoPulseMicros(1, 20.0))
        assertNull(NovalHcSr04Model.echoPulseMicros(401, 20.0))
        assertNull(NovalHcSr04Model.echoPulseMicros(100, Double.NaN))
        assertNull(NovalHcSr04Model.echoPulseMicros(100, 75.0))
    }

    @Test
    fun hcSr04HonorsPulseInTimeout() {
        val expected = NovalHcSr04Model.echoPulseMicros(400, 20.0)!!
        assertEquals(expected, NovalHcSr04Model.measurePulseMicros(400, 20.0, expected))
        assertEquals(0L, NovalHcSr04Model.measurePulseMicros(400, 20.0, expected - 1L))
        assertEquals(0L, NovalHcSr04Model.measurePulseMicros(500, 20.0, 30_000L))
    }

    @Test
    fun gpioModeInitialLevelsRespectPullupAndPulldown() {
        assertEquals(0, NovalGpioLogic.initialLevel("OUTPUT"))
        assertEquals(1, NovalGpioLogic.initialLevel("INPUT_PULLUP"))
        assertEquals(0, NovalGpioLogic.initialLevel("INPUT_PULLDOWN"))
        assertNull(NovalGpioLogic.initialLevel("INPUT"))
    }

    @Test
    fun loopTimingAggregatesMicrosecondWaitsBeforeRounding() {
        val timing = NovalLoopTiming()
        timing.addMicros(2L)
        timing.addMicros(10L)
        assertEquals(12L, timing.blockedMicrosForTest())
        assertEquals(1L, timing.waitMillis())
    }

    @Test
    fun loopTimingCombinesDelayAndPulseInTimeWithoutPerCallRounding() {
        val timing = NovalLoopTiming()
        timing.addMillis(150L)
        timing.addMicros(5_824L)
        timing.addMicros(12L)
        assertEquals(155_836L, timing.blockedMicrosForTest())
        assertEquals(156L, timing.waitMillis())
    }

    @Test
    fun loopTimingSaturatesAndCapsWorkerWait() {
        val timing = NovalLoopTiming(maximumWaitMillis = 5_000L)
        timing.addMillis(Long.MAX_VALUE)
        timing.addMicros(Long.MAX_VALUE)
        assertEquals(Long.MAX_VALUE, timing.blockedMicrosForTest())
        assertEquals(5_000L, timing.waitMillis())
    }

    @Test
    fun loopTimingResetClearsThePreviousInvocation() {
        val timing = NovalLoopTiming()
        timing.addMillis(10L)
        timing.reset()
        assertEquals(0L, timing.blockedMicrosForTest())
        assertEquals(0L, timing.waitMillis())
    }
}
