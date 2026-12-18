package id.noval.robotlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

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

    @Test
    fun dcSolverCalculatesDividerFromActualResistorBranches() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(
                DcVoltageSource("ECHO", 5.0, "HC-SR04 ECHO HIGH"),
                DcVoltageSource("GND", 0.0, "ESP32 GND")
            ),
            resistors = listOf(
                DcResistor("R1", "ECHO", "MID", 1_000.0),
                DcResistor("R2", "MID", "GND", 1_500.0)
            )
        )
        assertEquals(3.0, result.nodeVoltages["MID"]!!, 1e-9)
        assertEquals(2.0, abs(result.branches["R1"]!!.currentMilliAmps!!), 1e-9)
        assertEquals(2.0, abs(result.branches["R2"]!!.currentMilliAmps!!), 1e-9)
        assertEquals(4.0, result.branches["R1"]!!.powerMilliwatts!!, 1e-9)
        assertEquals(6.0, result.branches["R2"]!!.powerMilliwatts!!, 1e-9)
        assertTrue(result.floatingNodes.isEmpty())
    }

    @Test
    fun dcSolverAllowsDifferentFixedVoltagesThroughAResistor() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(
                DcVoltageSource("3V3", 3.3, "ESP32 3V3"),
                DcVoltageSource("GND", 0.0, "GND")
            ),
            resistors = listOf(DcResistor("R", "3V3", "GND", 1_000.0))
        )
        assertTrue(result.sourceConflicts.isEmpty())
        assertEquals(3.3, abs(result.branches["R"]!!.voltageDropVolts!!), 1e-9)
        assertEquals(3.3, abs(result.branches["R"]!!.currentMilliAmps!!), 1e-9)
        assertEquals(10.89, result.branches["R"]!!.powerMilliwatts!!, 1e-9)
    }

    @Test
    fun dcSolverDetectsFixedSourcesCollapsedOntoOneNet() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(
                DcVoltageSource("SHORT", 3.3, "ESP32 3V3"),
                DcVoltageSource("SHORT", 5.0, "VIN 5V")
            ),
            resistors = emptyList()
        )
        assertEquals(1, result.sourceConflicts.size)
        assertTrue(result.sourceConflicts.single().contains("bertabrakan"))
    }

    @Test
    fun dcSolverMarksUnpoweredResistorNetworkAsFloating() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = emptyList(),
            resistors = listOf(DcResistor("R1", "A", "B", 1_000.0))
        )
        assertTrue(result.floatingNodes.containsAll(setOf("A", "B")))
        assertEquals("FLOATING", result.branches["R1"]!!.status)
    }

    @Test
    fun dcSolverReportsResistorBypassedByIdealWire() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(DcVoltageSource("GND", 0.0, "GND")),
            resistors = listOf(DcResistor("R1", "GND", "GND", 1_000.0))
        )
        assertEquals("BYPASSED", result.branches["R1"]!!.status)
        assertEquals(0.0, result.branches["R1"]!!.powerMilliwatts!!, 0.0)
    }

    @Test
    fun dcSolverRejectsImpossibleResistors() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(DcVoltageSource("GND", 0.0, "GND")),
            resistors = listOf(
                DcResistor("R0", "GND", "A", 0.0),
                DcResistor("RNEG", "GND", "B", -10.0),
                DcResistor("RNAN", "GND", "C", Double.NaN),
                DcResistor("RINF", "GND", "D", Double.POSITIVE_INFINITY)
            )
        )
        assertEquals(4, result.invalidResistors.size)
        assertTrue(result.branches.values.all { it.status == "INVALID" })
    }

    @Test
    fun dcSolverHandlesAThreeResistorBridgeWithoutLosingKcl() {
        // 5 V -> 1 kΩ -> A; A -> 1 kΩ -> GND; A -> 1 kΩ -> B; B -> 1 kΩ -> GND.
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(
                DcVoltageSource("5V", 5.0, "5V"),
                DcVoltageSource("GND", 0.0, "GND")
            ),
            resistors = listOf(
                DcResistor("R1", "5V", "A", 1_000.0),
                DcResistor("R2", "A", "GND", 1_000.0),
                DcResistor("R3", "A", "B", 1_000.0),
                DcResistor("R4", "B", "GND", 1_000.0)
            )
        )
        assertEquals(2.0, result.nodeVoltages["A"]!!, 1e-9)
        assertEquals(1.0, result.nodeVoltages["B"]!!, 1e-9)
        assertEquals(3.0, abs(result.branches["R1"]!!.currentMilliAmps!!), 1e-9)
        assertEquals(2.0, abs(result.branches["R2"]!!.currentMilliAmps!!), 1e-9)
        assertEquals(1.0, abs(result.branches["R3"]!!.currentMilliAmps!!), 1e-9)
        assertEquals(1.0, abs(result.branches["R4"]!!.currentMilliAmps!!), 1e-9)
    }

    @Test
    fun dcSolverReportsBranchVoltageDropAndPowerForEachResistor() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(
                DcVoltageSource("SUPPLY", 5.0, "Supply"),
                DcVoltageSource("GND", 0.0, "GND")
            ),
            resistors = listOf(
                DcResistor("R1", "SUPPLY", "MID", 1_000.0),
                DcResistor("R2", "MID", "GND", 1_000.0)
            )
        )
        assertEquals(2.5, result.nodeVoltages["MID"]!!, 1e-9)
        assertEquals(2.5, abs(result.branches["R1"]!!.voltageDropVolts!!), 1e-9)
        assertEquals(6.25, result.branches["R1"]!!.powerMilliwatts!!, 1e-9)
        assertEquals(6.25, result.branches["R2"]!!.powerMilliwatts!!, 1e-9)
    }

    @Test
    fun dcSolverCanExposeAnUnprotectedFiveVoltEchoInput() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(DcVoltageSource("GPIO34", 5.0, "HC-SR04 ECHO HIGH")),
            resistors = emptyList()
        )
        val inputVoltage = result.nodeVoltages["GPIO34"]
        assertNotNull(inputVoltage)
        assertEquals(5.0, inputVoltage!!, 1e-9)
        assertTrue(inputVoltage > 3.3)
    }

    @Test
    fun dcSolverAllowsTwoSupplyRailsToBeResistorConnectedWithoutCallingItAShort() {
        val result = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(
                DcVoltageSource("VIN5V", 5.0, "VIN/5V"),
                DcVoltageSource("V3V3", 3.3, "ESP32 3V3")
            ),
            resistors = listOf(DcResistor("R", "VIN5V", "V3V3", 1_000.0))
        )
        assertTrue(result.sourceConflicts.isEmpty())
        assertEquals(1.7, abs(result.branches["R"]!!.currentMilliAmps!!), 1e-9)
        assertEquals(2.89, result.branches["R"]!!.powerMilliwatts!!, 1e-9)
    }
}
