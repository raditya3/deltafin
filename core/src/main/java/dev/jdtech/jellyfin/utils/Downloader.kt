package dev.jdtech.jellyfin.utils

import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.UiText
import kotlinx.coroutines.flow.Flow

interface Downloader {
    /**
     * Adds the item to the download queue, or retries its failed download.
     *
     * @return The reason why the item can't be downloaded, null when it is added
     */
    suspend fun downloadItem(item: FindroidItem, sourceId: String, storageIndex: Int = 0): UiText?

    /**
     * Adds all items to the download queue in this order, and starts it only once.
     *
     * @return The reason why an item can't be downloaded. The ones before it are added anyway.
     */
    suspend fun downloadItems(requests: List<DownloadRequest>, storageIndex: Int = 0): UiText?

    /** Stays paused until [resumeDownload] is called, also when the app is restarted. */
    suspend fun pauseDownload(sourceId: String)

    suspend fun resumeDownload(sourceId: String)

    /** Continues the downloads that are waiting for a charger, regardless of the battery level. */
    fun startNow()

    suspend fun cancelDownload(item: FindroidItem, sourceId: String)

    suspend fun deleteItem(item: FindroidItem, source: FindroidSource)

    fun observeDownload(sourceId: String): Flow<DownloadProgress>
}

data class DownloadRequest(val item: FindroidItem, val sourceId: String)

/**
 * @property status One of the statuses of [android.app.DownloadManager], 0 when there is no
 *   download
 * @property progress Between 0 and 1
 * @property waitText What the download is waiting for, null when it is running or paused by the
 *   user
 * @property canStartNow The battery is too low, see [Downloader.startNow]
 */
data class DownloadProgress(
    val status: Int = 0,
    val progress: Float = 0f,
    val errorText: UiText? = null,
    val waitText: UiText? = null,
    val canStartNow: Boolean = false,
    val canPause: Boolean = false,
    val canResume: Boolean = false,
)
