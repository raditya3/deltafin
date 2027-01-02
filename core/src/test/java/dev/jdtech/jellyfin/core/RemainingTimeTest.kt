package dev.jdtech.jellyfin.core.presentation.downloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** How long a download still takes. */
class RemainingTimeTest {
    private var now = 0L
    private val remainingTime = RemainingTime { now }

    private fun update(seconds: Int, bytes: Long, isRunning: Boolean = true): Long? {
        now = seconds * 1000L
        return remainingTime.update((bytes / 1000.0).takeIf { isRunning })
    }

    @Test
    fun `follows from the speed of the last minute`() {
        assertNull(update(0, 0))
        assertNull("Too early", update(5, 50))
        assertEquals(90_000L, update(10, 100))

        // Much slower after that
        assertNull(update(100, 110))
        assertEquals(880_000L, update(110, 120))
    }

    @Test
    fun `doesn't count the time before the first bytes`() {
        for (seconds in 0..300) assertNull(update(seconds, 0))

        assertNull(update(301, 10))
        assertEquals(90_000L, update(310, 100))
    }

    @Test
    fun `doesn't mind an estimate that falls a bit`() {
        update(0, 100)
        update(5, 160)
        update(6, 150)

        assertEquals(80_000L, update(10, 200))
    }

    @Test
    fun `counts a short break`() {
        update(0, 0)
        update(5, 100)
        update(15, 100)

        assertEquals(80_000L, update(20, 200))
    }

    @Test
    fun `an estimate isn't more exact than it can be`() {
        val minutes =
            mapOf(0.1 to 1, 7.4 to 7, 23.0 to 25, 89.0 to 90, 130.0 to 135, 1000.0 to 1020)
        for ((exact, rounded) in minutes) {
            assertEquals(rounded, roundToMinutes((exact * 60_000).toLong()))
        }
    }

    @Test
    fun `is not known while nothing is downloaded`() {
        update(0, 0)
        update(10, 100)

        assertNull(update(20, 100, isRunning = false))
        assertNull("Starts to measure again", update(21, 110))
        assertNull("Started over", update(40, 0))
    }
}
