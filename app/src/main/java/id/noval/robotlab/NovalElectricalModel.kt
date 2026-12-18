package id.noval.robotlab

import java.util.ArrayDeque
import kotlin.math.abs

internal data class DividerCalculation(
    val outputVoltage: Double,
    val currentMilliAmps: Double,
    val upperPowerMilliwatts: Double,
    val lowerPowerMilliwatts: Double
)

internal data class DcVoltageSource(
    val node: String,
    val voltage: Double,
    val label: String
)

internal data class DcResistor(
    val id: String,
    val nodeA: String,
    val nodeB: String,
    val resistanceOhms: Double
)

internal data class DcBranchResult(
    val status: String,
    val voltageDropVolts: Double? = null,
    /** Signed current from nodeA to nodeB. */
    val currentMilliAmps: Double? = null,
    val powerMilliwatts: Double? = null
)

internal data class DcNetworkResult(
    val nodeVoltages: Map<String, Double>,
    val floatingNodes: Set<String>,
    val sourceConflicts: List<String>,
    val invalidResistors: List<String>,
    val branches: Map<String, DcBranchResult>
) {
    val floatingResistorCount: Int
        get() = branches.values.count { it.status == "FLOATING" }
    val solvedResistorCount: Int
        get() = branches.values.count { it.status == "SOLVED" }
}

/**
 * Deterministic educational DC nodal solver for ideal voltage nodes and
 * linear resistors. This is deliberately not a general-purpose SPICE engine.
 */
internal object NovalElectricalModel {
    private const val MIN_RESISTANCE_OHMS = 1e-6
    private const val MAX_RESISTANCE_OHMS = 1e12
    private const val SOURCE_TOLERANCE_VOLTS = 1e-9
    private const val PIVOT_EPSILON = 1e-18

    /** Legacy closed-form helper retained for compatibility with older lessons. */
    fun calculateDividerVoltage(
        sourceVolts: Double,
        upperResistanceOhms: Double,
        lowerResistanceOhms: Double
    ): DividerCalculation? {
        if (!sourceVolts.isFinite() || sourceVolts < 0.0) return null
        if (!upperResistanceOhms.isFinite() || upperResistanceOhms <= 0.0) return null
        if (!lowerResistanceOhms.isFinite() || lowerResistanceOhms <= 0.0) return null

        val totalResistance = upperResistanceOhms + lowerResistanceOhms
        if (!totalResistance.isFinite() || totalResistance <= 0.0) return null
        val currentAmps = sourceVolts / totalResistance
        val outputVoltage = currentAmps * lowerResistanceOhms
        if (!currentAmps.isFinite() || !outputVoltage.isFinite()) return null

        return DividerCalculation(
            outputVoltage = outputVoltage,
            currentMilliAmps = currentAmps * 1_000.0,
            upperPowerMilliwatts = currentAmps * currentAmps * upperResistanceOhms * 1_000.0,
            lowerPowerMilliwatts = currentAmps * currentAmps * lowerResistanceOhms * 1_000.0
        )
    }

    /**
     * Solves a resistor network by nodal conductance analysis.
     * Fixed voltage nodes can differ in voltage if they are separate nodes
     * joined by resistors. A conflict exists only when incompatible ideal
     * sources are collapsed onto the same electrical net.
     */
    fun solveDcNetwork(
        voltageSources: List<DcVoltageSource>,
        resistors: List<DcResistor>
    ): DcNetworkResult {
        val invalidSources = voltageSources.filter {
            it.node.isBlank() || it.label.isBlank() || !it.voltage.isFinite()
        }
        val groupedSources = voltageSources.filterNot { it in invalidSources }.groupBy { it.node }
        val sourceConflicts = mutableListOf<String>()
        val conflictNodes = mutableSetOf<String>()

        for ((node, group) in groupedSources) {
            val minimum = group.minOf { it.voltage }
            val maximum = group.maxOf { it.voltage }
            if (maximum - minimum > SOURCE_TOLERANCE_VOLTS) {
                conflictNodes.add(node)
                val labels = group.joinToString(" / ") {
                    "${it.label}=${"%.3f".format(java.util.Locale.US, it.voltage)}V"
                }
                sourceConflicts.add("Sumber tegangan bertabrakan pada net $node: $labels.")
            }
        }
        invalidSources.forEach {
            sourceConflicts.add("Sumber tegangan tidak valid: ${it.label.ifBlank { it.node }}.")
        }

        val invalidResistors = mutableListOf<String>()
        val validResistors = resistors.filter { resistor ->
            val valid = resistor.id.isNotBlank() &&
                resistor.nodeA.isNotBlank() && resistor.nodeB.isNotBlank() &&
                resistor.resistanceOhms.isFinite() &&
                resistor.resistanceOhms in MIN_RESISTANCE_OHMS..MAX_RESISTANCE_OHMS
            if (!valid) {
                invalidResistors.add("Resistor ${resistor.id.ifBlank { "?" }} memiliki nilai atau terminal tidak valid.")
            }
            valid
        }

        val fixedVoltages = groupedSources
            .filterKeys { it !in conflictNodes }
            .mapValues { (_, group) -> group.first().voltage }

        val adjacency = mutableMapOf<String, MutableSet<String>>()
        val allNodes = linkedSetOf<String>()
        allNodes.addAll(groupedSources.keys)
        validResistors.forEach { resistor ->
            allNodes.add(resistor.nodeA)
            allNodes.add(resistor.nodeB)
            if (resistor.nodeA != resistor.nodeB) {
                adjacency.getOrPut(resistor.nodeA) { linkedSetOf() }.add(resistor.nodeB)
                adjacency.getOrPut(resistor.nodeB) { linkedSetOf() }.add(resistor.nodeA)
            }
        }

        val nodeVoltages = linkedMapOf<String, Double>()
        fixedVoltages.forEach { (node, voltage) -> nodeVoltages[node] = voltage }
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
                floatingNodes.addAll(component)
                continue
            }

            val unknownNodes = component.filter { it !in fixedVoltages }
            if (unknownNodes.isEmpty()) continue
            if (unknownNodes.size > 128) {
                floatingNodes.addAll(unknownNodes)
                continue
            }

            val indices = unknownNodes.withIndex().associate { it.value to it.index }
            val matrix = Array(unknownNodes.size) { DoubleArray(unknownNodes.size) }
            val rightHandSide = DoubleArray(unknownNodes.size)

            for (resistor in validResistors) {
                if (resistor.nodeA !in component || resistor.nodeB !in component ||
                    resistor.nodeA == resistor.nodeB) continue

                val conductance = 1.0 / resistor.resistanceOhms
                val a = indices[resistor.nodeA]
                val b = indices[resistor.nodeB]

                if (a != null) {
                    matrix[a][a] += conductance
                    if (b != null) {
                        matrix[a][b] -= conductance
                    } else {
                        val fixed = fixedVoltages[resistor.nodeB] ?: continue
                        rightHandSide[a] += conductance * fixed
                    }
                }
                if (b != null) {
                    matrix[b][b] += conductance
                    if (a != null) {
                        matrix[b][a] -= conductance
                    } else {
                        val fixed = fixedVoltages[resistor.nodeA] ?: continue
                        rightHandSide[b] += conductance * fixed
                    }
                }
            }

            val solution = solveLinearSystem(matrix, rightHandSide)
            if (solution == null) {
                floatingNodes.addAll(unknownNodes)
            } else {
                unknownNodes.forEachIndexed { index, node ->
                    nodeVoltages[node] = solution[index]
                }
            }
        }

        val branchResults = linkedMapOf<String, DcBranchResult>()
        for (resistor in resistors) {
            if (resistor !in validResistors) {
                branchResults[resistor.id] = DcBranchResult(status = "INVALID")
                continue
            }
            if (resistor.nodeA == resistor.nodeB) {
                branchResults[resistor.id] = DcBranchResult(
                    status = "BYPASSED",
                    voltageDropVolts = 0.0,
                    currentMilliAmps = 0.0,
                    powerMilliwatts = 0.0
                )
                continue
            }

            val voltageA = nodeVoltages[resistor.nodeA]
            val voltageB = nodeVoltages[resistor.nodeB]
            if (voltageA == null || voltageB == null ||
                resistor.nodeA in conflictNodes || resistor.nodeB in conflictNodes) {
                branchResults[resistor.id] = DcBranchResult(status = "FLOATING")
                continue
            }

            val drop = voltageA - voltageB
            val currentAmps = drop / resistor.resistanceOhms
            val powerWatts = drop * drop / resistor.resistanceOhms
            branchResults[resistor.id] = DcBranchResult(
                status = "SOLVED",
                voltageDropVolts = drop,
                currentMilliAmps = currentAmps * 1_000.0,
                powerMilliwatts = powerWatts * 1_000.0
            )
        }

        return DcNetworkResult(
            nodeVoltages = nodeVoltages,
            floatingNodes = floatingNodes,
            sourceConflicts = sourceConflicts,
            invalidResistors = invalidResistors,
            branches = branchResults
        )
    }

    private fun solveLinearSystem(
        input: Array<DoubleArray>,
        inputRight: DoubleArray
    ): DoubleArray? {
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

    /** Detects a 3.3 V ESP32 rail directly joined to a modeled 5 V rail. */
    fun powerDomainFaults(sameNode: (String, String) -> Boolean): List<String> {
        val faults = mutableListOf<String>()
        if (sameNode("esp-3V3", "esp-VIN5V")) {
            faults.add("3V3 ESP32 tersambung langsung ke VIN/5V.")
        }
        if (sameNode("esp-3V3", "ext5-vcc")) {
            faults.add("3V3 ESP32 tersambung langsung ke suplai eksternal +5V.")
        }
        return faults
    }
}
