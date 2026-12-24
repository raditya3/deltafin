package dev.jdtech.jellyfin.download

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import timber.log.Timber

/**
 * Removes files of downloads that don't exist anymore. They are left behind when the process is
 * killed while a download is being deleted, or when its SD card is not available at that moment.
 */
@Singleton
class DownloadCleaner
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val database: ServerDatabaseDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var job: Job? = null

    /** Has to be called when the process is created, so before any download is running. */
    fun start() {
        job = scope.launch {
            try {
                clean()
            } catch (e: Exception) {
                Timber.e(e)
            }
        }
    }

    /** Files that are being written could be mistaken for leftovers. */
    suspend fun awaitFinished() {
        job?.join()
    }

    private fun clean() {
        val videoDirectories =
            context.getExternalFilesDirs(null).filterNotNull().map { File(it, "downloads") }
        for (directory in videoDirectories) {
            deleteUnknownVideoFiles(directory) { itemId, sourceId ->
                val source = runBlocking { database.getSource(sourceId) }
                // It could have been downloaded again to another storage
                source != null &&
                    File(source.path).parentFile?.canonicalFile == directory.canonicalFile &&
                    isItemStored(itemId)
            }
        }
        for (name in listOf("images", "trickplay")) {
            deleteUnknownItemFiles(File(context.filesDir, name), ::isItemStored)
        }
    }

    private fun isItemStored(id: UUID) = runBlocking { database.isItemStored(id) }
}

/** The names of all files of a video start with the ids of its item and source. */
internal fun deleteUnknownVideoFiles(
    directory: File,
    isKnown: (itemId: UUID, sourceId: String) -> Boolean,
) {
    // Everything is added to the database before its files are created, so the order is important
    for (file in directory.listFiles().orEmpty()) {
        val parts = file.name.split('.')
        val itemId = parseItemId(parts[0]) ?: continue
        val sourceId = parts.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: continue
        if (!file.isFile || isKnown(itemId, sourceId)) continue
        Timber.i("Deleting ${file.name}, ${file.length()} bytes")
        file.delete()
    }
}

/** Every item has its own directory. Partial files in there are never continued. */
internal fun deleteUnknownItemFiles(directory: File, isKnown: (itemId: UUID) -> Boolean) {
    for (itemDirectory in directory.listFiles().orEmpty()) {
        val itemId = parseItemId(itemDirectory.name) ?: continue
        if (isKnown(itemId)) {
            deletePartialFiles(itemDirectory)
        } else {
            Timber.i("Deleting ${itemDirectory.path}")
            itemDirectory.deleteRecursively()
        }
    }
}

internal fun deletePartialFiles(directory: File) {
    directory
        .walkBottomUp()
        .filter { it.isFile && it.name.endsWith(PARTIAL_DOWNLOAD_SUFFIX) }
        .forEach { it.delete() }
}

/** [UUID.fromString] also accepts shorter names. */
private fun parseItemId(name: String): UUID? =
    try {
        UUID.fromString(name).takeIf { it.toString().equals(name, ignoreCase = true) }
    } catch (_: IllegalArgumentException) {
        null
    }
