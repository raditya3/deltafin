package dev.jdtech.jellyfin.models

import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.PrimaryKey
import java.util.UUID

/** The parts of a download. They are processed in the order in which they are declared here. */
enum class DownloadType {
    /** Looks up the media source, and stores the show, season and media segments. */
    METADATA,
    IMAGES,
    SUBTITLE,
    VIDEO,
    /**
     * Is inside of the original, while the video is a smaller one. The server has to read all of
     * the original for it, which slows down making the video smaller. That's why it comes
     * afterwards.
     */
    EMBEDDED_SUBTITLE,
    TRICKPLAY,
}

enum class DownloadState {
    /** Has not been started yet. */
    QUEUED,
    RUNNING,
    /** Was interrupted and will continue automatically. */
    WAITING,
    /** Stopped by the user, who also has to resume it. */
    PAUSED,
    /** Needs the user to retry. */
    FAILED,
}

enum class DownloadError {
    SERVER_REJECTED,
    STORAGE_FULL,
    STORAGE_UNAVAILABLE,
    UNKNOWN,
    /** The server didn't make the video smaller, but the original can still be downloaded. */
    CONVERSION_FAILED,
}

/**
 * One unfinished part of a download. Rows are removed as soon as their part is finished.
 *
 * @property url Relative to the address of the server, or absolute when it is on another host. Null
 *   as long as the [DownloadType.METADATA] part has not been processed.
 * @property path The partial file, ending with [PARTIAL_DOWNLOAD_SUFFIX].
 * @property totalBytes 0 when unknown, and an estimate for a converted video. For
 *   [DownloadType.METADATA] the expected size of the video, which is only known for sure when its
 *   own part has been started.
 * @property downloadedBytes The amount of bytes which are guaranteed to be stored in [path].
 * @property validator The ETag or Last-Modified header of the file on the server. For a converted
 *   video the position in the piece that is being downloaded, because every piece is a file there.
 */
@Entity(tableName = "downloads", indices = [Index("sourceId")])
data class DownloadDto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val itemId: UUID,
    val serverId: String,
    val userId: UUID,
    val mediaStreamId: UUID? = null,
    val type: DownloadType,
    val state: DownloadState = DownloadState.QUEUED,
    val error: DownloadError? = null,
    val url: String? = null,
    val path: String? = null,
    val totalBytes: Long = 0,
    val downloadedBytes: Long = 0,
    val validator: String? = null,
    val attempts: Int = 0,
    val queuedAt: Long,
)
