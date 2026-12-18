package id.noval.robotlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovalSemiconductorModelTest {
    @Test
    fun directRedLedCalculatesPeakAverageVoltageAndResistorPower() {
        val result = NovalSemiconductorModel.solveDirectLed(
            sourceVoltageVolts = 3.3,
            dutyFraction = 1.0,
            seriesResistanceOhms = 1_000.0
        )
        assertEquals("ON", result.status)
        assertEquals(1.28458498, result.peakCurrentMilliAmps, 1e-6)
        assertEquals(result.peakCurrentMilliAmps, result.averageCurrentMilliAmps, 1e-9)
        assertEquals(2.01541502, result.forwardVoltageVolts, 1e-6)
        assertEquals(1.28458498, result.resistorVoltageVolts, 1e-6)
        assertTrue(result.ledPowerMilliwatts > 0.0)
        assertTrue(result.resistorPowerMilliwatts > 0.0)
        assertTrue(result.brightnessFraction > 0.0)
    }

    @Test
    fun pwmChangesAverageCurrentAndPowerButNotOnPulsePeakCurrent() {
        val full = NovalSemiconductorModel.solveDirectLed(3.3, 1.0, 1_000.0)
        val half = NovalSemiconductorModel.solveDirectLed(3.3, 0.5, 1_000.0)
        assertEquals(full.peakCurrentMilliAmps, half.peakCurrentMilliAmps, 1e-9)
        assertEquals(full.averageCurrentMilliAmps * 0.5, half.averageCurrentMilliAmps, 1e-9)
        assertEquals(full.resistorPowerMilliwatts * 0.5, half.resistorPowerMilliwatts, 1e-9)
    }

    @Test
    fun ledDoesNotConductBelowItsForwardKnee() {
        val result = NovalSemiconductorModel.solveDirectLed(1.8, 1.0, 1_000.0)
        assertEquals("NO_DRIVE", result.status)
        assertEquals(0.0, result.peakCurrentMilliAmps, 0.0)
    }

    @Test
    fun ledFlagsPeakCurrentAboveNominalContinuousRating() {
        val result = NovalSemiconductorModel.solveDirectLed(
            sourceVoltageVolts = 5.0,
            dutyFraction = 1.0,
            seriesResistanceOhms = 100.0
        )
        assertEquals("OVERCURRENT", result.status)
        assertTrue(result.overCurrent)
        assertTrue(result.peakCurrentMilliAmps > 20.0)
    }

    @Test
    fun invalidLedElectricalInputsAreRejected() {
        assertEquals("INVALID", NovalSemiconductorModel.solveDirectLed(3.3, Double.NaN, 1_000.0).status)
        assertEquals("INVALID", NovalSemiconductorModel.solveDirectLed(3.3, 1.0, 0.0).status)
        assertEquals("INVALID", NovalSemiconductorModel.solveDirectLed(-1.0, 1.0, 1_000.0).status)
    }

    @Test
    fun npnWithAdequateBaseDriveEntersSaturation() {
        val result = NovalSemiconductorModel.solveNpnLed(
            supplyVoltageVolts = 5.0,
            gpioDriveVoltageVolts = 3.3,
            dutyFraction = 1.0,
            ledSeriesResistanceOhms = 1_000.0,
            baseResistanceOhms = 1_000.0
        )
        assertEquals("SATURATED", result.status)
        assertEquals(0.2, result.collectorEmitterVoltageVolts, 0.001)
        assertTrue(result.baseCurrentPeakMilliAmps > 2.0)
        assertTrue(result.collectorCurrentPeakMilliAmps > 2.0)
        assertTrue(result.led.averageCurrentMilliAmps > 2.0)
    }

    @Test
    fun npnRemainsOffBelowBaseEmitterKnee() {
        val result = NovalSemiconductorModel.solveNpnLed(
            supplyVoltageVolts = 5.0,
            gpioDriveVoltageVolts = 0.6,
            dutyFraction = 1.0,
            ledSeriesResistanceOhms = 1_000.0,
            baseResistanceOhms = 1_000.0
        )
        assertEquals("OFF", result.status)
        assertEquals(0.0, result.collectorCurrentPeakMilliAmps, 0.0)
    }

    @Test
    fun npnEntersActiveRegionWhenBaseCurrentLimitsCollectorCurrent() {
        val result = NovalSemiconductorModel.solveNpnLed(
            supplyVoltageVolts = 5.0,
            gpioDriveVoltageVolts = 0.8,
            dutyFraction = 1.0,
            ledSeriesResistanceOhms = 1_000.0,
            baseResistanceOhms = 10_000.0,
            currentGain = 50.0
        )
        assertEquals("ACTIVE", result.status)
        assertTrue(result.collectorEmitterVoltageVolts > 0.2)
        assertTrue(result.collectorCurrentPeakMilliAmps < 3.0)
    }

    @Test
    fun npnPwmReducesAverageLoadCurrentWhilePreservingPulsePeak() {
        val full = NovalSemiconductorModel.solveNpnLed(5.0, 3.3, 1.0, 1_000.0, 1_000.0)
        val half = NovalSemiconductorModel.solveNpnLed(5.0, 3.3, 0.5, 1_000.0, 1_000.0)
        assertEquals(full.collectorCurrentPeakMilliAmps, half.collectorCurrentPeakMilliAmps, 1e-9)
        assertEquals(full.collectorCurrentAverageMilliAmps * 0.5,
            half.collectorCurrentAverageMilliAmps, 1e-9)
    }

    @Test
    fun npnRejectsInvalidResistorsAndGain() {
        assertEquals("INVALID", NovalSemiconductorModel.solveNpnLed(5.0,3.3,1.0,1_000.0,0.0).status)
        assertEquals("INVALID", NovalSemiconductorModel.solveNpnLed(5.0,3.3,1.0,1_000.0,1_000.0,currentGain=0.0).status)
    }

    @Test
    fun npnWithNoLoadVoltageRemainsOff() {
        val result = NovalSemiconductorModel.solveNpnLed(1.5,3.3,1.0,1_000.0,1_000.0)
        assertEquals("OFF", result.status)
        assertEquals(0.0, result.collectorCurrentPeakMilliAmps, 0.0)
    }

    @Test
    fun semiconductorModelsRejectExtremeInputsBeforeOverflow() {
        assertEquals("INVALID",
            NovalSemiconductorModel.solveDirectLed(Double.MAX_VALUE,1.0,1.0).status)
        assertEquals("INVALID",
            NovalSemiconductorModel.solveDirectLed(5.0,1.0,1e-9).status)
        assertEquals("INVALID",
            NovalSemiconductorModel.solveNpnLed(
                5.0,3.3,1.0,1_000.0,1_000.0,currentGain=1_001.0
            ).status)
        assertEquals("INVALID",
            NovalSemiconductorModel.solveNpnLed(
                5.0,Double.MAX_VALUE,1.0,1_000.0,1_000.0
            ).status)
    }
}
