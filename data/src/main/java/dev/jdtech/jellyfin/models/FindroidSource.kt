package dev.jdtech.jellyfin.models

import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.repository.JellyfinRepository
import java.io.File
import java.util.UUID
import org.jellyfin.sdk.model.api.MediaProtocol
import org.jellyfin.sdk.model.api.MediaSourceInfo

data class FindroidSource(
    val id: String,
    val name: String,
    val type: FindroidSourceType,
    val path: String,
    val size: Long,
    val mediaStreams: List<FindroidMediaStream>,
    /** The size of the complete video, 0 when nothing of it can be played yet. */
    val partialDownloadSize: Long = 0,
    /** Of the download, always the original for a file on the server. */
    val quality: DownloadQuality = DownloadQuality.ORIGINAL,
    /** 0 when unknown. Only known for a file on the server. */
    val runtimeTicks: Long = 0,
) {
    /** True for a local file that is still being downloaded. */
    val isPartialDownload: Boolean
        get() = type == FindroidSourceType.LOCAL && path.endsWith(PARTIAL_DOWNLOAD_SUFFIX)

    val canPlay: Boolean
        get() = !isPartialDownload || partialDownloadSize > 0
}

const val PARTIAL_DOWNLOAD_SUFFIX = ".download"

/**
 * The last part of a video, which is downloaded first because it often contains the index. Only
 * exists when it is complete, and as long as the video itself is not.
 */
fun indexFileOf(videoPath: String): File =
    File(videoPath.removeSuffix(PARTIAL_DOWNLOAD_SUFFIX) + ".index")

suspend fun MediaSourceInfo.toFindroidSource(
    jellyfinRepository: JellyfinRepository,
    itemId: UUID,
    includePath: Boolean = false,
): FindroidSource {
    val path =
        when (protocol) {
            MediaProtocol.FILE -> {
                try {
                    if (includePath) jellyfinRepository.getStreamUrl(itemId, id.orEmpty()) else ""
                } catch (_: Exception) {
                    ""
                }
            }
            MediaProtocol.HTTP -> this.path.orEmpty()
            else -> ""
        }
    return FindroidSource(
        id = id.orEmpty(),
        name = name.orEmpty(),
        type = FindroidSourceType.REMOTE,
        path = path,
        size = size ?: 0,
        mediaStreams =
            mediaStreams?.map { it.toFindroidMediaStream(jellyfinRepository) } ?: emptyList(),
        runtimeTicks = runTimeTicks ?: 0,
    )
}

suspend fun FindroidSourceDto.toFindroidSource(
    serverDatabaseDao: ServerDatabaseDao,
): FindroidSource {
    val download =
        if (path.endsWith(PARTIAL_DOWNLOAD_SUFFIX)) {
            serverDatabaseDao.getDownloadsBySourceId(id).firstOrNull {
                it.type == DownloadType.VIDEO
            }
        } else {
            null
        }
    return FindroidSource(
        id = id,
        name = name,
        type = type,
        path = path,
        size = File(path).length(),
        mediaStreams =
            serverDatabaseDao.getMediaStreamsBySourceId(id).map { it.toFindroidMediaStream() },
        partialDownloadSize =
            download
                ?.takeIf {
                    if (quality == DownloadQuality.ORIGINAL) it.downloadedBytes > 0
                    // Nothing can be played before the first piece is complete
                    else PieceList.read(piecesFileOf(path))?.pieces?.isNotEmpty() == true
                }
                ?.totalBytes ?: 0,
        quality = quality,
    )
}

enum class FindroidSourceType {
    REMOTE,
    LOCAL,
}
