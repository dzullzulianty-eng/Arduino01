package id.noval.robotlab

import kotlin.math.roundToInt

/**
 * Logic-level square-wave model for tone() calls on the buzzer GPIO.
 *
 * The 3D component is an ACTIVE buzzer module. Its internal oscillator decides
 * the acoustic pitch; this model describes only the MCU's electrical drive
 * waveform and deliberately does not claim to synthesize measured sound.
 */
internal object NovalBuzzerModel {
    const val MIN_SIGNAL_FREQUENCY_HZ = 1
    const val MAX_SIGNAL_FREQUENCY_HZ = 20_000
    const val DEFAULT_DUTY_PERCENT = 50

    data class Waveform(
        val status: String,
        val frequencyHz: Int,
        val periodMicros: Int,
        val highMicros: Int,
        val lowMicros: Int,
        val dutyPercent: Int,
        val supported: Boolean
    )

    fun waveform(frequencyHz: Int): Waveform {
        if (frequencyHz <= 0) return Waveform("OFF", 0, 0, 0, 0, 0, true)
        if (frequencyHz !in MIN_SIGNAL_FREQUENCY_HZ..MAX_SIGNAL_FREQUENCY_HZ) {
            return Waveform("OUT_OF_RANGE", frequencyHz, 0, 0, 0, 0, false)
        }
        val period = (1_000_000.0 / frequencyHz.toDouble())
            .toInt().coerceAtLeast(1)
        val high = ((period + 1) / 2).coerceAtLeast(1)
        val low = (period - high).coerceAtLeast(0)
        val duty = (high * 100.0 / period).roundToInt().coerceIn(0, 100)
        return Waveform("TONE_SIGNAL", frequencyHz, period, high, low, duty, true)
    }

    /** Return the GPIO waveform level at a non-negative phase within time. */
    fun isHighAt(frequencyHz: Int, phaseMicros: Long): Boolean {
        val signal = waveform(frequencyHz)
        if (!signal.supported || signal.frequencyHz == 0 || signal.periodMicros <= 0) return false
        val phase = phaseMicros.coerceAtLeast(0L) % signal.periodMicros.toLong()
        return phase < signal.highMicros.toLong()
    }

    /** Active-buzzer input is asserted by a digital HIGH or a generated tone. */
    fun isInputActive(digitalHigh: Boolean, toneFrequencyHz: Int): Boolean =
        digitalHigh || toneFrequencyHz in MIN_SIGNAL_FREQUENCY_HZ..MAX_SIGNAL_FREQUENCY_HZ
}
