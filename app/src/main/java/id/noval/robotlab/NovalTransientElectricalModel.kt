package id.noval.robotlab

import java.util.ArrayDeque
import kotlin.math.abs

/** A two-terminal capacitor. previousVoltageVolts is oriented nodeA minus nodeB. */
internal data class TransientCapacitor(
    val id: String,
    val nodeA: String,
    val nodeB: String,
    val capacitanceFarads: Double,
    val initialVoltageVolts: Double = 0.0,
    /** Optional parallel dielectric leakage resistance; null means ideal insulation. */
    val leakageResistanceOhms: Double? = null,
    /** Series equivalent resistance between the positive lead and capacitor dielectric. */
    val esrOhms: Double = 0.0
)

internal data class TransientResistorResult(
    val status: String,
    val voltageDropVolts: Double? = null,
    /** Signed current from nodeA to nodeB. */
    val currentMilliAmps: Double? = null,
    val powerMilliwatts: Double? = null
)

internal data class TransientCapacitorResult(
    val status: String,
    /** Voltage from the capacitor's positive/nodeA terminal to nodeB. */
    val voltageVolts: Double? = null,
    /** Signed current from nodeA to nodeB. */
    val currentMilliAmps: Double? = null,
    val storedEnergyMilliJoules: Double? = null,
    /** Signed internal leakage current from the dielectric core from nodeA to nodeB. */
    val leakageCurrentMilliAmps: Double? = null,
    /** Voltage measured at the external component terminals. */
    val terminalVoltageVolts: Double? = null,
    /** Signed current through the ESR branch from external nodeA toward the dielectric. */
    val seriesBranchCurrentMilliAmps: Double? = null,
    /** Signed voltage drop across the ESR from the positive lead to the dielectric. */
    val esrVoltageDropVolts: Double? = null,
    /** Dissipation in the ESR, always non-negative. */
    val esrPowerMilliwatts: Double? = null
)

internal data class TransientNetworkResult(
    val nodeVoltages: Map<String, Double>,
    val floatingNodes: Set<String>,
    val sourceConflicts: List<String>,
    val invalidResistors: List<String>,
    val invalidCapacitors: List<String>,
    val invalidTimeStep: Boolean = false,
    val resistors: Map<String, TransientResistorResult> = emptyMap(),
    val capacitors: Map<String, TransientCapacitorResult>
)

/**
 * Linear R-C network transient solver using backward Euler and a Norton
 * companion model for each capacitor. It solves all connected nodes together,
 * so parallel branches and multiple capacitors share the same nodal equations.
 *
 * This is not SPICE: inductors, nonlinear junction models, parasitics,
 * frequency-dependent models, thermal effects and device tolerances are absent.
 */
internal object NovalTransientElectricalModel {
    private const val MIN_RESISTANCE_OHMS = 1e-6
    private const val MAX_RESISTANCE_OHMS = 1e12
    private const val MIN_CAPACITANCE_FARADS = 1e-12
    private const val MAX_CAPACITANCE_FARADS = 10.0
    const val ILLUSTRATIVE_C1_ESR_OHMS = 2.0
    private const val MIN_LEAKAGE_RESISTANCE_OHMS = 1.0
    private const val MAX_LEAKAGE_RESISTANCE_OHMS = 1e12
    private const val MAX_ESR_OHMS = 1e6
    private const val MAX_ABSOLUTE_VOLTAGE = 100.0
    private const val SOURCE_TOLERANCE_VOLTS = 1e-9
    private const val PIVOT_EPSILON = 1e-18
    private const val MAX_UNKNOWN_NODES = 128

    /**
     * Convert a virtual ESP32 OUTPUT pin into its Thevenin-like ideal voltage
     * source for slow RC exercises. PWM and tone outputs are represented by
     * their average duty voltage, not by individual switching edges.
     */
    fun digitalOutputVoltage(
        mode: String,
        logicLevel: Int,
        pwmDuty: Int? = null
    ): Double? {
        if (mode != "OUTPUT") return null
        if (pwmDuty != null) {
            // Keep the electrical average in Double precision; the UI duty
            // helper intentionally returns Float for graphics interpolation.
            val duty = pwmDuty.coerceIn(0, NovalPwmModel.MAX_DUTY).toDouble() /
                NovalPwmModel.MAX_DUTY.toDouble()
            return 3.3 * duty
        }
        return if (logicLevel == 0) 0.0 else 3.3
    }

    /**
     * Advance the circuit by one time step. Backward Euler is numerically stable
     * for passive RC circuits, but introduces numerical damping; smaller steps
     * improve waveform resolution. dtSeconds must be between 1 µs and 1 s.
     *
     * The previous-capacitor-voltage map stores each capacitor's oriented
     * voltage (nodeA - nodeB). A capacitor not yet present in the map uses its
     * initialVoltageVolts value.
     */
    fun stepBackwardEuler(
        voltageSources: List<DcVoltageSource>,
        resistors: List<DcResistor>,
        capacitors: List<TransientCapacitor>,
        previousCapacitorVoltages: Map<String, Double>,
        dtSeconds: Double
    ): TransientNetworkResult {
        if (!dtSeconds.isFinite() || dtSeconds !in 1e-6..1.0) {
            return invalidTimeStepResult(resistors, capacitors)
        }

        val invalidSources = voltageSources.filter {
            it.node.isBlank() || it.label.isBlank() || !it.voltage.isFinite() ||
                abs(it.voltage) > MAX_ABSOLUTE_VOLTAGE
        }
        val groupedSources = voltageSources.filterNot { it in invalidSources }.groupBy { it.node }
        val conflictNodes = linkedSetOf<String>()
        val sourceConflicts = mutableListOf<String>()
        groupedSources.forEach { (node, group) ->
            val minimum = group.minOf { it.voltage }
            val maximum = group.maxOf { it.voltage }
            if (maximum - minimum > SOURCE_TOLERANCE_VOLTS) {
                conflictNodes.add(node)
                sourceConflicts.add("Sumber tegangan bertabrakan pada net $node.")
            }
        }
        invalidSources.forEach {
            sourceConflicts.add("Sumber tegangan transien tidak valid: ${it.label.ifBlank { it.node }}.")
        }

        val validResistors = mutableListOf<DcResistor>()
        val invalidResistors = mutableListOf<String>()
        resistors.forEach { resistor ->
            val valid = resistor.id.isNotBlank() && resistor.nodeA.isNotBlank() &&
                resistor.nodeB.isNotBlank() && resistor.resistanceOhms.isFinite() &&
                resistor.resistanceOhms in MIN_RESISTANCE_OHMS..MAX_RESISTANCE_OHMS
            if (valid) validResistors.add(resistor)
            else invalidResistors.add("Resistor ${resistor.id.ifBlank { "?" }} tidak valid.")
        }

        val validCapacitors = linkedMapOf<String, TransientCapacitor>()
        val previousVoltages = mutableMapOf<String, Double>()
        val invalidCapacitors = mutableListOf<String>()
        capacitors.forEach { capacitor ->
            val previous = previousCapacitorVoltages[capacitor.id] ?: capacitor.initialVoltageVolts
            val valid = capacitor.id.isNotBlank() && capacitor.nodeA.isNotBlank() &&
                capacitor.nodeB.isNotBlank() && capacitor.capacitanceFarads.isFinite() &&
                capacitor.capacitanceFarads in MIN_CAPACITANCE_FARADS..MAX_CAPACITANCE_FARADS &&
                capacitor.initialVoltageVolts.isFinite() &&
                abs(capacitor.initialVoltageVolts) <= MAX_ABSOLUTE_VOLTAGE &&
                (capacitor.leakageResistanceOhms == null ||
                    (capacitor.leakageResistanceOhms.isFinite() &&
                        capacitor.leakageResistanceOhms in MIN_LEAKAGE_RESISTANCE_OHMS..MAX_LEAKAGE_RESISTANCE_OHMS)) &&
                capacitor.esrOhms.isFinite() && capacitor.esrOhms in 0.0..MAX_ESR_OHMS &&
                previous.isFinite() && abs(previous) <= MAX_ABSOLUTE_VOLTAGE
            if (valid && !validCapacitors.containsKey(capacitor.id)) {
                validCapacitors[capacitor.id] = capacitor
                previousVoltages[capacitor.id] = previous
            } else {
                invalidCapacitors.add("Kapasitor ${capacitor.id.ifBlank { "?" }} memiliki nilai, kondisi awal, atau terminal tidak valid.")
            }
        }

        val fixedVoltages = groupedSources
            .filterKeys { it !in conflictNodes }
            .mapValues { (_, group) -> group.first().voltage }

        // A non-zero ESR creates an internal dielectric node; leakage and
        // capacitance are connected to this node, behind the series resistance.
        fun coreNode(capacitor: TransientCapacitor): String =
            if (capacitor.esrOhms > 0.0) "\u0000NOVAL_CAP_CORE:${capacitor.id}" else capacitor.nodeA

        val adjacency = mutableMapOf<String, MutableSet<String>>()
        val allNodes = linkedSetOf<String>()
        allNodes.addAll(groupedSources.keys)
        fun connect(a: String, b: String) {
            allNodes.add(a)
            allNodes.add(b)
            if (a != b) {
                adjacency.getOrPut(a) { linkedSetOf() }.add(b)
                adjacency.getOrPut(b) { linkedSetOf() }.add(a)
            }
        }
        validResistors.forEach { connect(it.nodeA, it.nodeB) }
        validCapacitors.values.forEach { capacitor ->
            val internalNode = coreNode(capacitor)
            if (capacitor.esrOhms > 0.0) connect(capacitor.nodeA, internalNode)
            connect(internalNode, capacitor.nodeB)
        }

        val nodeVoltages = linkedMapOf<String, Double>()
        nodeVoltages.putAll(fixedVoltages)
        val floatingNodes = linkedSetOf<String>()
        val visited = mutableSetOf<String>()

        for (start in allNodes) {
            if (!visited.add(start)) continue
            val component = linkedSetOf<String>()
            val queue = ArrayDeque<String>()
            queue.add(start)
            component.add(start)
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                for (next in adjacency[current].orEmpty()) {
                    if (visited.add(next)) {
                        component.add(next)
                        queue.add(next)
                    }
                }
            }

            if (component.any { it in conflictNodes }) {
                floatingNodes.addAll(component.filter { it !in fixedVoltages })
                continue
            }
            if (component.none { it in fixedVoltages }) {
                // The capacitor can retain differential voltage but a network
                // with no reference cannot yield absolute node voltages.
                floatingNodes.addAll(component)
                continue
            }

            val unknownNodes = component.filter { it !in fixedVoltages }
            if (unknownNodes.isEmpty()) continue
            if (unknownNodes.size > MAX_UNKNOWN_NODES) {
                floatingNodes.addAll(unknownNodes)
                continue
            }

            val indices = unknownNodes.withIndex().associate { it.value to it.index }
            val matrix = Array(unknownNodes.size) { DoubleArray(unknownNodes.size) }
            val rhs = DoubleArray(unknownNodes.size)

            fun stampConductance(nodeA: String, nodeB: String, conductance: Double) {
                val a = indices[nodeA]
                val b = indices[nodeB]
                if (a != null) {
                    matrix[a][a] += conductance
                    if (b != null) matrix[a][b] -= conductance
                    else rhs[a] += conductance * (fixedVoltages[nodeB] ?: return)
                }
                if (b != null) {
                    matrix[b][b] += conductance
                    if (a != null) matrix[b][a] -= conductance
                    else rhs[b] += conductance * (fixedVoltages[nodeA] ?: return)
                }
            }

            validResistors.forEach { resistor ->
                if (resistor.nodeA in component && resistor.nodeB in component &&
                    resistor.nodeA != resistor.nodeB) {
                    stampConductance(resistor.nodeA, resistor.nodeB, 1.0 / resistor.resistanceOhms)
                }
            }

            validCapacitors.values.forEach { capacitor ->
                val internalNode = coreNode(capacitor)
                if (internalNode !in component || capacitor.nodeB !in component ||
                    (capacitor.nodeA == capacitor.nodeB && capacitor.esrOhms == 0.0)) return@forEach
                if (capacitor.esrOhms > 0.0) {
                    stampConductance(
                        capacitor.nodeA,
                        internalNode,
                        1.0 / capacitor.esrOhms
                    )
                }
                val capacitanceConductance = capacitor.capacitanceFarads / dtSeconds
                val leakageConductance = capacitor.leakageResistanceOhms?.let { 1.0 / it } ?: 0.0
                val conductance = capacitanceConductance + leakageConductance
                val previous = previousVoltages[capacitor.id] ?: 0.0
                val a = indices[internalNode]
                val b = indices[capacitor.nodeB]
                if (a != null) {
                    matrix[a][a] += conductance
                    rhs[a] += capacitanceConductance * previous
                    if (b != null) matrix[a][b] -= conductance
                    else rhs[a] += conductance * (fixedVoltages[capacitor.nodeB] ?: 0.0)
                }
                if (b != null) {
                    matrix[b][b] += conductance
                    rhs[b] -= capacitanceConductance * previous
                    if (a != null) matrix[b][a] -= conductance
                    else rhs[b] += conductance * (fixedVoltages[capacitor.nodeA] ?: 0.0)
                }
            }

            val solution = solveLinearSystem(matrix, rhs)
            if (solution == null) {
                floatingNodes.addAll(unknownNodes)
            } else {
                unknownNodes.forEachIndexed { index, node ->
                    nodeVoltages[node] = solution[index]
                }
            }
        }

        val resistorResults = linkedMapOf<String, TransientResistorResult>()
        resistors.forEach { resistor ->
            if (resistor !in validResistors) {
                resistorResults[resistor.id] = TransientResistorResult("INVALID")
                return@forEach
            }
            if (resistor.nodeA == resistor.nodeB) {
                resistorResults[resistor.id] = TransientResistorResult("BYPASSED", 0.0, 0.0, 0.0)
                return@forEach
            }
            val va = nodeVoltages[resistor.nodeA]
            val vb = nodeVoltages[resistor.nodeB]
            if (va == null || vb == null || resistor.nodeA in conflictNodes ||
                resistor.nodeB in conflictNodes) {
                resistorResults[resistor.id] = TransientResistorResult("FLOATING")
                return@forEach
            }
            val drop = va - vb
            val currentAmps = drop / resistor.resistanceOhms
            val powerMilliwatts = drop * drop / resistor.resistanceOhms * 1_000.0
            resistorResults[resistor.id] = if (
                drop.isFinite() && currentAmps.isFinite() && powerMilliwatts.isFinite()
            ) {
                TransientResistorResult("SOLVED", drop, currentAmps * 1_000.0, powerMilliwatts)
            } else {
                TransientResistorResult("INVALID")
            }
        }

        val capacitorResults = linkedMapOf<String, TransientCapacitorResult>()
        capacitors.forEach { capacitor ->
            if (capacitor !in validCapacitors.values) {
                capacitorResults[capacitor.id] = TransientCapacitorResult("INVALID")
                return@forEach
            }
            if (capacitor.nodeA == capacitor.nodeB && capacitor.esrOhms == 0.0) {
                capacitorResults[capacitor.id] = TransientCapacitorResult(
                    status = "BYPASSED",
                    voltageVolts = 0.0,
                    currentMilliAmps = 0.0,
                    storedEnergyMilliJoules = 0.0,
                    leakageCurrentMilliAmps = 0.0,
                    terminalVoltageVolts = 0.0,
                    seriesBranchCurrentMilliAmps = 0.0,
                    esrVoltageDropVolts = 0.0,
                    esrPowerMilliwatts = 0.0
                )
                return@forEach
            }
            val terminalA = nodeVoltages[capacitor.nodeA]
            val terminalB = nodeVoltages[capacitor.nodeB]
            val internalA = nodeVoltages[coreNode(capacitor)]
            if (terminalA == null || terminalB == null || internalA == null ||
                capacitor.nodeA in conflictNodes || capacitor.nodeB in conflictNodes ||
                coreNode(capacitor) in conflictNodes) {
                capacitorResults[capacitor.id] = TransientCapacitorResult("FLOATING")
                return@forEach
            }
            val terminalVoltage = terminalA - terminalB
            val voltage = internalA - terminalB
            val previous = previousVoltages[capacitor.id] ?: capacitor.initialVoltageVolts
            val currentAmps = capacitor.capacitanceFarads * (voltage - previous) / dtSeconds
            val leakageCurrentAmps = capacitor.leakageResistanceOhms?.let { voltage / it } ?: 0.0
            val esrDropVolts = terminalVoltage - voltage
            val seriesCurrentAmps = if (capacitor.esrOhms > 0.0) {
                esrDropVolts / capacitor.esrOhms
            } else {
                currentAmps + leakageCurrentAmps
            }
            val esrPowerMilliwatts = seriesCurrentAmps * seriesCurrentAmps *
                capacitor.esrOhms * 1_000.0
            val energyMilliJoules = 0.5 * capacitor.capacitanceFarads * voltage * voltage * 1_000.0
            if (!terminalVoltage.isFinite() || !voltage.isFinite() ||
                !currentAmps.isFinite() || !leakageCurrentAmps.isFinite() ||
                !seriesCurrentAmps.isFinite() || !esrDropVolts.isFinite() ||
                !esrPowerMilliwatts.isFinite() || !energyMilliJoules.isFinite()) {
                capacitorResults[capacitor.id] = TransientCapacitorResult("INVALID")
            } else {
                capacitorResults[capacitor.id] = TransientCapacitorResult(
                    status = if (capacitor.nodeA == capacitor.nodeB) "BYPASSED" else "SOLVED",
                    voltageVolts = voltage,
                    currentMilliAmps = currentAmps * 1_000.0,
                    storedEnergyMilliJoules = energyMilliJoules,
                    leakageCurrentMilliAmps = leakageCurrentAmps * 1_000.0,
                    terminalVoltageVolts = terminalVoltage,
                    seriesBranchCurrentMilliAmps = seriesCurrentAmps * 1_000.0,
                    esrVoltageDropVolts = esrDropVolts,
                    esrPowerMilliwatts = esrPowerMilliwatts
                )
            }
        }

        return TransientNetworkResult(
            nodeVoltages = nodeVoltages,
            floatingNodes = floatingNodes,
            sourceConflicts = sourceConflicts,
            invalidResistors = invalidResistors,
            invalidCapacitors = invalidCapacitors,
            resistors = resistorResults,
            capacitors = capacitorResults
        )
    }

    private fun invalidTimeStepResult(
        resistors: List<DcResistor>,
        capacitors: List<TransientCapacitor>
    ) = TransientNetworkResult(
        nodeVoltages = emptyMap(),
        floatingNodes = emptySet(),
        sourceConflicts = emptyList(),
        invalidResistors = emptyList(),
        invalidCapacitors = listOf("Langkah waktu RC harus berada pada rentang 1 µs sampai 1 s."),
        invalidTimeStep = true,
        resistors = resistors.associate { it.id to TransientResistorResult("INVALID_DT") },
        capacitors = capacitors.associate { it.id to TransientCapacitorResult("INVALID_DT") }
    )

    private fun solveLinearSystem(input: Array<DoubleArray>, inputRight: DoubleArray): DoubleArray? {
        val size = inputRight.size
        if (size == 0) return DoubleArray(0)
        val matrix = Array(size) { row -> input[row].copyOf() }
        val rhs = inputRight.copyOf()

        for (column in 0 until size) {
            var pivotRow = column
            var pivotMagnitude = abs(matrix[column][column])
            for (row in column + 1 until size) {
                val magnitude = abs(matrix[row][column])
                if (magnitude > pivotMagnitude) {
                    pivotMagnitude = magnitude
                    pivotRow = row
                }
            }
            if (!pivotMagnitude.isFinite() || pivotMagnitude <= PIVOT_EPSILON) return null

            if (pivotRow != column) {
                val rowSwap = matrix[column]
                matrix[column] = matrix[pivotRow]
                matrix[pivotRow] = rowSwap
                val valueSwap = rhs[column]
                rhs[column] = rhs[pivotRow]
                rhs[pivotRow] = valueSwap
            }

            val pivot = matrix[column][column]
            for (entry in column until size) matrix[column][entry] /= pivot
            rhs[column] /= pivot

            for (row in 0 until size) {
                if (row == column) continue
                val factor = matrix[row][column]
                if (factor == 0.0) continue
                for (entry in column until size) {
                    matrix[row][entry] -= factor * matrix[column][entry]
                }
                rhs[row] -= factor * rhs[column]
            }
        }
        return rhs.takeIf { values -> values.all { it.isFinite() } }
    }
}


/**
 * Educational Thevenin model for an ESP32 digital output pad.
 *
 * The 40-ohm series resistance and 20 mA warning threshold are representative
 * teaching parameters, not guaranteed ESP32 datasheet limits. The warning
 * detects an out-of-range modelled branch current; it does not clamp it.
 */
internal object NovalGpioElectricalModel {
    const val DEFAULT_OUTPUT_RESISTANCE_OHMS = 40.0
    const val WARNING_CURRENT_MILLIAMPS = 20.0

    fun source(pin: Int, voltageVolts: Double): DcVoltageSource? {
        // ESP32 GPIO34..39 are input-only on the original ESP32 family.
        if (pin !in 0..33 || !voltageVolts.isFinite() || voltageVolts !in 0.0..3.3) {
            return null
        }
        return DcVoltageSource(
            node = "__noval_gpio_drive_$pin",
            voltage = voltageVolts,
            label = "ESP32 GPIO$pin output driver"
        )
    }

    fun seriesResistor(pin: Int, outputNode: String): DcResistor? {
        if (pin !in 0..33 || outputNode.isBlank()) return null
        return DcResistor(
            id = "GPIO${pin}_ROUT",
            nodeA = "__noval_gpio_drive_$pin",
            nodeB = outputNode,
            resistanceOhms = DEFAULT_OUTPUT_RESISTANCE_OHMS
        )
    }

    fun exceedsWarningCurrent(currentMilliAmps: Double?): Boolean =
        currentMilliAmps?.let {
            it.isFinite() && kotlin.math.abs(it) > WARNING_CURRENT_MILLIAMPS
        } ?: false
}
