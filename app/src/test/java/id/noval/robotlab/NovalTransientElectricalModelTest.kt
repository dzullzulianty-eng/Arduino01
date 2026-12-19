package id.noval.robotlab

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NovalTransientElectricalModelTest {
    private val supply = listOf(
        DcVoltageSource("VCC", 3.3, "ESP32 3V3"),
        DcVoltageSource("GND", 0.0, "ESP32 GND")
    )
    private val resistor = listOf(DcResistor("R1", "VCC", "CAP_PLUS", 1_000.0))
    private val capacitor = listOf(
        TransientCapacitor("C1", "CAP_PLUS", "GND", 100e-6)
    )

    @Test
    fun gpioOutputSourceTracksDigitalHighAndLowLevels() {
        assertEquals(3.3, NovalTransientElectricalModel.digitalOutputVoltage("OUTPUT", 1)!!, 0.0)
        assertEquals(0.0, NovalTransientElectricalModel.digitalOutputVoltage("OUTPUT", 0)!!, 0.0)
        assertEquals(null, NovalTransientElectricalModel.digitalOutputVoltage("INPUT", 1))
    }

    @Test
    fun gpioPwmUsesAverageDutyVoltageForSlowRcLoads() {
        assertEquals(0.0, NovalTransientElectricalModel.digitalOutputVoltage("OUTPUT", 1, 0)!!, 0.0)
        assertEquals(3.3, NovalTransientElectricalModel.digitalOutputVoltage("OUTPUT", 0, 255)!!, 0.0)
        assertEquals(3.3 * (128.0 / 255.0),
            NovalTransientElectricalModel.digitalOutputVoltage("OUTPUT", 1, 128)!!, 1e-9)
    }

    @Test
    fun rcChargingFirstBackwardEulerStepMatchesCompanionModel() {
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            supply, resistor, capacitor, emptyMap(), 0.01
        )
        val point = result.capacitors["C1"]!!
        assertEquals("SOLVED", point.status)
        assertEquals(0.3, point.voltageVolts!!, 1e-9)
        assertEquals(3.0, point.currentMilliAmps!!, 1e-9)
        assertEquals(0.0045, point.storedEnergyMilliJoules!!, 1e-9)
        assertEquals(0.3, result.nodeVoltages["CAP_PLUS"]!!, 1e-9)
        assertEquals(3.0, result.resistors["R1"]!!.currentMilliAmps!!, 1e-9)
        assertEquals(3.0, result.resistors["R1"]!!.voltageDropVolts!!, 1e-9)
        assertEquals(9.0, result.resistors["R1"]!!.powerMilliwatts!!, 1e-9)
    }

    @Test
    fun capacitorEsrSeparatesTerminalVoltageCoreVoltageAndDissipation() {
        val esrCapacitor = listOf(
            TransientCapacitor(
                "C1", "CAP_PLUS", "GND", 100e-6,
                esrOhms = 10.0
            )
        )
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            supply, resistor, esrCapacitor, emptyMap(), 0.01
        )
        val point = result.capacitors["C1"]!!
        val expectedCurrentAmps = 3.3 / (1_000.0 + 10.0 + 0.01 / 100e-6)
        val expectedCoreVoltage = expectedCurrentAmps * 0.01 / 100e-6
        val expectedTerminalVoltage = expectedCoreVoltage + expectedCurrentAmps * 10.0

        assertEquals("SOLVED", point.status)
        assertEquals(expectedCoreVoltage, point.voltageVolts!!, 1e-9)
        assertEquals(expectedTerminalVoltage, point.terminalVoltageVolts!!, 1e-9)
        assertEquals(expectedCurrentAmps * 1_000.0, point.currentMilliAmps!!, 1e-9)
        assertEquals(expectedCurrentAmps * 1_000.0, point.seriesBranchCurrentMilliAmps!!, 1e-9)
        assertEquals(expectedCurrentAmps * 10.0, point.esrVoltageDropVolts!!, 1e-9)
        assertEquals(
            expectedCurrentAmps * expectedCurrentAmps * 10.0 * 1_000.0,
            point.esrPowerMilliwatts!!,
            1e-9
        )
        assertEquals(expectedTerminalVoltage, result.nodeVoltages["CAP_PLUS"]!!, 1e-9)
    }

    @Test
    fun capacitorEsrBranchCurrentBalancesCapacitorAndLeakageCurrents() {
        val capacitorWithEsrAndLeakage = listOf(
            TransientCapacitor(
                "C1", "CAP_PLUS", "GND", 100e-6,
                leakageResistanceOhms = 1_000_000.0,
                esrOhms = 10.0
            )
        )
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            supply, resistor, capacitorWithEsrAndLeakage, emptyMap(), 0.01
        )
        val point = result.capacitors["C1"]!!
        assertEquals(
            point.currentMilliAmps!! + point.leakageCurrentMilliAmps!!,
            point.seriesBranchCurrentMilliAmps!!,
            1e-9
        )
    }

    @Test
    fun internalDielectricLeakageDischargesCoreWithOpenExternalLeadBehindEsr() {
        val leakyEsrCapacitor = listOf(
            TransientCapacitor(
                "C1", "CAP_PLUS", "GND", 100e-6,
                leakageResistanceOhms = 1_000_000.0,
                esrOhms = 10.0
            )
        )
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            voltageSources = listOf(DcVoltageSource("GND", 0.0, "GND")),
            resistors = emptyList(),
            capacitors = leakyEsrCapacitor,
            previousCapacitorVoltages = mapOf("C1" to 3.3),
            dtSeconds = 1.0
        )
        val point = result.capacitors["C1"]!!
        val expectedCoreVoltage = 3.3 * 100e-6 / (100e-6 + 1.0 / 1_000_000.0)

        assertEquals("SOLVED", point.status)
        assertEquals(expectedCoreVoltage, point.voltageVolts!!, 1e-9)
        assertEquals(expectedCoreVoltage, point.terminalVoltageVolts!!, 1e-9)
        assertTrue(point.currentMilliAmps!! < 0.0)
        assertTrue(point.leakageCurrentMilliAmps!! > 0.0)
        assertEquals(0.0, point.seriesBranchCurrentMilliAmps!!, 1e-9)
        assertEquals(0.0, point.esrPowerMilliwatts!!, 1e-12)
    }

    @Test
    fun gpioOutputResistanceCausesLoadDependentVoltageDropAndCurrentWarning() {
        val source = NovalGpioElectricalModel.source(25, 3.3)!!
        val outputResistance = NovalGpioElectricalModel.seriesResistor(25, "PIN")!!
        val normalLoad = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(source, DcVoltageSource("GND", 0.0, "GND")),
            resistors = listOf(
                outputResistance,
                DcResistor("LOAD", "PIN", "GND", 1_000.0)
            )
        )
        val normalCurrent = normalLoad.branches["GPIO25_ROUT"]!!.currentMilliAmps!!
        assertEquals(3.3 * 1_000.0 / 1_040.0, normalLoad.nodeVoltages["PIN"]!!, 1e-9)
        assertEquals(3.3 * 1_000.0 / 1_040.0, normalCurrent, 1e-9)
        assertFalse(NovalGpioElectricalModel.exceedsWarningCurrent(normalCurrent))

        val heavyLoad = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(source, DcVoltageSource("GND", 0.0, "GND")),
            resistors = listOf(
                outputResistance,
                DcResistor("LOAD", "PIN", "GND", 100.0)
            )
        )
        val heavyCurrent = heavyLoad.branches["GPIO25_ROUT"]!!.currentMilliAmps!!
        assertTrue(heavyCurrent > NovalGpioElectricalModel.WARNING_CURRENT_MILLIAMPS)
        assertTrue(NovalGpioElectricalModel.exceedsWarningCurrent(heavyCurrent))

        val sinkSource = NovalGpioElectricalModel.source(25, 0.0)!!
        val sinkResistance = NovalGpioElectricalModel.seriesResistor(25, "SINK_PIN")!!
        val sinkLoad = NovalElectricalModel.solveDcNetwork(
            voltageSources = listOf(sinkSource, DcVoltageSource("VCC", 3.3, "3V3")),
            resistors = listOf(
                sinkResistance,
                DcResistor("PULL_UP_LOAD", "VCC", "SINK_PIN", 100.0)
            )
        )
        val sinkCurrent = sinkLoad.branches["GPIO25_ROUT"]!!.currentMilliAmps!!
        assertTrue(sinkCurrent < 0.0)
        assertTrue(NovalGpioElectricalModel.exceedsWarningCurrent(sinkCurrent))
        assertFalse(NovalGpioElectricalModel.exceedsWarningCurrent(null))
        assertFalse(NovalGpioElectricalModel.exceedsWarningCurrent(Double.NaN))
    }

    @Test
    fun gpioElectricalFactoryRejectsInvalidPinsAndVoltages() {
        assertEquals(null, NovalGpioElectricalModel.source(-1, 3.3))
        assertEquals(null, NovalGpioElectricalModel.source(34, 3.3))
        assertEquals(null, NovalGpioElectricalModel.source(39, 3.3))
        assertEquals(null, NovalGpioElectricalModel.source(25, Double.NaN))
        assertEquals(null, NovalGpioElectricalModel.source(25, 5.0))
        assertEquals(null, NovalGpioElectricalModel.seriesResistor(34, "PIN"))
        assertEquals(null, NovalGpioElectricalModel.seriesResistor(40, "PIN"))
        assertEquals(null, NovalGpioElectricalModel.seriesResistor(25, " "))
    }

    @Test
    fun rcChargingIsMonotonicAndApproachesSupplyWithoutOvershoot() {
        var previous = emptyMap<String, Double>()
        var voltage = 0.0
        repeat(100) {
            val result = NovalTransientElectricalModel.stepBackwardEuler(
                supply, resistor, capacitor, previous, 0.01
            )
            val point = result.capacitors["C1"]!!
            assertEquals("SOLVED", point.status)
            assertTrue(point.voltageVolts!! >= voltage - 1e-12)
            assertTrue(point.voltageVolts <= 3.3 + 1e-12)
            voltage = point.voltageVolts
            previous = mapOf("C1" to voltage)
        }
        assertTrue(voltage > 3.29)
    }

    @Test
    fun rcDischargeUsesStoredCapacitorVoltageAndCorrectCurrentDirection() {
        val dischargeResistors = listOf(DcResistor("RDIS", "CAP_PLUS", "GND", 1_000.0))
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            voltageSources = listOf(DcVoltageSource("GND", 0.0, "GND")),
            resistors = dischargeResistors,
            capacitors = capacitor,
            previousCapacitorVoltages = mapOf("C1" to 3.3),
            dtSeconds = 0.1
        )
        val point = result.capacitors["C1"]!!
        assertEquals("SOLVED", point.status)
        assertEquals(1.65, point.voltageVolts!!, 1e-9)
        assertEquals(-1.65, point.currentMilliAmps!!, 1e-9)
    }

    @Test
    fun capacitorRetainsChargeWhenNoLeakagePathExists() {
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            voltageSources = listOf(DcVoltageSource("GND", 0.0, "GND")),
            resistors = emptyList(),
            capacitors = capacitor,
            previousCapacitorVoltages = mapOf("C1" to 2.75),
            dtSeconds = 0.01
        )
        assertEquals(2.75, result.capacitors["C1"]!!.voltageVolts!!, 1e-9)
        assertEquals(0.0, result.capacitors["C1"]!!.leakageCurrentMilliAmps!!, 0.0)
    }

    @Test
    fun capacitorDielectricLeakageCausesMeasuredSelfDischarge() {
        val leakyCapacitor = listOf(
            TransientCapacitor(
                "C1", "CAP_PLUS", "GND", 100e-6,
                leakageResistanceOhms = 1_000_000.0
            )
        )
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            voltageSources = listOf(DcVoltageSource("GND", 0.0, "GND")),
            resistors = emptyList(),
            capacitors = leakyCapacitor,
            previousCapacitorVoltages = mapOf("C1" to 3.3),
            dtSeconds = 1.0
        )
        val point = result.capacitors["C1"]!!
        val expectedVoltage = 3.3 * 100e-6 / (100e-6 + 1.0 / 1_000_000.0)
        assertEquals("SOLVED", point.status)
        assertEquals(expectedVoltage, point.voltageVolts!!, 1e-9)
        assertTrue(point.currentMilliAmps!! < 0.0)
        assertTrue(point.leakageCurrentMilliAmps!! > 0.0)
        assertEquals(
            -point.currentMilliAmps!!,
            point.leakageCurrentMilliAmps!!,
            1e-9
        )
    }

    @Test
    fun capacitorSelfDischargeDecreasesMonotonicallyOverTime() {
        val leaky = listOf(
            TransientCapacitor(
                "C1", "CAP_PLUS", "GND", 100e-6,
                leakageResistanceOhms = 1_000_000.0
            )
        )
        var voltage = 3.3
        repeat(20) {
            val result = NovalTransientElectricalModel.stepBackwardEuler(
                voltageSources = listOf(DcVoltageSource("GND", 0.0, "GND")),
                resistors = emptyList(),
                capacitors = leaky,
                previousCapacitorVoltages = mapOf("C1" to voltage),
                dtSeconds = 1.0
            )
            val next = result.capacitors["C1"]!!.voltageVolts!!
            assertTrue("Self-discharge must not increase voltage", next < voltage)
            assertTrue("Self-discharge must not reverse capacitor polarity", next >= 0.0)
            voltage = next
        }
        assertTrue(voltage < 2.8)
    }

    @Test
    fun twoCapacitorsShareTheSameNodalNetwork() {
        val caps = listOf(
            TransientCapacitor("C1", "A", "GND", 100e-6),
            TransientCapacitor("C2", "B", "GND", 100e-6)
        )
        val resistors = listOf(
            DcResistor("R1", "VCC", "A", 1_000.0),
            DcResistor("R2", "A", "B", 1_000.0)
        )
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            supply, resistors, caps, emptyMap(), 0.01
        )
        assertEquals("SOLVED", result.capacitors["C1"]!!.status)
        assertEquals("SOLVED", result.capacitors["C2"]!!.status)
        assertTrue(result.capacitors["C1"]!!.voltageVolts!! >
            result.capacitors["C2"]!!.voltageVolts!!)
    }

    @Test
    fun capacitorWithoutVoltageReferenceIsMarkedFloating() {
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            voltageSources = emptyList(),
            resistors = listOf(DcResistor("R1", "A", "B", 1_000.0)),
            capacitors = listOf(TransientCapacitor("C1", "A", "B", 100e-6)),
            previousCapacitorVoltages = emptyMap(),
            dtSeconds = 0.01
        )
        assertTrue(result.floatingNodes.containsAll(setOf("A", "B")))
        assertEquals("FLOATING", result.capacitors["C1"]!!.status)
    }

    @Test
    fun invalidCapacitanceAndInvalidPreviousStateAreRejected() {
        val badValue = TransientCapacitor("BAD", "A", "GND", Double.NaN)
        val badState = TransientCapacitor("OLD", "B", "GND", 100e-6)
        val badLeakage = TransientCapacitor(
            "LEAK", "C", "GND", 100e-6, leakageResistanceOhms = 0.0
        )
        val badEsr = TransientCapacitor(
            "ESR", "D", "GND", 100e-6, esrOhms = Double.NaN
        )
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            voltageSources = listOf(DcVoltageSource("GND", 0.0, "GND")),
            resistors = emptyList(),
            capacitors = listOf(badValue, badState, badLeakage, badEsr),
            previousCapacitorVoltages = mapOf("OLD" to Double.NaN),
            dtSeconds = 0.01
        )
        assertEquals("INVALID", result.capacitors["BAD"]!!.status)
        assertEquals("INVALID", result.capacitors["OLD"]!!.status)
        assertEquals("INVALID", result.capacitors["LEAK"]!!.status)
        assertEquals("INVALID", result.capacitors["ESR"]!!.status)
        assertEquals(4, result.invalidCapacitors.size)
    }

    @Test
    fun invalidOrExtremeTimeStepsAreRejected() {
        for (dt in listOf(0.0, -0.01, Double.NaN, 2.0)) {
            val result = NovalTransientElectricalModel.stepBackwardEuler(
                supply, resistor, capacitor, emptyMap(), dt
            )
            assertTrue(result.invalidTimeStep)
            assertEquals("INVALID_DT", result.capacitors["C1"]!!.status)
        }
    }

    @Test
    fun capacitorNodeShortMarksBranchAsBypassed() {
        val cap = listOf(TransientCapacitor("C1", "VCC", "VCC", 100e-6))
        val result = NovalTransientElectricalModel.stepBackwardEuler(
            supply, emptyList(), cap, mapOf("C1" to 2.0), 0.01
        )
        assertEquals("BYPASSED", result.capacitors["C1"]!!.status)
        assertEquals(0.0, result.capacitors["C1"]!!.voltageVolts!!, 0.0)
    }
}
