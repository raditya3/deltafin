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
        return remainingTime.update(bytes, totalBytes = 1000, isRunning = isRunning)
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
    fun `is not known while nothing is downloaded`() {
        update(0, 0)
        update(10, 100)

        assertNull(update(20, 100, isRunning = false))
        assertNull("Starts to measure again", update(21, 110))
        assertNull("Started over", update(40, 0))
    }
}
