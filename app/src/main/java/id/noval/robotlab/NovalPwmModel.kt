package id.noval.robotlab

/**
 * Shared helpers for NOVAL's 8-bit Arduino-style PWM display model.
 *
 * The simulator represents average duty (not individual switching edges).
 * Hardware PWM frequency and electrical transients are not measured here.
 */
internal object NovalPwmModel {
    const val RESOLUTION_BITS = 8
    const val MAX_DUTY = 255

    /** Convert an 8-bit duty value to a normalized average output in [0, 1]. */
    fun dutyFraction(value: Int): Float =
        value.coerceIn(0, MAX_DUTY).toFloat() / MAX_DUTY.toFloat()

    /** Convert an 8-bit duty value to a rounded percentage in [0, 100]. */
    fun dutyPercent(value: Int): Int =
        (value.coerceIn(0, MAX_DUTY) * 100 + MAX_DUTY / 2) / MAX_DUTY

    /**
     * Blend two packed RGB/ARGB colors according to PWM duty.
     * The result is opaque ARGB and does not depend on Android graphics APIs,
     * so the same calculation can be regression-tested on the JVM.
     */
    fun mixRgb(offColor: Int, fullColor: Int, duty: Int): Int {
        val amount = dutyFraction(duty)
        fun channel(shift: Int): Int {
            val from = (offColor ushr shift) and 0xff
            val to = (fullColor ushr shift) and 0xff
            return (from + (to - from) * amount).toInt().coerceIn(0, 255)
        }
        return (0xff shl 24) or
            (channel(16) shl 16) or
            (channel(8) shl 8) or
            channel(0)
    }
}
