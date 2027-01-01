package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidEpisode

/** How many episodes are suggested, enough for a few evenings without a connection. */
const val NEXT_EPISODES = 5

/**
 * An episode that is neither on the device nor in the queue.
 *
 * @property bytes What still has to be downloaded, 0 when unknown.
 * @property quality Of a download that is continued, otherwise the original.
 * @property smaller What can be downloaded instead. Null if there is nothing smaller.
 */
data class EpisodeDownload(
    val episode: FindroidEpisode,
    val sourceId: String,
    val bytes: Long,
    val quality: DownloadQuality = DownloadQuality.ORIGINAL,
    val smaller: DownloadPlan? = null,
) {
    fun asSmaller(): EpisodeDownload =
        if (smaller == null) this else EpisodeDownload(episode, smaller)

    constructor(
        episode: FindroidEpisode,
        plan: DownloadPlan,
    ) : this(episode, plan.sourceId, plan.bytes, plan.quality)
}

/**
 * What can be downloaded of a show or season, each in the order in which it is watched.
 *
 * @property next The next unwatched episodes, at most [NEXT_EPISODES].
 * @property season Everything of one season, including watched episodes.
 * @property isEverythingWatched Why [next] is empty, otherwise its episodes are on the device.
 * @property isAllowed False when the server doesn't let this account download.
 */
data class EpisodeChoices(
    val next: List<EpisodeDownload>,
    val season: List<EpisodeDownload>,
    val seasonName: String?,
    val isEverythingWatched: Boolean,
    val isAllowed: Boolean,
)

/**
 * The episodes after the last watched one, otherwise the ones that were left out. Empty when
 * everything is watched.
 */
fun List<FindroidEpisode>.nextToWatch(): List<FindroidEpisode> =
    drop(indexOfLast { it.played } + 1).ifEmpty { filter { !it.played } }

/** The storage and data that they need together, 0 when unknown. */
val List<EpisodeDownload>.totalBytes: Long
    get() = sumOf { it.bytes }

/** The first episodes that fit into [freeBytes] together, so that none in between is missing. */
fun List<EpisodeDownload>.takeFitting(freeBytes: Long): List<EpisodeDownload> {
    var neededBytes = 0L
    return takeWhile {
        neededBytes += it.bytes
        neededBytes <= freeBytes
    }
}
