package dev.jdtech.jellyfin.player.local.data

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidSourceDto
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.indexFileOf
import dev.jdtech.jellyfin.testing.TestEnvironment
import dev.jdtech.jellyfin.testing.TestItems
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Playing a video that is partly on the device and partly on the server. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class LocalFirstDataSourceTest {
    @get:Rule val environment = TestEnvironment()
    @get:Rule val folder = TemporaryFolder()

    private val server
        get() = environment.server

    private val video = Random(1).nextBytes(300_000)
    private val origins = mutableListOf<Boolean>()

    @Before
    fun setUp() {
        server.video = video
    }

    /** @param validBytes can be less than what is in the file, after the app was killed */
    private fun store(bytes: Int, validBytes: Int = bytes, size: Int = video.size) = runBlocking {
        val file = File(folder.root, "video.download")
        file.writeBytes(video.copyOf(bytes))
        environment.database.insertSource(
            FindroidSourceDto(
                TestItems.SOURCE_ID,
                TestItems.MOVIE_ID,
                "",
                FindroidSourceType.LOCAL,
                file.path,
            ),
        )
        environment.database.insertDownload(
            DownloadDto(
                sourceId = TestItems.SOURCE_ID,
                itemId = TestItems.MOVIE_ID,
                serverId = "",
                userId = UUID(0, 1),
                type = DownloadType.VIDEO,
                state = DownloadState.PAUSED,
                path = file.path,
                totalBytes = size.toLong(),
                downloadedBytes = validBytes.toLong(),
                queuedAt = 1,
            ),
        )
        file
    }

    private fun read(
        position: Int = 0,
        uri: Uri = Uri.parse("${server.address}/Videos/1/stream"),
    ): ByteArray {
        val source =
            LocalFirstDataSource.Factory(
                    DefaultHttpDataSource.Factory(),
                    environment.database,
                ) { _, isLocal ->
                    origins += isLocal
                }
                .createDataSource()
        val key = LocalFirstDataSource.createKey(TestItems.SOURCE_ID, video.size.toLong())
        val output = ByteArrayOutputStream()
        try {
            source.open(
                DataSpec.Builder().setUri(uri).setKey(key).setPosition(position.toLong()).build(),
            )
            val buffer = ByteArray(8192)
            while (true) {
                val count = source.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) break
                output.write(buffer, 0, count)
            }
        } finally {
            source.close()
        }
        return output.toByteArray()
    }

    @Test
    fun `reads everything from the server without a download`() {
        assertArrayEquals(video, read())
        assertEquals(listOf(false), origins.distinct())
    }

    @Test
    fun `reads everything from the device after the download`() {
        store(video.size)

        assertArrayEquals(video, read())
        assertEquals(listOf(true), origins.distinct())
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `gets only the missing part from the server`() {
        store(100_000)

        assertArrayEquals(video, read())

        assertEquals(listOf(true, false), origins.distinct())
        assertEquals("bytes=100000-299999", server.requests.single().headers["Range"])
    }

    @Test
    fun `does not use bytes that may not have been written completely`() {
        val file = store(100_000, validBytes = 60_000)
        file.writeBytes(video.copyOf(60_000) + ByteArray(40_000))

        assertArrayEquals(video, read())
    }

    @Test
    fun `does not mix two versions of a video`() {
        store(100_000, size = video.size + 1)

        assertArrayEquals(video, read())
        assertEquals(listOf(false), origins.distinct())
    }

    @Test
    fun `finds the index at the end of the video`() {
        val file = store(100_000)
        indexFileOf(file.path).writeBytes(video.copyOfRange(250_000, video.size))

        val end = read(position = 260_000)

        assertArrayEquals(video.copyOfRange(260_000, video.size), end)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `reports what is missing without a connection`() {
        val file = store(100_000)
        // In offline mode the file is used as the address
        val uri = Uri.parse(file.path)

        assertThrows(NotDownloadedException::class.java) { read(uri = uri) }
        server.close()
        val error = assertThrows(NotDownloadedException::class.java) { read(position = 150_000) }
        assertTrue(error.cause is HttpDataSource.HttpDataSourceException)
    }
}
