package id.noval.robotlab

import kotlin.math.roundToLong

/**
 * Ideal HC-SR04 echo timing model.
 *
 * Uses the temperature-dependent speed of sound in dry air:
 * c ~= 331.3 + 0.606 * temperatureC (m/s).
 * The returned ECHO width is the round-trip acoustic travel time.
 */
internal object NovalHcSr04Model {
    const val MIN_DISTANCE_CM = 2
    const val MAX_DISTANCE_CM = 400
    const val MIN_AIR_TEMPERATURE_C = -10.0
    const val MAX_AIR_TEMPERATURE_C = 50.0
    const val DEFAULT_AIR_TEMPERATURE_C = 20.0

    fun speedOfSoundMetersPerSecond(temperatureC: Double): Double? {
        if (!temperatureC.isFinite() ||
            temperatureC !in MIN_AIR_TEMPERATURE_C..MAX_AIR_TEMPERATURE_C
        ) return null
        return 331.3 + 0.606 * temperatureC
    }

    /** Returns null when the target is outside the nominal sensor range. */
    fun echoPulseMicros(distanceCm: Int, temperatureC: Double = DEFAULT_AIR_TEMPERATURE_C): Long? {
        if (distanceCm !in MIN_DISTANCE_CM..MAX_DISTANCE_CM) return null
        val speed = speedOfSoundMetersPerSecond(temperatureC) ?: return null
        val distanceMeters = distanceCm / 100.0
        return (2.0 * distanceMeters / speed * 1_000_000.0).roundToLong()
    }

    /** Arduino pulseIn()-style result: zero means no valid echo before timeout. */
    fun measurePulseMicros(
        distanceCm: Int,
        temperatureC: Double = DEFAULT_AIR_TEMPERATURE_C,
        timeoutMicros: Long
    ): Long {
        if (timeoutMicros <= 0L) return 0L
        val pulse = echoPulseMicros(distanceCm, temperatureC) ?: return 0L
        return pulse.takeIf { it <= timeoutMicros } ?: 0L
    }
}
