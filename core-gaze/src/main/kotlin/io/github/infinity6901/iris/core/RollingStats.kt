package io.github.infinity6901.iris.core

/** Rate and latency over the most recent results. */
class RollingStats(private val capacity: Int = 100) {
    private val times = ArrayDeque<Long>()
    private val latencies = ArrayDeque<Long>()

    fun add(timeMs: Long, latencyMs: Long) {
        times.addLast(timeMs)
        latencies.addLast(latencyMs)
        if (times.size > capacity) {
            times.removeFirst()
            latencies.removeFirst()
        }
    }

    val perSecond: Float
        get() {
            val span = if (times.size < 2) 0L else times.last() - times.first()
            return if (span <= 0) 0f else (times.size - 1) * 1000f / span
        }

    /** Nearest-rank percentile, for [percent] from 1 to 100. */
    fun latency(percent: Int): Long {
        if (latencies.isEmpty()) return 0
        val sorted = latencies.sorted()
        return sorted[((percent * sorted.size + 99) / 100 - 1).coerceIn(0, sorted.lastIndex)]
    }
}
