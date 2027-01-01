package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.testing.TestItems
import org.junit.Assert.assertEquals
import org.junit.Test

class EpisodeChoicesTest {
    private fun next(vararg watched: Int) =
        (1..4)
            .map { TestItems.episode(indexNumber = it).copy(played = it in watched) }
            .nextToWatch()
            .map { it.indexNumber }

    @Test
    fun `starts after the last watched episode`() {
        assertEquals(listOf(1, 2, 3, 4), next())
        assertEquals(listOf(3, 4), next(1, 2))
        assertEquals("Left out on purpose", listOf(4), next(1, 3))
    }

    @Test
    fun `offers what was left out when the last episode is watched`() {
        assertEquals(listOf(2, 3), next(1, 4))
    }

    @Test
    fun `never offers a watched episode as the next one`() {
        assertEquals(emptyList<Int>(), next(1, 2, 3, 4))
    }

    @Test
    fun `leaves out everything after the first episode that doesn't fit`() {
        val downloads =
            listOf(40L, 50L, 30L, 5L).map {
                EpisodeDownload(TestItems.episode(), TestItems.SOURCE_ID, it)
            }

        assertEquals(4, downloads.takeFitting(125).size)
        assertEquals(2, downloads.takeFitting(100).size)
        assertEquals(0, downloads.takeFitting(39).size)
        assertEquals(0, downloads.takeFitting(-1).size)
    }
}
