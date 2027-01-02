package dev.jdtech.jellyfin.core.presentation.downloader

import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** An estimate isn't exact, so it shouldn't look like it. Never less than a minute. */
fun roundToMinutes(millis: Long): Int {
    val minutes = millis / 60_000.0
    val step =
        when {
            minutes < 10 -> 1
            minutes < 90 -> 5
            minutes < 600 -> 15
            else -> 60
        }
    return ((minutes / step).roundToInt() * step).coerceAtLeast(1)
}

/** Estimates how long a download still takes, from its speed during the last minute. */
internal class RemainingTime(private val getMillis: () -> Long) {
    private val samples = ArrayDeque<Pair<Long, Double>>()

    /**
     * @param progress Between 0 and 1, null if it can't be trusted or nothing is downloaded.
     * @return Null as long as the speed isn't known.
     */
    fun update(progress: Double?): Long? {
        val now = getMillis()
        // Waiting doesn't say anything about the speed, and neither does starting over
        // The progress of a smaller video is estimated, so it can also fall a bit
        if (progress == null || (samples.lastOrNull()?.second ?: 0.0) / 2 > progress) {
            samples.clear()
        }
        if (progress == null) return null
        samples.addLast(now to progress)
        while (samples.first().first < now - WINDOW_MILLIS) samples.removeFirst()
        // The server can need minutes before it sends anything, that isn't the speed
        if (samples.first().second == progress) {
            samples.clear()
            samples.addLast(now to progress)
        }

        val millis = now - samples.first().first
        val change = progress - samples.first().second
        if (millis < MIN_MILLIS || change <= 0) return null
        return ((1 - progress) * millis / change).roundToLong()
    }

    private companion object {
        const val WINDOW_MILLIS = 60_000L
        const val MIN_MILLIS = 10_000L
    }
}
