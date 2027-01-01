package dev.jdtech.jellyfin.download

import android.content.Context
import android.os.Environment
import android.os.StatFs
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** The only class that decides where the files of downloads are stored. */
@Singleton
class DownloadStorage @Inject constructor(@param:ApplicationContext private val context: Context) {
    /** The videos can be on every storage, for example also on an SD card. */
    val videoDirectories: List<File>
        get() = context.getExternalFilesDirs(null).filterNotNull().map(::videoDirectory)

    private val imagesRoot = File(context.filesDir, "images")
    private val trickplayRoot = File(context.filesDir, "trickplay")

    /** These contain one directory for every item. */
    val itemRoots = listOf(imagesRoot, trickplayRoot)

    /** Returns null when the storage does not exist or is not available, like a removed SD card. */
    fun getVolume(index: Int): File? =
        context.getExternalFilesDirs(null).getOrNull(index)?.takeIf(::isAvailable)

    /** Every storage that can be used right now, with the index for [getVolume]. */
    fun getVolumes(): List<IndexedValue<File>> =
        context.getExternalFilesDirs(null).withIndex().mapNotNull { (index, file) ->
            file?.takeIf(::isAvailable)?.let { IndexedValue(index, it) }
        }

    fun isRemovable(volume: File): Boolean = Environment.isExternalStorageRemovable(volume)

    fun isAvailable(file: File): Boolean =
        Environment.getExternalStorageState(file) == Environment.MEDIA_MOUNTED

    fun getAvailableBytes(volume: File): Long = StatFs(volume.path).availableBytes

    fun partialVideoFile(volume: File, itemId: UUID, sourceId: String): File =
        File(
            videoDirectory(volume),
            "$itemId.${requireSafeName(sourceId)}$PARTIAL_DOWNLOAD_SUFFIX",
        )

    fun imagesDirectory(itemId: UUID) = File(imagesRoot, itemId.toString())

    fun trickplayDirectory(itemId: UUID, sourceId: String) =
        File(File(trickplayRoot, itemId.toString()), requireSafeName(sourceId))

    /** Removes everything except for the video and its subtitles. */
    fun deleteItemFiles(itemId: UUID) {
        for (root in itemRoots) File(root, itemId.toString()).deleteRecursively()
    }

    private fun videoDirectory(volume: File) = File(volume, "downloads")
}

/**
 * The ids of sources are chosen by the server. With a name like "../../databases" a server could
 * make the app overwrite or delete its own files.
 */
internal fun isSafeName(name: String): Boolean =
    name.isNotEmpty() &&
        name.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "-_" }

private fun requireSafeName(name: String): String {
    require(isSafeName(name)) { "Invalid source id" }
    return name
}
