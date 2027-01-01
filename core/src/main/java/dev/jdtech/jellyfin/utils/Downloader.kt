package dev.jdtech.jellyfin.utils

import dev.jdtech.jellyfin.download.DownloadPlan
import dev.jdtech.jellyfin.models.DownloadQuality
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

    /**
     * Starts over with another quality or version, on the same storage.
     *
     * @param sourceId of the current download, which is removed
     * @return The reason why that isn't possible
     */
    suspend fun replaceDownload(sourceId: String, request: DownloadRequest): UiText?

    /** Stays paused until [resumeDownload] is called, also when the app is restarted. */
    suspend fun pauseDownload(sourceId: String)

    suspend fun resumeDownload(sourceId: String)

    /** Continues the downloads that are waiting for a charger, regardless of the battery level. */
    fun startNow()

    suspend fun cancelDownload(item: FindroidItem, sourceId: String)

    suspend fun deleteItem(item: FindroidItem, source: FindroidSource)

    fun observeDownload(sourceId: String): Flow<DownloadProgress>
}

/** @property bytes How much storage is needed, 0 when unknown. */
data class DownloadRequest(
    val item: FindroidItem,
    val sourceId: String,
    val quality: DownloadQuality = DownloadQuality.ORIGINAL,
    val bytes: Long = item.sources.find { it.id == sourceId }?.size ?: 0,
) {
    constructor(
        item: FindroidItem,
        plan: DownloadPlan,
    ) : this(item, plan.sourceId, plan.quality, plan.bytes)
}

/**
 * @property status One of the statuses of [android.app.DownloadManager], 0 when there is no
 *   download
 * @property progress Between 0 and 1
 * @property waitText What the download is waiting for, null when it is running or paused by the
 *   user
 * @property quality Of the download, null when there is none
 * @property downloadedBytes On this device
 * @property totalBytes 0 when unknown, and an estimate if [quality] isn't the original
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
    val quality: DownloadQuality? = null,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
)
