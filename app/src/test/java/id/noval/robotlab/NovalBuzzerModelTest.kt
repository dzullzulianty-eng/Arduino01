package id.noval.robotlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovalBuzzerModelTest {
    @Test
    fun zeroFrequencyProducesSilentOutput() {
        val signal = NovalBuzzerModel.waveform(0)
        assertEquals("OFF", signal.status)
        assertEquals(0, signal.periodMicros)
        assertFalse(NovalBuzzerModel.isHighAt(0, 0L))
    }

    @Test
    fun oneKilohertzProducesOneMillisecondPeriodAndHalfDuty() {
        val signal = NovalBuzzerModel.waveform(1_000)
        assertEquals("TONE_SIGNAL", signal.status)
        assertEquals(1_000, signal.periodMicros)
        assertEquals(500, signal.highMicros)
        assertEquals(500, signal.lowMicros)
        assertEquals(50, signal.dutyPercent)
    }

    @Test
    fun waveformAlternatesHighAndLowWithinEachPeriod() {
        assertTrue(NovalBuzzerModel.isHighAt(1_000, 0L))
        assertTrue(NovalBuzzerModel.isHighAt(1_000, 499L))
        assertFalse(NovalBuzzerModel.isHighAt(1_000, 500L))
        assertFalse(NovalBuzzerModel.isHighAt(1_000, 999L))
        assertTrue(NovalBuzzerModel.isHighAt(1_000, 1_000L))
    }

    @Test
    fun oddPeriodFrequencyStillRoundsToFiftyPercentDuty() {
        val signal = NovalBuzzerModel.waveform(3)
        assertEquals(333_333, signal.periodMicros)
        assertEquals(50, signal.dutyPercent)
        assertEquals(signal.periodMicros, signal.highMicros + signal.lowMicros)
    }

    @Test
    fun supportedFrequencyBoundariesHaveFinitePeriods() {
        assertEquals(1_000_000, NovalBuzzerModel.waveform(1).periodMicros)
        assertEquals(50, NovalBuzzerModel.waveform(20_000).periodMicros)
    }

    @Test
    fun unsupportedFrequencyIsReportedInsteadOfInventingWaveform() {
        val signal = NovalBuzzerModel.waveform(20_001)
        assertEquals("OUT_OF_RANGE", signal.status)
        assertFalse(signal.supported)
        assertEquals(0, signal.periodMicros)
        assertFalse(NovalBuzzerModel.isHighAt(20_001, 0L))
    }

    @Test
    fun unsupportedToneDoesNotEnergizeActiveBuzzerInput() {
        assertFalse(NovalBuzzerModel.isInputActive(false, -1))
        assertFalse(NovalBuzzerModel.isInputActive(false, 20_001))
        assertTrue(NovalBuzzerModel.isInputActive(true, 20_001))
    }

    @Test
    fun activeBuzzerAcceptsDigitalHighOrToneDrive() {
        assertTrue(NovalBuzzerModel.isInputActive(true, 0))
        assertTrue(NovalBuzzerModel.isInputActive(false, 1_000))
        assertFalse(NovalBuzzerModel.isInputActive(false, 0))
    }
}
