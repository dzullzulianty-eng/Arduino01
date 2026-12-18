package id.noval.robotlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovalElectricalModelTest {
    @Test
    fun hcSr04EchoDividerMatchesExpectedSafeLevel() {
        val result = NovalElectricalModel.calculateDividerVoltage(5.0, 1_000.0, 1_500.0)
        assertNotNull(result)
        assertEquals(3.0, result!!.outputVoltage, 1e-9)
        assertEquals(2.0, result.currentMilliAmps, 1e-9)
        assertEquals(4.0, result.upperPowerMilliwatts, 1e-9)
        assertEquals(6.0, result.lowerPowerMilliwatts, 1e-9)
        assertTrue(result.outputVoltage < 3.3)
    }

    @Test
    fun dividerRejectsInvalidResistanceAndNonFiniteSource() {
        assertNull(NovalElectricalModel.calculateDividerVoltage(5.0, 0.0, 1_500.0))
        assertNull(NovalElectricalModel.calculateDividerVoltage(5.0, -1.0, 1_500.0))
        assertNull(NovalElectricalModel.calculateDividerVoltage(Double.NaN, 1_000.0, 1_500.0))
        assertNull(NovalElectricalModel.calculateDividerVoltage(Double.POSITIVE_INFINITY, 1_000.0, 1_500.0))
    }

    @Test
    fun zeroVoltSourceProducesZeroOutputAndDissipation() {
        val result = NovalElectricalModel.calculateDividerVoltage(0.0, 1_000.0, 1_500.0)
        assertNotNull(result)
        assertEquals(0.0, result!!.outputVoltage, 0.0)
        assertEquals(0.0, result.currentMilliAmps, 0.0)
        assertEquals(0.0, result.upperPowerMilliwatts, 0.0)
        assertEquals(0.0, result.lowerPowerMilliwatts, 0.0)
    }

    @Test
    fun powerDomainCrossConnectionIsReported() {
        val faults = NovalElectricalModel.powerDomainFaults { a, b ->
            (a == "esp-3V3" && b == "ext5-vcc") || (a == "ext5-vcc" && b == "esp-3V3")
        }
        assertEquals(1, faults.size)
        assertTrue(faults.single().contains("3V3"))
    }

    @Test
    fun separatedPowerDomainsAreNotReportedAsFault() {
        val faults = NovalElectricalModel.powerDomainFaults { _, _ -> false }
        assertTrue(faults.isEmpty())
        assertFalse(faults.any { it.contains("5V") })
    }
}
