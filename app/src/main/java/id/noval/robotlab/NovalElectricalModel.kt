package id.noval.robotlab

/**
 * Small, explicit electrical calculations used by the NOVAL training circuits.
 * This is not a general-purpose SPICE solver.
 */
internal data class DividerCalculation(
    val outputVoltage: Double,
    val currentMilliAmps: Double,
    val upperPowerMilliwatts: Double,
    val lowerPowerMilliwatts: Double
)

internal object NovalElectricalModel {
    /**
     * Computes an ideal two-resistor divider. The upper resistor is connected
     * from the source to the output node; the lower resistor is from output to GND.
     * Returns null for invalid or non-finite input values.
     */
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
     * The ESP32 3V3 pin must not be directly joined to either modeled 5 V rail.
     * Returns fault messages using the supplied circuit-node equivalence check.
     */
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
