package dev.jdtech.jellyfin.testing

import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaSourceType
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamProtocol
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayAccess
import org.jellyfin.sdk.model.api.TrickplayInfoDto
import org.jellyfin.sdk.model.api.UserDto

/** Items as they are sent by the server, with the same ids as [TestItems]. */
object ServerItems {
    fun movie(
        id: UUID = TestItems.MOVIE_ID,
        sourceId: String = TestItems.SOURCE_ID,
        size: Long = 1000,
        hasSubtitle: Boolean = false,
        hasTrickplay: Boolean = false,
        runtimeSeconds: Long? = null,
    ) =
        item(id, BaseItemKind.MOVIE, "Test movie")
            .withVideo(sourceId, size, hasSubtitle, hasTrickplay)
            .let { movie ->
                val ticks = runtimeSeconds?.let { it * 10_000_000 }
                movie.copy(mediaSources = movie.mediaSources?.map { it.copy(runTimeTicks = ticks) })
            }

    fun episode(
        id: UUID = TestItems.EPISODE_ID,
        sourceId: String = TestItems.SOURCE_ID,
        size: Long = 1000,
        indexNumber: Int = 1,
    ) =
        item(id, BaseItemKind.EPISODE, "Episode $indexNumber")
            .copy(
                seriesId = TestItems.SHOW_ID,
                seriesName = "Test show",
                seasonId = TestItems.SEASON_ID,
                seasonName = "Season 1",
                indexNumber = indexNumber,
                parentIndexNumber = 1,
            )
            .withVideo(sourceId, size, hasSubtitle = false, hasTrickplay = false)

    fun show() = item(TestItems.SHOW_ID, BaseItemKind.SERIES, "Test show")

    fun season() =
        item(TestItems.SEASON_ID, BaseItemKind.SEASON, "Season 1")
            .copy(seriesId = TestItems.SHOW_ID, seriesName = "Test show", indexNumber = 1)

    private fun item(id: UUID, type: BaseItemKind, name: String) =
        BaseItemDto(
            id = id,
            type = type,
            mediaType = MediaType.VIDEO,
            name = name,
            canDownload = true,
            playAccess = PlayAccess.FULL,
            imageTags = mapOf(ImageType.PRIMARY to "tag"),
            backdropImageTags = listOf("tag"),
        )

    private fun BaseItemDto.withVideo(
        sourceId: String,
        size: Long,
        hasSubtitle: Boolean,
        hasTrickplay: Boolean,
    ): BaseItemDto {
        val streams = buildList {
            add(stream(0, MediaStreamType.VIDEO))
            if (hasSubtitle) {
                val url = "/Videos/$id/$sourceId/Subtitles/1/0/Stream.srt"
                add(stream(1, MediaStreamType.SUBTITLE, url))
            }
        }
        return copy(
            mediaSources = listOf(source(sourceId, size, streams)),
            trickplay =
                if (hasTrickplay) {
                    mapOf(sourceId to mapOf("320" to TrickplayInfoDto(320, 180, 10, 10, 250, 1, 1)))
                } else {
                    null
                },
        )
    }

    private fun source(id: String, size: Long, streams: List<MediaStream>) =
        MediaSourceInfo(
            id = id,
            name = "Test source",
            protocol = MediaProtocol.FILE,
            type = MediaSourceType.DEFAULT,
            size = size,
            container = "mkv",
            isRemote = false,
            readAtNativeFramerate = false,
            ignoreDts = false,
            ignoreIndex = false,
            genPtsInput = false,
            supportsTranscoding = false,
            supportsDirectStream = true,
            supportsDirectPlay = true,
            isInfiniteStream = false,
            requiresOpening = false,
            requiresClosing = false,
            requiresLooping = false,
            supportsProbing = true,
            transcodingSubProtocol = MediaStreamProtocol.HTTP,
            hasSegments = true,
            mediaStreams = streams,
        )

    private fun stream(index: Int, type: MediaStreamType, deliveryUrl: String? = null) =
        MediaStream(
            index = index,
            isOriginal = false,
            type = type,
            codec = if (type == MediaStreamType.SUBTITLE) "subrip" else "h264",
            language = "eng",
            title = "Test stream",
            deliveryUrl = deliveryUrl,
            isExternal = deliveryUrl != null,
            isInterlaced = false,
            isDefault = false,
            isForced = false,
            isHearingImpaired = false,
            isTextSubtitleStream = deliveryUrl != null,
            supportsExternalStream = deliveryUrl != null,
        )
}

fun createUserDto(id: UUID = TestEnvironment.USER_ID, name: String = "Alex") =
    UserDto(
        id = id,
        name = name,
        serverId = TestServer.ID,
        hasPassword = true,
        hasConfiguredPassword = true,
        hasConfiguredEasyPassword = false,
    )
