package id.noval.robotlab

/**
 * Monotonic simulation clock shared by delay(), millis(), micros(), and
 * pulseIn() in the NOVAL virtual board runtime.
 *
 * Explicit simulated waits advance the virtual timeline immediately; real
 * execution time is also observed so compute-heavy loops do not freeze time.
 */
internal class NovalSimulationClock(
    private val nanoTime: () -> Long = System::nanoTime
) {
    private var originNanos = 0L
    private var explicitMicros = 0L

    fun reset() {
        originNanos = nanoTime()
        explicitMicros = 0L
    }

    fun advanceMicros(delta: Long) {
        val safeDelta = delta.coerceAtLeast(0L)
        val current = micros()
        explicitMicros = if (Long.MAX_VALUE - current < safeDelta) {
            Long.MAX_VALUE
        } else {
            current + safeDelta
        }
    }

    fun micros(): Long {
        val elapsedNanos = (nanoTime() - originNanos).coerceAtLeast(0L)
        val wallMicros = elapsedNanos / 1_000L
        return maxOf(wallMicros, explicitMicros)
    }

    fun millis(): Long = micros() / 1_000L
}
