package dev.jdtech.jellyfin.download

import androidx.work.NetworkType
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.isDownloaded
import dev.jdtech.jellyfin.models.toFindroidEpisode
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.utils.DownloadRequest
import dev.jdtech.jellyfin.utils.Downloader
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.ItemFields

/** @property freeBytes What is left when everything in the queue is downloaded. */
data class DownloadVolume(val index: Int, val isRemovable: Boolean, val freeBytes: Long)

/**
 * The downloads of a show or season.
 *
 * @property remaining Not finished yet, including paused episodes.
 * @property waitText Why nothing is downloaded at the moment.
 * @property downloadedIds The episodes that can be watched without a connection.
 */
data class EpisodeDownloadProgress(
    val remaining: Int = 0,
    val failed: Int = 0,
    val waitText: UiText? = null,
    val downloadedIds: Set<UUID> = emptySet(),
)

/** Downloads several episodes at once. They are in the same queue as all other downloads. */
class EpisodeDownloads
@Inject
constructor(
    private val repository: JellyfinRepository,
    private val database: ServerDatabaseDao,
    private val downloader: Downloader,
    private val storage: DownloadStorage,
    private val conditions: DownloadConditions,
    private val networkMonitor: NetworkMonitor,
    private val planner: DownloadPlanner,
) {
    /** Needs a connection. [seasonId] is null for the whole show. */
    suspend fun loadChoices(showId: UUID, seasonId: UUID?): EpisodeChoices =
        withContext(Dispatchers.IO) {
            planner.loadPermission()
            if (seasonId != null) {
                val episodes = loadEpisodes(showId, seasonId)
                createChoices(
                    next = episodes.nextToWatch().toDownloads().take(NEXT_EPISODES),
                    season = episodes,
                    seasonName = null,
                    isEverythingWatched = episodes.all { it.played },
                )
            } else {
                loadChoicesOfShow(showId)
            }
        }

    private suspend fun loadChoicesOfShow(showId: UUID): EpisodeChoices = coroutineScope {
        val loadedSeasons = async { repository.getSeasons(showId) }
        val current = loadCurrentEpisode(showId)
        val seasons = loadedSeasons.await().withoutSpecials()
        val start =
            seasons.find { it.id == current?.seasonId }
                ?: seasons.find { !it.played }
                ?: seasons.firstOrNull()
                ?: return@coroutineScope createChoices(emptyList(), emptyList(), null, false)

        val episodes = loadEpisodes(showId, start.id)
        val next =
            episodes
                .dropWhile { it.id != current?.id }
                .filter { !it.played }
                .ifEmpty { episodes.nextToWatch() }
                .toDownloads()
                .toMutableList()
        // One season after the other, and only as long as more episodes are needed
        for (season in seasons.drop(seasons.indexOf(start) + 1)) {
            if (next.size >= NEXT_EPISODES) break
            if (season.played) continue
            next += loadEpisodes(showId, season.id).filter { !it.played }.toDownloads()
        }
        createChoices(
            next = next.take(NEXT_EPISODES),
            season = episodes,
            seasonName = start.name,
            isEverythingWatched = seasons.all { it.played },
        )
    }

    /** The server has no next episode while one is started, which then has to be looked up. */
    private suspend fun loadCurrentEpisode(showId: UUID): FindroidEpisode? =
        repository.getNextUp(showId).firstOrNull()
            ?: repository.getResumeItems().filterIsInstance<FindroidEpisode>().find {
                it.seriesId == showId
            }

    private fun List<FindroidSeason>.withoutSpecials(): List<FindroidSeason> = filter {
        it.indexNumber > 0
    }
        .ifEmpty { this }
        .sortedBy { it.indexNumber }

    private suspend fun loadEpisodes(showId: UUID, seasonId: UUID): List<FindroidEpisode> =
        repository
            .getEpisodes(
                seriesId = showId,
                seasonId = seasonId,
                // Everything that is stored with a download
                fields =
                    listOf(
                        ItemFields.CAN_DOWNLOAD,
                        ItemFields.CHAPTERS,
                        ItemFields.MEDIA_SOURCES,
                        ItemFields.OVERVIEW,
                        ItemFields.TRICKPLAY,
                    ),
            )
            .filter { !it.missing }

    private suspend fun createChoices(
        next: List<EpisodeDownload>,
        season: List<FindroidEpisode>,
        seasonName: String?,
        isEverythingWatched: Boolean,
    ) =
        EpisodeChoices(
            next = next,
            season = season.toDownloads(),
            seasonName = seasonName,
            isEverythingWatched = isEverythingWatched,
            isAllowed = season.isEmpty() || season.any { it.canDownload },
        )

    private suspend fun List<FindroidEpisode>.toDownloads() = mapNotNull { it.toDownload() }

    /** Null when the episode is on the device or in the queue. A failed one can be tried again. */
    private suspend fun FindroidEpisode.toDownload(): EpisodeDownload? {
        if (!canDownload || isDownloaded()) return null
        val partial = sources.find { it.isPartialDownload }
        val remote = sources.find {
            it.type == FindroidSourceType.REMOTE && (partial == null || it.id == partial.id)
        }
        if (remote == null) return null

        val downloads = database.getDownloadsBySourceId(remote.id)
        if (downloads.isNotEmpty() && downloads.none { it.state == DownloadState.FAILED }) {
            return null
        }
        if (partial != null) {
            val video = downloads.find { it.type == DownloadType.VIDEO }
            val totalBytes =
                when {
                    partial.quality == DownloadQuality.ORIGINAL -> remote.size
                    video != null && video.totalBytes > 0 -> video.totalBytes
                    else -> partial.quality.maxBytes(runtimeTicks)
                }
            val missingBytes = totalBytes - (video?.downloadedBytes ?: 0)
            // Continues in the quality in which it was started
            return EpisodeDownload(
                episode = this,
                sourceId = remote.id,
                bytes = missingBytes.coerceAtLeast(0),
                quality = partial.quality,
            )
        }
        val original = planner.plan(this, DownloadQuality.ORIGINAL) ?: return null
        return EpisodeDownload(this, original)
            .copy(smaller = planner.findAlternative(this, original))
    }

    suspend fun getVolumes(): List<DownloadVolume> =
        withContext(Dispatchers.IO) {
            val downloads = database.getDownloads().filter { it.state != DownloadState.FAILED }
            storage.getVolumes().map { (index, volume) ->
                DownloadVolume(
                    index = index,
                    isRemovable = storage.isRemovable(volume),
                    freeBytes =
                        storage.getAvailableBytes(volume) -
                            RESERVED_STORAGE_BYTES -
                            downloads.pendingBytes(volume),
                )
            }
        }

    private fun List<DownloadDto>.pendingBytes(volume: File): Long = filter { download ->
        download.path?.let { File(it).startsWith(volume) } == true
    }
        .groupBy { it.sourceId }
        .values
        .sumOf { parts ->
            val video = parts.find { it.type == DownloadType.VIDEO }
            val expected = parts.find { it.type == DownloadType.METADATA }
            when {
                video == null -> 0
                video.totalBytes > 0 -> video.totalBytes - video.downloadedBytes
                else -> expected?.totalBytes ?: 0
            }
        }

    /** With the current connection and settings. */
    suspend fun isWaitingForWifi(): Boolean =
        conditions.requiredNetworkType == NetworkType.UNMETERED &&
            networkMonitor.status.first().isMetered

    suspend fun download(episodes: List<EpisodeDownload>, storageIndex: Int): UiText? =
        downloader.downloadItems(
            episodes.map { DownloadRequest(it.episode, it.sourceId, it.quality, it.bytes) },
            storageIndex,
        )

    /** What the user has chosen last. */
    var isSmallerPreferred: Boolean
        get() = planner.preferredQuality != DownloadQuality.ORIGINAL
        set(value) {
            planner.preferredQuality =
                if (value) planner.smallerQuality else DownloadQuality.ORIGINAL
        }

    /** @param parentId of a show or season */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(parentId: UUID): Flow<EpisodeDownloadProgress> {
        val unfinished =
            database
                .observeEpisodeDownloads(parentId)
                .map { downloads ->
                    val (failed, remaining) =
                        downloads.partition { it.state == DownloadState.FAILED }
                    Unfinished(
                        remaining = remaining.size,
                        failed = failed.size,
                        currentSourceId =
                            remaining.find { it.state != DownloadState.PAUSED }?.sourceId,
                    )
                }
                // The same downloads are reported again for every bit of progress
                .distinctUntilChanged()
                .flatMapLatest { unfinished ->
                    observeWaitText(unfinished).map { unfinished to it }
                }
        return combine(unfinished, database.observeDownloadedEpisodes(parentId)) {
                (unfinished, waitText),
                downloadedIds ->
                EpisodeDownloadProgress(
                    remaining = unfinished.remaining,
                    failed = unfinished.failed,
                    waitText = waitText,
                    downloadedIds = downloadedIds.toSet(),
                )
            }
            .flowOn(Dispatchers.IO)
    }

    private data class Unfinished(
        val remaining: Int,
        val failed: Int,
        val currentSourceId: String?,
    )

    private fun observeWaitText(unfinished: Unfinished): Flow<UiText?> =
        when {
            unfinished.currentSourceId != null ->
                downloader.observeDownload(unfinished.currentSourceId).map { it.waitText }
            unfinished.remaining > 0 -> flowOf(UiText.StringResource(CoreR.string.download_paused))
            else -> flowOf(null)
        }

    /** Keeps the episodes that are finished. */
    suspend fun cancelAll(parentId: UUID) =
        withContext(NonCancellable + Dispatchers.IO) {
            // From the end, otherwise the next one would start every time
            for (download in database.observeEpisodeDownloads(parentId).first().asReversed()) {
                // Could have been finished in the meantime
                if (database.getDownload(download.id) == null) continue
                val episode = database.findEpisode(download.itemId) ?: continue
                downloader.cancelDownload(
                    item = episode.toFindroidEpisode(database, download.userId),
                    sourceId = download.sourceId,
                )
            }
        }
}
