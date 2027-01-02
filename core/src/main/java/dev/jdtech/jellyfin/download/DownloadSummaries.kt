package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import dev.jdtech.jellyfin.models.StoredVideo
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transform

/**
 * What is on the device of a movie or show.
 *
 * @property state Of what is not finished, null when everything is.
 * @property percent Of a movie that is not finished.
 * @property bytes On this device.
 */
data class DownloadSummary(
    val isShow: Boolean,
    val finished: Int,
    val total: Int,
    val state: DownloadState?,
    val percent: Int,
    val bytes: Long,
)

/** Tells for the list of downloads what can be watched already. Needs no connection. */
class DownloadSummaries @Inject constructor(private val database: ServerDatabaseDao) {
    /** By the id of the movie or show. */
    fun observe(): Flow<Map<UUID, DownloadSummary>> {
        // The size of a finished file doesn't change, and there can be hundreds of them
        val sizes = mutableMapOf<String, Long>()
        return database
            .observeStoredVideos()
            .conflate()
            .map { videos ->
                videos
                    .groupBy { it.showId ?: it.itemId }
                    .mapValues { (_, videos) -> summarize(videos, sizes) }
            }
            .distinctUntilChanged()
            .transform {
                emit(it)
                // The progress of a download is stored much more often
                delay(PAUSE)
            }
            .flowOn(Dispatchers.IO)
    }

    private fun summarize(
        videos: List<StoredVideo>,
        sizes: MutableMap<String, Long>,
    ): DownloadSummary {
        val unfinished = videos.filter { it.path.endsWith(PARTIAL_DOWNLOAD_SUFFIX) }
        // Without a row it was stopped by an error
        val states = unfinished.map { it.state ?: DownloadState.FAILED }
        val downloadedBytes = unfinished.sumOf { it.downloadedBytes ?: 0 }
        val totalBytes = unfinished.sumOf { it.totalBytes ?: 0 }
        return DownloadSummary(
            isShow = videos.first().showId != null,
            finished = videos.size - unfinished.size,
            total = videos.size,
            state = STATES.firstOrNull { it in states },
            // Only a finished one is at 100%
            percent =
                if (totalBytes > 0) (downloadedBytes * 100 / totalBytes).toInt().coerceIn(0, 99)
                else 0,
            bytes =
                downloadedBytes +
                    (videos - unfinished.toSet()).sumOf { video ->
                        sizes.getOrPut(video.path) { File(video.path).length() }
                    },
        )
    }

    private companion object {
        /** The most important one of a show comes first. */
        val STATES =
            listOf(
                DownloadState.FAILED,
                DownloadState.RUNNING,
                DownloadState.WAITING,
                DownloadState.QUEUED,
                DownloadState.PAUSED,
            )

        val PAUSE = 1.seconds
    }
}
