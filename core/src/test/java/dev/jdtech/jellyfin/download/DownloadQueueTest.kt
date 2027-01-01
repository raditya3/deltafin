package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadError
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.testing.TestEnvironment
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The order of the queue, and what happens after every possible result. */
@RunWith(RobolectricTestRunner::class)
class DownloadQueueTest {
    @get:Rule val environment = TestEnvironment()

    private val database
        get() = environment.database

    private lateinit var queue: DownloadQueue
    private val processed = mutableListOf<Pair<String, DownloadType>>()
    private var result: suspend (DownloadDto) -> DownloadStep = { DownloadStep.Done }

    private val processor =
        object : DownloadPartProcessor {
            override fun reset() = Unit

            override suspend fun process(
                download: DownloadDto,
                onProgress: () -> Unit,
            ): DownloadStep {
                processed += download.sourceId to download.type
                return result(download).also {
                    if (it == DownloadStep.Done) database.deleteDownload(download.id)
                }
            }
        }

    @Before
    fun setUp() {
        queue = DownloadTestStack(environment, processor).queue
    }

    private suspend fun add(
        sourceId: String,
        type: DownloadType,
        queuedAt: Long = 1,
        serverId: String = "server",
        attempts: Int = 0,
        state: DownloadState = DownloadState.QUEUED,
    ) =
        database.insertDownload(
            DownloadDto(
                sourceId = sourceId,
                itemId = UUID(0, 5),
                serverId = serverId,
                userId = UUID(0, 6),
                type = type,
                queuedAt = queuedAt,
                attempts = attempts,
                state = state,
            ),
        )

    @Test
    fun `processes items in the order in which they were added`() = runBlocking {
        add("second", DownloadType.METADATA, queuedAt = 2)
        add("first", DownloadType.VIDEO)
        add("first", DownloadType.METADATA)

        assertEquals(DownloadQueue.Outcome.FINISHED, queue.process())

        assertEquals(
            listOf(
                "first" to DownloadType.METADATA,
                "first" to DownloadType.VIDEO,
                "second" to DownloadType.METADATA,
            ),
            processed,
        )
    }

    @Test
    fun `skips paused and failed downloads`() = runBlocking {
        add("paused", DownloadType.VIDEO, state = DownloadState.PAUSED)
        add("failed", DownloadType.VIDEO, state = DownloadState.FAILED)

        assertEquals(DownloadQueue.Outcome.FINISHED, queue.process())
        assertEquals(emptyList<Any>(), processed)
    }

    @Test
    fun `continues with other servers when one can't be reached`() = runBlocking {
        add("a", DownloadType.VIDEO, serverId = "offline")
        add("b", DownloadType.VIDEO, serverId = "offline")
        add("c", DownloadType.VIDEO, serverId = "online")
        result = {
            if (it.serverId == "offline") DownloadStep.ConnectionLost else DownloadStep.Done
        }

        assertEquals(DownloadQueue.Outcome.INTERRUPTED_WITH_PROGRESS, queue.process())
        assertEquals(listOf("a", "c"), processed.map { it.first })
    }

    @Test
    fun `reports that there was no progress`() = runBlocking {
        add("a", DownloadType.VIDEO)
        result = { DownloadStep.ConnectionLost }

        assertEquals(DownloadQueue.Outcome.INTERRUPTED, queue.process())
        assertEquals(DownloadState.WAITING, database.getUnfinishedDownloads().single().state)
    }

    @Test
    fun `does nothing else for an item without its metadata`() = runBlocking {
        add("a", DownloadType.METADATA)
        add("a", DownloadType.VIDEO)
        result = { DownloadStep.TryLater }

        assertEquals(DownloadQueue.Outcome.INTERRUPTED, queue.process())
        assertEquals(listOf("a" to DownloadType.METADATA), processed)
        assertEquals(1, database.getUnfinishedDownloads().maxOf { it.attempts })
    }

    @Test
    fun `gives up on optional parts, but not on the video`() = runBlocking {
        val images = add("a", DownloadType.IMAGES, attempts = 4)
        val video = add("a", DownloadType.VIDEO, attempts = 4)
        result = { DownloadStep.TryLater }

        assertEquals(DownloadQueue.Outcome.INTERRUPTED, queue.process())
        assertNull(database.getDownload(images))
        assertEquals(5, database.getDownload(video)!!.attempts)
    }

    @Test
    fun `doesn't wait for subtitles that the server is still preparing`() = runBlocking {
        val first = add("a", DownloadType.SUBTITLE)
        add("a", DownloadType.SUBTITLE)
        add("a", DownloadType.VIDEO)
        var isVideoFinished = false
        result = {
            when {
                it.type == DownloadType.VIDEO -> {
                    isVideoFinished = true
                    DownloadStep.Done
                }
                isVideoFinished -> DownloadStep.Done
                else -> DownloadStep.NotReady
            }
        }

        assertEquals(DownloadQueue.Outcome.FINISHED, queue.process())

        val types = processed.map { it.second }
        val subtitle = DownloadType.SUBTITLE
        assertEquals(listOf(subtitle, DownloadType.VIDEO, subtitle, subtitle), types)
        assertNull(database.getDownload(first))
    }

    @Test
    fun `fails the item when the video fails`() = runBlocking {
        val video = add("a", DownloadType.VIDEO)
        val trickplay = add("a", DownloadType.TRICKPLAY)
        result = { DownloadStep.Failed(DownloadError.STORAGE_FULL) }

        assertEquals(DownloadQueue.Outcome.FINISHED, queue.process())
        for (id in listOf(video, trickplay)) {
            assertEquals(DownloadState.FAILED, database.getDownload(id)!!.state)
            assertEquals(DownloadError.STORAGE_FULL, database.getDownload(id)!!.error)
        }
    }

    @Test
    fun `turns problems with a file into an error for the user`() = runBlocking {
        val video = add("a", DownloadType.VIDEO)
        result = { throw IOException("read-only") }

        queue.process()

        assertEquals(DownloadError.STORAGE_UNAVAILABLE, database.getDownload(video)!!.error)
    }

    @Test
    fun `survives unexpected exceptions`() = runBlocking {
        val video = add("a", DownloadType.VIDEO)
        add("b", DownloadType.VIDEO)
        result = { if (it.sourceId == "a") error("unexpected") else DownloadStep.Done }

        assertEquals(DownloadQueue.Outcome.FINISHED, queue.process())
        assertEquals(DownloadError.UNKNOWN, database.getDownload(video)!!.error)
        assertEquals(2, processed.size)
    }
}
