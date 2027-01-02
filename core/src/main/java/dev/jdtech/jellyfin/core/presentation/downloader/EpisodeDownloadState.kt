package dev.jdtech.jellyfin.core.presentation.downloader

import dev.jdtech.jellyfin.download.DownloadEstimates
import dev.jdtech.jellyfin.download.DownloadPlan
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
    val estimates: DownloadEstimates = DownloadEstimates(),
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

    /** How long the [fitting] episodes take as originals, null when unknown. */
    val originalMillis: Long?
        get() = fittingOriginals.estimateMillis()

    /** How long the same episodes take when they are smaller. */
    val smallerMillis: Long?
        get() = fittingOriginals.map { it.asSmaller() }.estimateMillis()

    private val fittingOriginals: List<EpisodeDownload>
        get() =
            choices?.let { if (isWholeSeason) it.season else it.next }.orEmpty().take(fitting.size)

    private fun List<EpisodeDownload>.estimateMillis(): Long? {
        if (isEmpty()) return null
        return sumOf {
            estimates.millis(it.episode, DownloadPlan(it.sourceId, it.quality, it.bytes))
                ?: return null
        }
    }

    /** What has to be freed for the first episode, 0 when it fits. */
    val missingBytes: Long
        get() = selected.firstOrNull()?.let { (it.bytes - freeBytes).coerceAtLeast(0) } ?: 0
}
