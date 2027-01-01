package dev.jdtech.jellyfin.core.presentation.downloader

import dev.jdtech.jellyfin.download.DownloadVolume
import dev.jdtech.jellyfin.download.EpisodeChoices
import dev.jdtech.jellyfin.download.EpisodeDownload
import dev.jdtech.jellyfin.download.EpisodeDownloadProgress
import dev.jdtech.jellyfin.download.takeFitting
import dev.jdtech.jellyfin.models.UiText

/** @property sheet Null when it is closed. */
data class EpisodeDownloadState(
    val progress: EpisodeDownloadProgress = EpisodeDownloadProgress(),
    val sheet: EpisodeDownloadSheetState? = null,
)

/** @property choices Null as long as they are loading, or when that has failed. */
data class EpisodeDownloadSheetState(
    val choices: EpisodeChoices? = null,
    val errorText: UiText? = null,
    val isWholeSeason: Boolean = false,
    val volumes: List<DownloadVolume> = emptyList(),
    val storageIndex: Int = 0,
    val isWaitingForWifi: Boolean = false,
    val isAdding: Boolean = false,
) {
    val isLoading: Boolean
        get() = choices == null && errorText == null

    val selected: List<EpisodeDownload>
        get() = choices?.let { if (isWholeSeason) it.season else it.next }.orEmpty()

    private val freeBytes: Long
        get() = volumes.find { it.index == storageIndex }?.freeBytes ?: 0

    /** What is downloaded, which are fewer than [selected] when there isn't enough storage. */
    val fitting: List<EpisodeDownload>
        get() = selected.takeFitting(freeBytes)

    /** What has to be freed for the first episode, 0 when it fits. */
    val missingBytes: Long
        get() = selected.firstOrNull()?.let { (it.bytes - freeBytes).coerceAtLeast(0) } ?: 0
}
