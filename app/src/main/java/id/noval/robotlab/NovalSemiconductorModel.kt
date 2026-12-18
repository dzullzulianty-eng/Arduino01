package id.noval.robotlab

import kotlin.math.max
import kotlin.math.min

/**
 * Component-level piecewise-linear semiconductor approximation.
 *
 * The LED model includes a forward knee and dynamic resistance. The NPN
 * model uses a base-emitter knee, current gain and a saturation voltage.
 * It is not a SPICE BJT model and must not be used for hardware design.
 */
internal object NovalSemiconductorModel {
    const val DEFAULT_RED_LED_FORWARD_VOLTS = 2.0
    const val DEFAULT_LED_DYNAMIC_RESISTANCE_OHMS = 12.0
    const val DEFAULT_LED_NOMINAL_CURRENT_MA = 5.0
    const val DEFAULT_LED_MAX_CONTINUOUS_CURRENT_MA = 20.0

    const val DEFAULT_NPN_BETA = 100.0
    const val DEFAULT_NPN_BASE_EMITTER_VOLTS = 0.70
    const val DEFAULT_NPN_SATURATION_VOLTS = 0.20

    private const val MAX_MODEL_VOLTAGE_VOLTS = 100.0
    private const val MIN_MODEL_RESISTANCE_OHMS = 1e-3
    private const val MAX_MODEL_RESISTANCE_OHMS = 1e12
    private const val MAX_MODEL_CURRENT_MILLIAMPS = 1_000.0
    private const val MAX_MODEL_CURRENT_GAIN = 1_000.0

    data class LedOperatingPoint(
        val status: String,
        val peakCurrentMilliAmps: Double = 0.0,
        val averageCurrentMilliAmps: Double = 0.0,
        val forwardVoltageVolts: Double = 0.0,
        val resistorVoltageVolts: Double = 0.0,
        val ledPowerMilliwatts: Double = 0.0,
        val resistorPowerMilliwatts: Double = 0.0,
        val brightnessFraction: Double = 0.0,
        val overCurrent: Boolean = false
    )

    data class NpnOperatingPoint(
        val status: String,
        val baseCurrentPeakMilliAmps: Double = 0.0,
        val baseCurrentAverageMilliAmps: Double = 0.0,
        val collectorCurrentPeakMilliAmps: Double = 0.0,
        val collectorCurrentAverageMilliAmps: Double = 0.0,
        val collectorEmitterVoltageVolts: Double = 0.0,
        val baseResistorPowerMilliwatts: Double = 0.0,
        val led: LedOperatingPoint = LedOperatingPoint("NO_DRIVE")
    )

    fun solveDirectLed(
        sourceVoltageVolts: Double,
        dutyFraction: Double,
        seriesResistanceOhms: Double,
        ledForwardVoltageVolts: Double = DEFAULT_RED_LED_FORWARD_VOLTS,
        ledDynamicResistanceOhms: Double = DEFAULT_LED_DYNAMIC_RESISTANCE_OHMS,
        nominalCurrentMilliAmps: Double = DEFAULT_LED_NOMINAL_CURRENT_MA,
        maxContinuousCurrentMilliAmps: Double = DEFAULT_LED_MAX_CONTINUOUS_CURRENT_MA
    ): LedOperatingPoint {
        if (!validLedInputs(
                sourceVoltageVolts, dutyFraction, seriesResistanceOhms,
                ledForwardVoltageVolts, ledDynamicResistanceOhms,
                nominalCurrentMilliAmps, maxContinuousCurrentMilliAmps
            )) return LedOperatingPoint("INVALID")

        if (dutyFraction <= 0.0 || sourceVoltageVolts <= ledForwardVoltageVolts) {
            return LedOperatingPoint("NO_DRIVE")
        }

        val peakAmps = (sourceVoltageVolts - ledForwardVoltageVolts) /
            (seriesResistanceOhms + ledDynamicResistanceOhms)
        return ledPoint(
            peakCurrentAmps = peakAmps,
            dutyFraction = dutyFraction,
            seriesResistanceOhms = seriesResistanceOhms,
            ledDynamicResistanceOhms = ledDynamicResistanceOhms,
            ledForwardVoltageVolts = ledForwardVoltageVolts,
            nominalCurrentMilliAmps = nominalCurrentMilliAmps,
            maxContinuousCurrentMilliAmps = maxContinuousCurrentMilliAmps
        )
    }

    fun solveNpnLed(
        supplyVoltageVolts: Double,
        gpioDriveVoltageVolts: Double,
        dutyFraction: Double,
        ledSeriesResistanceOhms: Double,
        baseResistanceOhms: Double,
        ledForwardVoltageVolts: Double = DEFAULT_RED_LED_FORWARD_VOLTS,
        ledDynamicResistanceOhms: Double = DEFAULT_LED_DYNAMIC_RESISTANCE_OHMS,
        baseEmitterVoltageVolts: Double = DEFAULT_NPN_BASE_EMITTER_VOLTS,
        collectorEmitterSaturationVolts: Double = DEFAULT_NPN_SATURATION_VOLTS,
        currentGain: Double = DEFAULT_NPN_BETA,
        nominalLedCurrentMilliAmps: Double = DEFAULT_LED_NOMINAL_CURRENT_MA,
        maxLedCurrentMilliAmps: Double = DEFAULT_LED_MAX_CONTINUOUS_CURRENT_MA
    ): NpnOperatingPoint {
        val valid = supplyVoltageVolts.isFinite() && supplyVoltageVolts >= 0.0 &&
            gpioDriveVoltageVolts.isFinite() && gpioDriveVoltageVolts in 0.0..MAX_MODEL_VOLTAGE_VOLTS &&
            supplyVoltageVolts <= MAX_MODEL_VOLTAGE_VOLTS &&
            dutyFraction.isFinite() && dutyFraction in 0.0..1.0 &&
            ledSeriesResistanceOhms.isFinite() &&
                ledSeriesResistanceOhms in MIN_MODEL_RESISTANCE_OHMS..MAX_MODEL_RESISTANCE_OHMS &&
            baseResistanceOhms.isFinite() &&
                baseResistanceOhms in MIN_MODEL_RESISTANCE_OHMS..MAX_MODEL_RESISTANCE_OHMS &&
            ledForwardVoltageVolts.isFinite() && ledForwardVoltageVolts in 0.0..MAX_MODEL_VOLTAGE_VOLTS &&
            ledDynamicResistanceOhms.isFinite() &&
                ledDynamicResistanceOhms in 0.0..MAX_MODEL_RESISTANCE_OHMS &&
            baseEmitterVoltageVolts.isFinite() && baseEmitterVoltageVolts in 0.0..MAX_MODEL_VOLTAGE_VOLTS &&
            collectorEmitterSaturationVolts.isFinite() &&
                collectorEmitterSaturationVolts in 0.0..MAX_MODEL_VOLTAGE_VOLTS &&
            currentGain.isFinite() && currentGain in 0.0..MAX_MODEL_CURRENT_GAIN && currentGain > 0.0 &&
            nominalLedCurrentMilliAmps.isFinite() &&
                nominalLedCurrentMilliAmps in 0.0..MAX_MODEL_CURRENT_MILLIAMPS && nominalLedCurrentMilliAmps > 0.0 &&
            maxLedCurrentMilliAmps.isFinite() &&
                maxLedCurrentMilliAmps in 0.0..MAX_MODEL_CURRENT_MILLIAMPS && maxLedCurrentMilliAmps > 0.0
        if (!valid) return NpnOperatingPoint("INVALID")
        if (dutyFraction <= 0.0) return NpnOperatingPoint("OFF", collectorEmitterVoltageVolts = supplyVoltageVolts)

        val baseDrive = max(0.0, gpioDriveVoltageVolts - baseEmitterVoltageVolts)
        val baseCurrentAmps = baseDrive / baseResistanceOhms
        val maximumLoadCurrentAmps = max(
            0.0,
            (supplyVoltageVolts - ledForwardVoltageVolts - collectorEmitterSaturationVolts) /
                (ledSeriesResistanceOhms + ledDynamicResistanceOhms)
        )
        if (baseCurrentAmps <= 0.0 || maximumLoadCurrentAmps <= 0.0) {
            return NpnOperatingPoint("OFF", collectorEmitterVoltageVolts = supplyVoltageVolts)
        }

        val betaLimitedCurrentAmps = baseCurrentAmps * currentGain
        val collectorCurrentAmps = min(betaLimitedCurrentAmps, maximumLoadCurrentAmps)
        val led = ledPoint(
            peakCurrentAmps = collectorCurrentAmps,
            dutyFraction = dutyFraction,
            seriesResistanceOhms = ledSeriesResistanceOhms,
            ledDynamicResistanceOhms = ledDynamicResistanceOhms,
            ledForwardVoltageVolts = ledForwardVoltageVolts,
            nominalCurrentMilliAmps = nominalLedCurrentMilliAmps,
            maxContinuousCurrentMilliAmps = maxLedCurrentMilliAmps
        )
        val collectorEmitterVolts = if (collectorCurrentAmps <= 0.0) {
            supplyVoltageVolts
        } else {
            (supplyVoltageVolts - led.forwardVoltageVolts -
                collectorCurrentAmps * ledSeriesResistanceOhms).coerceIn(
                collectorEmitterSaturationVolts, supplyVoltageVolts
            )
        }
        val saturated = betaLimitedCurrentAmps >= maximumLoadCurrentAmps
        val baseCurrentMilliAmps = baseCurrentAmps * 1_000.0
        val baseAverageMilliAmps = baseCurrentMilliAmps * dutyFraction
        val baseResistorPowerMilliwatts =
            baseCurrentAmps * baseCurrentAmps * baseResistanceOhms * dutyFraction * 1_000.0

        return NpnOperatingPoint(
            status = if (saturated) "SATURATED" else "ACTIVE",
            baseCurrentPeakMilliAmps = baseCurrentMilliAmps,
            baseCurrentAverageMilliAmps = baseAverageMilliAmps,
            collectorCurrentPeakMilliAmps = collectorCurrentAmps * 1_000.0,
            collectorCurrentAverageMilliAmps = collectorCurrentAmps * dutyFraction * 1_000.0,
            collectorEmitterVoltageVolts = collectorEmitterVolts,
            baseResistorPowerMilliwatts = baseResistorPowerMilliwatts,
            led = led
        )
    }

    private fun ledPoint(
        peakCurrentAmps: Double,
        dutyFraction: Double,
        seriesResistanceOhms: Double,
        ledDynamicResistanceOhms: Double,
        ledForwardVoltageVolts: Double,
        nominalCurrentMilliAmps: Double,
        maxContinuousCurrentMilliAmps: Double
    ): LedOperatingPoint {
        val peakCurrentMilliAmps = peakCurrentAmps * 1_000.0
        val averageCurrentMilliAmps = peakCurrentMilliAmps * dutyFraction
        val ledVoltage = if (peakCurrentAmps > 0.0) {
            ledForwardVoltageVolts + peakCurrentAmps * ledDynamicResistanceOhms
        } else 0.0
        val resistorVoltage = peakCurrentAmps * seriesResistanceOhms
        val ledPower = ledVoltage * averageCurrentMilliAmps
        val resistorPower = peakCurrentAmps * peakCurrentAmps *
            seriesResistanceOhms * dutyFraction * 1_000.0
        val overCurrent = peakCurrentMilliAmps > maxContinuousCurrentMilliAmps
        val brightness = (averageCurrentMilliAmps / nominalCurrentMilliAmps).coerceIn(0.0, 1.0)
        return LedOperatingPoint(
            status = when {
                peakCurrentAmps <= 0.0 -> "NO_DRIVE"
                overCurrent -> "OVERCURRENT"
                else -> "ON"
            },
            peakCurrentMilliAmps = peakCurrentMilliAmps,
            averageCurrentMilliAmps = averageCurrentMilliAmps,
            forwardVoltageVolts = ledVoltage,
            resistorVoltageVolts = resistorVoltage,
            ledPowerMilliwatts = ledPower,
            resistorPowerMilliwatts = resistorPower,
            brightnessFraction = brightness,
            overCurrent = overCurrent
        )
    }

    private fun validLedInputs(
        sourceVoltageVolts: Double,
        dutyFraction: Double,
        seriesResistanceOhms: Double,
        ledForwardVoltageVolts: Double,
        ledDynamicResistanceOhms: Double,
        nominalCurrentMilliAmps: Double,
        maxContinuousCurrentMilliAmps: Double
    ): Boolean =
        sourceVoltageVolts.isFinite() && sourceVoltageVolts in 0.0..MAX_MODEL_VOLTAGE_VOLTS &&
            dutyFraction.isFinite() && dutyFraction in 0.0..1.0 &&
            seriesResistanceOhms.isFinite() &&
                seriesResistanceOhms in MIN_MODEL_RESISTANCE_OHMS..MAX_MODEL_RESISTANCE_OHMS &&
            ledForwardVoltageVolts.isFinite() && ledForwardVoltageVolts in 0.0..MAX_MODEL_VOLTAGE_VOLTS &&
            ledDynamicResistanceOhms.isFinite() &&
                ledDynamicResistanceOhms in 0.0..MAX_MODEL_RESISTANCE_OHMS &&
            nominalCurrentMilliAmps.isFinite() &&
                nominalCurrentMilliAmps in 0.0..MAX_MODEL_CURRENT_MILLIAMPS && nominalCurrentMilliAmps > 0.0 &&
            maxContinuousCurrentMilliAmps.isFinite() &&
                maxContinuousCurrentMilliAmps in 0.0..MAX_MODEL_CURRENT_MILLIAMPS && maxContinuousCurrentMilliAmps > 0.0
}
