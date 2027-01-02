package dev.jdtech.jellyfin.models

import java.util.UUID

/**
 * A video on this device, which can still be incomplete.
 *
 * @property showId Null for a movie.
 * @property state Null when it is finished, like [downloadedBytes] and [totalBytes].
 */
data class StoredVideo(
    val itemId: UUID,
    val showId: UUID?,
    val path: String,
    val state: DownloadState?,
    val downloadedBytes: Long?,
    val totalBytes: Long?,
)
