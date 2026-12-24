package dev.jdtech.jellyfin.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadUrlTest {
    @Test
    fun `follows the server to another address`() {
        val url = relativeUrl("http://192.168.1.2:8096/Videos/1/stream", "http://192.168.1.2:8096")

        assertEquals("/Videos/1/stream", url)
        assertEquals(
            "https://example.org/jellyfin/Videos/1/stream",
            absoluteUrl(url, "https://example.org/jellyfin"),
        )
    }

    @Test
    fun `does not change urls on other hosts`() {
        for (url in listOf("http://other/video.mkv", "http://host:8096/video.mkv")) {
            assertEquals(url, relativeUrl(url, "http://host:80"))
            assertEquals(url, absoluteUrl(url, "http://host:80"))
        }
    }
}
