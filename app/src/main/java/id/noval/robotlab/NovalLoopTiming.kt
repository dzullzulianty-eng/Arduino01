package id.noval.robotlab

/**
 * Accumulates blocking time inside one sketch setup()/loop() invocation.
 * Microseconds are added at full precision and rounded to milliseconds only
 * once when yielding back to Android's worker scheduler.
 */
internal class NovalLoopTiming(
    private val maximumWaitMillis: Long = 5_000L
) {
    private var blockedMicros = 0L

    fun reset() {
        blockedMicros = 0L
    }

    fun addMicros(durationMicros: Long) {
        val delta = durationMicros.coerceAtLeast(0L)
        blockedMicros = if (Long.MAX_VALUE - blockedMicros < delta) {
            Long.MAX_VALUE
        } else {
            blockedMicros + delta
        }
    }

    fun addMillis(durationMillis: Long) {
        val delta = durationMillis.coerceAtLeast(0L)
        val micros = if (delta > Long.MAX_VALUE / 1_000L) {
            Long.MAX_VALUE
        } else {
            delta * 1_000L
        }
        addMicros(micros)
    }

    fun waitMillis(): Long {
        val rounded = blockedMicros / 1_000L +
            if (blockedMicros % 1_000L == 0L) 0L else 1L
        return rounded.coerceIn(0L, maximumWaitMillis.coerceAtLeast(0L))
    }

    internal fun blockedMicrosForTest(): Long = blockedMicros
}
