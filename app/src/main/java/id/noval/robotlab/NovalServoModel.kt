package id.noval.robotlab

import kotlin.math.abs
import kotlin.math.ceil

/**
 * Educational hobby-servo model used by the 3D workbench.
 *
 * A 500–2500 us pulse range and 50 Hz frame are convenient generic servo
 * assumptions, not a guaranteed SG90 calibration. Real end stops, deadband,
 * load, supply voltage, gear backlash and stall torque vary by specimen.
 */
internal object NovalServoModel {
    const val MIN_ANGLE_DEGREES = 0
    const val MAX_ANGLE_DEGREES = 180
    const val FRAME_PERIOD_MICROS = 20_000L
    const val MIN_PULSE_MICROS = 500
    const val MAX_PULSE_MICROS = 2_500
    const val NOMINAL_SPEED_DEGREES_PER_SECOND = 500.0 // 60° in about 120 ms

    data class MotionEstimate(
        val currentAngleDegrees: Double,
        val targetAngleDegrees: Double,
        val remainingAngleDegrees: Double,
        val estimatedRemainingMillis: Long,
        val moving: Boolean
    )

    /** Convert an angle command to a rounded generic hobby-servo pulse width. */
    fun pulseWidthMicros(angleDegrees: Int): Int {
        val angle = angleDegrees.coerceIn(MIN_ANGLE_DEGREES, MAX_ANGLE_DEGREES)
        val pulseSpan = MAX_PULSE_MICROS - MIN_PULSE_MICROS
        return MIN_PULSE_MICROS + (angle * pulseSpan + 90) / 180
    }

    /** Whether the ideal 50 Hz control pulse is HIGH at a given frame phase. */
    fun signalHighAt(angleDegrees: Int, phaseMicros: Long): Boolean {
        val framePhase = ((phaseMicros % FRAME_PERIOD_MICROS) + FRAME_PERIOD_MICROS) %
            FRAME_PERIOD_MICROS
        return framePhase < pulseWidthMicros(angleDegrees).toLong()
    }

    /** Convert an incoming pulse width back to the equivalent clamped shaft angle. */
    fun angleFromPulseWidthMicros(pulseWidthMicros: Int): Double {
        val pulse = pulseWidthMicros.coerceIn(MIN_PULSE_MICROS, MAX_PULSE_MICROS)
        return (pulse - MIN_PULSE_MICROS).toDouble() * 180.0 /
            (MAX_PULSE_MICROS - MIN_PULSE_MICROS).toDouble()
    }

    /**
     * Advance the shaft using elapsed monotonic time. The result never overshoots
     * the target; invalid values are sanitized before they can enter the renderer.
     */
    fun advancePosition(
        currentAngleDegrees: Double,
        targetAngleDegrees: Double,
        elapsedMicros: Long,
        speedDegreesPerSecond: Double = NOMINAL_SPEED_DEGREES_PER_SECOND
    ): Double {
        // A corrupted current-position value must not be interpreted as a fresh
        // movement command. Sanitize it to a known safe position and hold there.
        if (!currentAngleDegrees.isFinite()) return 0.0
        val current = currentAngleDegrees.coerceIn(0.0, 180.0)
        // An invalid target is ignored for this step; keep the last valid position.
        if (!targetAngleDegrees.isFinite()) return current
        val target = targetAngleDegrees.coerceIn(0.0, 180.0)
        if (elapsedMicros <= 0L || !speedDegreesPerSecond.isFinite() ||
            speedDegreesPerSecond <= 0.0
        ) return current

        val maximumStep = speedDegreesPerSecond * (elapsedMicros.toDouble() / 1_000_000.0)
        val delta = target - current
        if (abs(delta) <= maximumStep) return target
        return (current + if (delta > 0.0) maximumStep else -maximumStep)
            .coerceIn(0.0, 180.0)
    }

    fun estimate(
        currentAngleDegrees: Double,
        targetAngleDegrees: Double,
        speedDegreesPerSecond: Double = NOMINAL_SPEED_DEGREES_PER_SECOND
    ): MotionEstimate {
        val current = if (currentAngleDegrees.isFinite()) currentAngleDegrees.coerceIn(0.0, 180.0) else 0.0
        val target = if (targetAngleDegrees.isFinite()) targetAngleDegrees.coerceIn(0.0, 180.0) else current
        val remaining = abs(target - current)
        val validSpeed = speedDegreesPerSecond.isFinite() && speedDegreesPerSecond > 0.0
        val millis = if (remaining <= 0.01 || !validSpeed) 0L else
            ceil(remaining / speedDegreesPerSecond * 1_000.0)
                .coerceAtMost(Long.MAX_VALUE.toDouble()).toLong()
        return MotionEstimate(current, target, remaining, millis, remaining > 0.01)
    }
}
