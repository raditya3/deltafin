package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadError
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import java.io.File
import java.io.IOException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import timber.log.Timber

/** Processes the parts in the downloads table, one at a time and item by item. */
class DownloadQueue
@Inject
constructor(
    private val database: ServerDatabaseDao,
    private val processor: DownloadPartProcessor,
    private val storage: DownloadStorage,
    private val gate: DownloadGate,
    private val notifications: DownloadNotifications,
) {
    enum class Outcome {
        FINISHED,
        OUT_OF_TIME,
        LOW_BATTERY,
        INTERRUPTED,
        INTERRUPTED_WITH_PROGRESS,
    }

    private var hasProgress = false

    suspend fun process(): Outcome =
        withContext(Dispatchers.IO) {
            hasProgress = false
            processor.reset()

            val skippedServers = mutableSetOf<String>()
            val skippedSources = mutableSetOf<String>()
            val skippedDownloads = mutableSetOf<Long>()
            val postponedSubtitles = mutableSetOf<String>()

            while (true) {
                val unfinished = database.getUnfinishedDownloads()
                val download =
                    unfinished
                        .filterNot {
                            it.serverId in skippedServers ||
                                it.sourceId in skippedSources ||
                                it.id in skippedDownloads ||
                                (it.type == DownloadType.SUBTITLE &&
                                    it.sourceId in postponedSubtitles)
                        }
                        .minWithOrNull(
                            compareBy({ it.queuedAt }, { it.sourceId }, { it.type }, { it.id }),
                        )

                if (download == null) {
                    return@withContext when {
                        unfinished.isEmpty() -> Outcome.FINISHED
                        hasProgress -> Outcome.INTERRUPTED_WITH_PROGRESS
                        else -> Outcome.INTERRUPTED
                    }
                }

                // Null when the user removed or paused the download
                val step = gate.runDownload(download.sourceId) { run(download.id) } ?: continue
                Timber.d("Download ${download.id} (${download.type}): $step")

                when (step) {
                    is DownloadStep.Done -> {
                        hasProgress = true
                        if (download.type == DownloadType.VIDEO) {
                            postponedSubtitles.remove(download.sourceId)
                        }
                    }
                    is DownloadStep.NotReady -> postponedSubtitles.add(download.sourceId)
                    is DownloadStep.ConnectionLost -> skippedServers.add(download.serverId)
                    is DownloadStep.TryLater -> {
                        database.increaseDownloadAttempts(download.id)
                        when {
                            // Nothing else can be done without the metadata
                            download.type == DownloadType.METADATA ->
                                skippedSources.add(download.sourceId)
                            download.isOptional && download.attempts + 1 >= MAX_DOWNLOAD_ATTEMPTS ->
                                drop(download)
                            else -> skippedDownloads.add(download.id)
                        }
                    }
                    is DownloadStep.Failed -> {
                        val isStorageError =
                            step.error == DownloadError.STORAGE_FULL ||
                                step.error == DownloadError.STORAGE_UNAVAILABLE
                        val isVideoFinished = unfinished.none {
                            it.sourceId == download.sourceId && it.type == DownloadType.VIDEO
                        }
                        if (download.isOptional && (!isStorageError || isVideoFinished)) {
                            drop(download)
                        } else {
                            database.failDownloads(download.sourceId, step.error)
                            notifications.showFailed(download, step.error)
                        }
                    }
                }
            }
            @Suppress("UNREACHABLE_CODE") Outcome.FINISHED
        }

    /** The video can be watched without these parts. */
    private val DownloadDto.isOptional
        get() =
            type == DownloadType.IMAGES ||
                type == DownloadType.SUBTITLE ||
                type == DownloadType.TRICKPLAY

    private suspend fun drop(download: DownloadDto) {
        download.mediaStreamId?.let { database.deleteMediaStream(it) }
        download.path?.let { File(it).delete() }
        when (download.type) {
            // Not used without the information that is stored after the last file
            DownloadType.TRICKPLAY ->
                storage.trickplayDirectory(download.itemId, download.sourceId).deleteRecursively()
            // The finished ones can be used
            DownloadType.IMAGES -> deletePartialFiles(storage.imagesDirectory(download.itemId))
            else -> Unit
        }
        database.deleteDownload(download.id)
    }

    private suspend fun run(downloadId: Long): DownloadStep {
        // Could have been removed or changed since the queue was read
        val download = database.getDownload(downloadId) ?: return DownloadStep.Done
        if (database.startDownload(download.id) == 0) return DownloadStep.Done

        try {
            return processor.process(download, onProgress = { hasProgress = true })
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidStatusException) {
            Timber.e(e)
            return if (e.isPermanent) DownloadStep.Failed(DownloadError.SERVER_REJECTED)
            else DownloadStep.TryLater
        } catch (e: ApiClientException) {
            Timber.e(e)
            return DownloadStep.ConnectionLost
        } catch (e: IOException) {
            // Network errors are handled where they occur, so this is about a file
            Timber.e(e)
            return DownloadStep.Failed(e.toStorageError())
        } catch (e: Exception) {
            Timber.e(e)
            return DownloadStep.Failed(DownloadError.UNKNOWN)
        } finally {
            withContext(NonCancellable) {
                if (database.getDownload(download.id)?.state == DownloadState.RUNNING) {
                    database.setDownloadState(download.id, DownloadState.WAITING)
                }
            }
        }
    }

    private val InvalidStatusException.isPermanent
        get() = status in 400..499 && status !in setOf(408, 425, 429)
}
