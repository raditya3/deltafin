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
    val isSmaller: Boolean = false,
    val volumes: List<DownloadVolume> = emptyList(),
    val storageIndex: Int = 0,
    val isWaitingForWifi: Boolean = false,
    val isAdding: Boolean = false,
) {
    val isLoading: Boolean
        get() = choices == null && errorText == null

    /** The next episodes in the chosen quality. */
    val next: List<EpisodeDownload>
        get() = choices?.next.orEmpty().inChosenQuality()

    val season: List<EpisodeDownload>
        get() = choices?.season.orEmpty().inChosenQuality()

    val canBeSmaller: Boolean
        get() = choices?.let { it.next + it.season }.orEmpty().any { it.smaller != null }

    private fun List<EpisodeDownload>.inChosenQuality() =
        if (isSmaller) map { it.asSmaller() } else this

    val selected: List<EpisodeDownload>
        get() = if (isWholeSeason) season else next

    private val freeBytes: Long
        get() = volumes.find { it.index == storageIndex }?.freeBytes ?: 0

    /** What is downloaded, which are fewer than [selected] when there isn't enough storage. */
    val fitting: List<EpisodeDownload>
        get() = selected.takeFitting(freeBytes)

    /** What has to be freed for the first episode, 0 when it fits. */
    val missingBytes: Long
        get() = selected.firstOrNull()?.let { (it.bytes - freeBytes).coerceAtLeast(0) } ?: 0
}
