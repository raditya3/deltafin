package dev.jdtech.jellyfin.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStorageTest {
    @Test
    fun `accepts the ids of a Jellyfin server`() {
        assertTrue(isSafeName("0123456789abcdef0123456789abcdef"))
        assertTrue(isSafeName("44845958-8326-4e83-beb4-c4f42e9eeb95"))
    }

    @Test
    fun `rejects everything that changes the directory or the extension`() {
        for (name in listOf("", ".", "..", "../a", "a/b", "a\\b", "a.b", "a\u0000", "ä")) {
            assertFalse(name, isSafeName(name))
        }
    }
}
