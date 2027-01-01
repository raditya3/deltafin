package dev.jdtech.jellyfin.testing

import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidImages
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSeason
import dev.jdtech.jellyfin.models.FindroidShow
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import java.util.UUID

/** Items as they are used by the app, with only the values that matter for a test. */
object TestItems {
    val MOVIE_ID: UUID = UUID(1, 1)
    val SHOW_ID: UUID = UUID(1, 2)
    val SEASON_ID: UUID = UUID(1, 3)
    val EPISODE_ID: UUID = UUID(1, 4)
    const val SOURCE_ID = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"

    fun source(
        id: String = SOURCE_ID,
        type: FindroidSourceType = FindroidSourceType.REMOTE,
        path: String = "",
        size: Long = 1000,
        partialDownloadSize: Long = 0,
        runtimeSeconds: Long = 0,
        mediaStreams: List<FindroidMediaStream> = emptyList(),
    ) =
        FindroidSource(
            id = id,
            name = "Test source",
            type = type,
            path = path,
            size = size,
            mediaStreams = mediaStreams,
            partialDownloadSize = partialDownloadSize,
            runtimeTicks = runtimeSeconds * 10_000_000,
        )

    fun movie(
        id: UUID = MOVIE_ID,
        sources: List<FindroidSource> = listOf(source()),
        playbackPositionTicks: Long = 0,
    ) =
        FindroidMovie(
            id = id,
            name = "Test movie",
            originalTitle = null,
            overview = "",
            sources = sources,
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = true,
            runtimeTicks = 1000,
            playbackPositionTicks = playbackPositionTicks,
            premiereDate = null,
            people = emptyList(),
            genres = emptyList(),
            communityRating = null,
            officialRating = null,
            status = "Ended",
            productionYear = null,
            endDate = null,
            trailer = null,
            images = FindroidImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )

    fun show(id: UUID = SHOW_ID) =
        FindroidShow(
            id = id,
            name = "Test show",
            originalTitle = null,
            overview = "",
            sources = emptyList(),
            seasons = emptyList(),
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = false,
            unplayedItemCount = null,
            genres = emptyList(),
            people = emptyList(),
            runtimeTicks = 0,
            communityRating = null,
            officialRating = null,
            status = "Ended",
            productionYear = null,
            endDate = null,
            trailer = null,
            images = FindroidImages(),
        )

    fun season(id: UUID = SEASON_ID) =
        FindroidSeason(
            id = id,
            name = "Season 1",
            seriesId = SHOW_ID,
            seriesName = "Test show",
            originalTitle = null,
            overview = "",
            sources = emptyList(),
            indexNumber = 1,
            episodes = emptyList(),
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = false,
            unplayedItemCount = null,
            images = FindroidImages(),
        )

    fun episode(
        id: UUID = EPISODE_ID,
        indexNumber: Int = 1,
        sources: List<FindroidSource> = listOf(source()),
        missing: Boolean = false,
        playbackPositionTicks: Long = 0,
    ) =
        FindroidEpisode(
            id = id,
            name = "Episode $indexNumber",
            originalTitle = null,
            overview = "",
            indexNumber = indexNumber,
            indexNumberEnd = null,
            parentIndexNumber = 1,
            sources = sources,
            played = false,
            favorite = false,
            canPlay = true,
            canDownload = true,
            runtimeTicks = 1000,
            playbackPositionTicks = playbackPositionTicks,
            premiereDate = null,
            seriesId = SHOW_ID,
            seriesName = "Test show",
            seasonId = SEASON_ID,
            seasonName = "Season 1",
            communityRating = null,
            people = emptyList(),
            missing = missing,
            images = FindroidImages(),
            chapters = emptyList(),
            trickplayInfo = null,
        )
}
