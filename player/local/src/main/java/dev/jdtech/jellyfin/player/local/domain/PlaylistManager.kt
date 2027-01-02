package dev.jdtech.jellyfin.player.local.domain

import androidx.core.net.toUri
import androidx.media3.common.MimeTypes
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidChapter
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.FindroidSources
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import dev.jdtech.jellyfin.models.PieceList
import dev.jdtech.jellyfin.models.piecesFileOf
import dev.jdtech.jellyfin.player.core.domain.models.ExternalSubtitle
import dev.jdtech.jellyfin.player.core.domain.models.PlayerChapter
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.TrickplayInfo
import dev.jdtech.jellyfin.player.local.data.PiecesDataSource
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.LocalFallback
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber

class PlaylistManager @Inject internal constructor(private val localFallback: LocalFallback) {
    private var startItem: FindroidItem? = null
    private var items: List<FindroidItem> = emptyList()
    /** Movies that are played one after another. Each is only loaded when it's nearly its turn. */
    private var movieIds: List<UUID> = emptyList()
    private val playerItems: MutableList<PlayerItem> = mutableListOf()
    var currentItemIndex: Int = 0

    suspend fun getInitialItem(
        itemId: UUID,
        itemKind: BaseItemKind,
        mediaSourceIndex: Int? = null,
        startFromBeginning: Boolean = false,
        movieIds: List<UUID> = emptyList(),
    ): PlayerItem? = localFallback.load { repository ->
        this.movieIds = movieIds.ifEmpty { listOf(itemId) }
        getInitialItem(repository, itemId, itemKind, mediaSourceIndex, startFromBeginning)
    }

    private suspend fun getInitialItem(
        repository: JellyfinRepository,
        itemId: UUID,
        itemKind: BaseItemKind,
        mediaSourceIndex: Int?,
        startFromBeginning: Boolean,
    ): PlayerItem? {
        Timber.d("Retrieving initial player item")

        val initialItem =
            when (itemKind) {
                BaseItemKind.MOVIE -> {
                    val movie = repository.getMovie(itemId)

                    items = listOf(movie)
                    movie
                }
                BaseItemKind.SERIES -> {
                    val nextUpEpisode = repository.getNextUp(itemId).firstOrNull()

                    val season =
                        if (nextUpEpisode != null) {
                            repository.getSeason(nextUpEpisode.seasonId)
                        } else {
                            val seasons = repository.getSeasons(itemId)
                            if (seasons.isEmpty()) {
                                return null
                            }
                            seasons.first()
                        }

                    val episodes =
                        repository
                            .getEpisodes(
                                seriesId = itemId,
                                seasonId = season.id,
                                fields = listOf(ItemFields.CHAPTERS, ItemFields.TRICKPLAY),
                            )
                            .filter { !it.missing }

                    if (episodes.isEmpty()) {
                        return null
                    }

                    val episode = nextUpEpisode ?: episodes.first()

                    items = episodes
                    episode
                }
                BaseItemKind.SEASON -> {
                    val season = repository.getSeason(itemId)
                    val episodes =
                        repository
                            .getEpisodes(
                                seriesId = season.seriesId,
                                seasonId = season.id,
                                fields = listOf(ItemFields.CHAPTERS, ItemFields.TRICKPLAY),
                            )
                            .filter { !it.missing }

                    if (episodes.isEmpty()) {
                        return null
                    }

                    val episode = episodes.first()

                    items = episodes
                    episode
                }
                BaseItemKind.EPISODE -> {
                    val episode = repository.getEpisode(itemId)

                    val episodes =
                        repository
                            .getEpisodes(
                                seriesId = episode.seriesId,
                                seasonId = episode.seasonId,
                                fields = listOf(ItemFields.CHAPTERS, ItemFields.TRICKPLAY),
                            )
                            .filter { !it.missing }

                    items = episodes
                    episode
                }
                else -> null
            }

        if (initialItem == null) {
            return null
        }

        startItem = initialItem

        setCurrentMediaItemIndex(initialItem.id)

        val playbackPosition =
            if (!startFromBeginning) initialItem.playbackPositionTicks.div(10000) else 0
        val playerItem = initialItem.toPlayerItem(repository, mediaSourceIndex, playbackPosition)
        playerItems.clear()
        playerItems.add(playerItem)

        return playerItem
    }

    suspend fun getPreviousPlayerItem(): PlayerItem? {
        Timber.d("Retrieving previous player item")

        val itemIndex = currentItemIndex - 1
        val playerItem =
            when (startItem) {
                is FindroidMovie -> getMovie(itemIndex)
                is FindroidEpisode -> {
                    if (currentItemIndex == 0) {
                        null
                    } else {
                        val item = items[itemIndex]
                        if (playerItems.firstOrNull { it.itemId == item.id } == null) {
                            try {
                                localFallback.load { item.toPlayerItem(it, null, 0L) }
                            } catch (e: Exception) {
                                Timber.e("Failed to retrieve previous player item: $e")
                                null
                            }
                        } else {
                            null
                        }
                    }
                }
                else -> null
            }

        if (playerItem != null) {
            playerItems.add(playerItem)
        }

        return playerItem
    }

    suspend fun getNextPlayerItem(): PlayerItem? {
        Timber.d("Retrieving next player item")

        val itemIndex = currentItemIndex + 1
        val playerItem =
            when (startItem) {
                is FindroidMovie -> getMovie(itemIndex)
                is FindroidEpisode -> {
                    if (currentItemIndex == items.lastIndex) {
                        null
                    } else {
                        val item = items[itemIndex]
                        if (playerItems.firstOrNull { it.itemId == item.id } == null) {
                            try {
                                localFallback.load { item.toPlayerItem(it, null, 0L) }
                            } catch (e: Exception) {
                                Timber.e("Failed to retrieve next player item: $e")
                                null
                            }
                        } else {
                            null
                        }
                    }
                }
                else -> null
            }

        if (playerItem != null) {
            playerItems.add(playerItem)
        }

        return playerItem
    }

    fun setCurrentMediaItemIndex(itemId: UUID) {
        currentItemIndex =
            if (startItem is FindroidMovie) movieIds.indexOf(itemId)
            else items.indexOfFirst { it.id == itemId }
    }

    /** Null if there is none, or if it was already returned. */
    private suspend fun getMovie(index: Int): PlayerItem? {
        val id = movieIds.getOrNull(index) ?: return null
        if (playerItems.any { it.itemId == id }) return null
        return try {
            localFallback.load { it.getMovie(id).toPlayerItem(it, null, 0L) }
        } catch (e: Exception) {
            Timber.e("Failed to retrieve movie: $e")
            null
        }
    }

    private suspend fun FindroidItem.toPlayerItem(
        repository: JellyfinRepository,
        mediaSourceIndex: Int?,
        playbackPosition: Long,
    ): PlayerItem {
        Timber.d("Converting FindroidItem ${this.id} to PlayerItem")

        val mediaSources = repository.getMediaSources(id, true)
        val mediaSource =
            if (mediaSourceIndex == null) {
                // A partial download must never be preferred over the remote source, unless it is a
                // smaller one that can't be combined with it
                val completeSources = mediaSources.filterNot { it.isPartialDownload }
                completeSources.firstOrNull { it.type == FindroidSourceType.LOCAL }
                    ?: mediaSources.firstOrNull { it.hasEnoughPieces(playbackPosition) }
                    ?: completeSources.firstOrNull()
                    ?: mediaSources.firstOrNull { it.canPlay }
                    ?: error("No playable source available for ${this.name}")
            } else {
                mediaSources[mediaSourceIndex]
            }
        val externalSubtitles =
            mediaSource.mediaStreams
                .filter { mediaStream ->
                    mediaStream.isExternal &&
                        mediaStream.type == MediaStreamType.SUBTITLE &&
                        !mediaStream.path.isNullOrBlank() &&
                        !mediaStream.path!!.endsWith(PARTIAL_DOWNLOAD_SUFFIX)
                }
                .map { mediaStream ->
                    ExternalSubtitle(
                        mediaStream.title,
                        mediaStream.language,
                        mediaStream.path!!.toUri(),
                        when (mediaStream.codec) {
                            "subrip" -> MimeTypes.APPLICATION_SUBRIP
                            "webvtt" -> MimeTypes.APPLICATION_SUBRIP
                            "ass" -> MimeTypes.TEXT_SSA
                            else -> MimeTypes.TEXT_UNKNOWN
                        },
                    )
                }
        val trickplayInfo =
            when (this) {
                is FindroidSources -> {
                    this.trickplayInfo?.get(mediaSource.id)?.let {
                        TrickplayInfo(
                            width = it.width,
                            height = it.height,
                            tileWidth = it.tileWidth,
                            tileHeight = it.tileHeight,
                            thumbnailCount = it.thumbnailCount,
                            interval = it.interval,
                            bandwidth = it.bandwidth,
                        )
                    }
                }
                else -> null
            }
        val pieces = mediaSource.readPieces()
        return PlayerItem(
            name = name,
            itemId = id,
            mediaSourceId = mediaSource.id,
            mediaSourceUri =
                if (pieces != null) PiecesDataSource.createUri(mediaSource.path).toString()
                else mediaSource.path,
            remoteSize =
                when {
                    pieces != null -> 0
                    mediaSource.type == FindroidSourceType.REMOTE -> mediaSource.size
                    else -> mediaSource.partialDownloadSize
                },
            isPartialDownload = mediaSource.isPartialDownload,
            playbackPosition = playbackPosition,
            parentIndexNumber = if (this is FindroidEpisode) parentIndexNumber else null,
            indexNumber = if (this is FindroidEpisode) indexNumber else null,
            indexNumberEnd = if (this is FindroidEpisode) indexNumberEnd else null,
            externalSubtitles = externalSubtitles,
            chapters = chapters.toPlayerChapters(),
            trickplayInfo = trickplayInfo,
        )
    }

    /** Null if it isn't a converted download. */
    private suspend fun FindroidSource.readPieces(): PieceList? =
        if (type != FindroidSourceType.LOCAL || quality == DownloadQuality.ORIGINAL) null
        else withContext(Dispatchers.IO) { PieceList.read(piecesFileOf(path)) }

    /** Saves mobile data, and is better than a server that is too slow for the original. */
    private suspend fun FindroidSource.hasEnoughPieces(positionMillis: Long): Boolean {
        if (!isPartialDownload) return false
        val pieces = readPieces() ?: return false
        return pieces.availableMicros / 1000 >= positionMillis + MIN_PIECES_AHEAD_MILLIS
    }

    /**
     * Looks for another way to play an item, when its partial download can't be continued.
     *
     * @return Null if there is none, for example without a connection.
     */
    suspend fun getAlternative(current: PlayerItem, positionMillis: Long): PlayerItem? {
        val item = items.find { it.id == current.itemId } ?: return null
        return try {
            localFallback
                .load { item.toPlayerItem(it, null, positionMillis) }
                .takeIf { it.mediaSourceUri != current.mediaSourceUri }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e)
            null
        }
    }

    private companion object {
        const val MIN_PIECES_AHEAD_MILLIS = 5 * 60 * 1000L
    }

    private fun List<FindroidChapter>.toPlayerChapters(): List<PlayerChapter> {
        return this.map { chapter ->
            PlayerChapter(startPosition = chapter.startPosition, name = chapter.name)
        }
    }
}
