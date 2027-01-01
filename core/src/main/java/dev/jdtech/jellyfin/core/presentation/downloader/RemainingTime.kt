package dev.jdtech.jellyfin.core.presentation.downloader

/** Estimates how long a download still takes, from its speed during the last minute. */
internal class RemainingTime(private val getMillis: () -> Long) {
    private val samples = ArrayDeque<Pair<Long, Long>>()

    /** @return Null as long as the speed isn't known. */
    fun update(downloadedBytes: Long, totalBytes: Long, isRunning: Boolean): Long? {
        val now = getMillis()
        // Waiting doesn't say anything about the speed, and neither does starting over
        if (!isRunning || (samples.lastOrNull()?.second ?: 0) > downloadedBytes) samples.clear()
        if (!isRunning) return null
        samples.addLast(now to downloadedBytes)
        while (samples.first().first < now - WINDOW_MILLIS) samples.removeFirst()

        val millis = now - samples.first().first
        val bytes = downloadedBytes - samples.first().second
        if (millis < MIN_MILLIS || bytes <= 0 || totalBytes <= 0) return null
        return ((totalBytes - downloadedBytes).toDouble() * millis / bytes).toLong()
    }

    private companion object {
        const val WINDOW_MILLIS = 60_000L
        const val MIN_MILLIS = 10_000L
    }
}
