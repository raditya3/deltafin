package dev.jdtech.jellyfin.download

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.system.ErrnoException
import android.system.OsConstants
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadError
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.FindroidSources
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import dev.jdtech.jellyfin.models.indexFileOf
import dev.jdtech.jellyfin.models.toFindroidMediaStreamDto
import dev.jdtech.jellyfin.models.toFindroidSeasonDto
import dev.jdtech.jellyfin.models.toFindroidSegment
import dev.jdtech.jellyfin.models.toFindroidSegmentsDto
import dev.jdtech.jellyfin.models.toFindroidShowDto
import dev.jdtech.jellyfin.models.toFindroidTrickplayInfoDto
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.JellyfinRepositoryImpl
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import timber.log.Timber

/** Processes the parts in the downloads table, one at a time and item by item. */
class DownloadQueue
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val database: ServerDatabaseDao,
    private val appPreferences: AppPreferences,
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

    private sealed interface Step {
        data object Done : Step

        /** The server could not be reached. */
        data object ConnectionLost : Step

        /** The server had a problem with this part. */
        data object TryLater : Step

        data class Failed(val error: DownloadError) : Step
    }

    private class Session(val api: JellyfinApi, val repository: JellyfinRepository) {
        val baseUrl = repository.getBaseUrl().trimEnd('/')
    }

    private val downloader = ResumableFileDownloader(client)
    private val indexDownloader = MediaIndexDownloader(client)
    private val sessions = mutableMapOf<Pair<String, UUID>, Session?>()
    private var hasProgress = false

    suspend fun process(): Outcome =
        withContext(Dispatchers.IO) {
            hasProgress = false
            sessions.clear()

            val skippedServers = mutableSetOf<String>()
            val skippedSources = mutableSetOf<String>()
            val skippedDownloads = mutableSetOf<Long>()

            while (true) {
                val unfinished = database.getUnfinishedDownloads()
                val download =
                    unfinished
                        .filterNot {
                            it.serverId in skippedServers ||
                                it.sourceId in skippedSources ||
                                it.id in skippedDownloads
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
                    is Step.Done -> hasProgress = true
                    is Step.ConnectionLost -> skippedServers.add(download.serverId)
                    is Step.TryLater -> {
                        database.increaseDownloadAttempts(download.id)
                        when {
                            // Nothing else can be done without the metadata
                            download.type == DownloadType.METADATA ->
                                skippedSources.add(download.sourceId)
                            download.isOptional && download.attempts + 1 >= MAX_ATTEMPTS ->
                                drop(download)
                            else -> skippedDownloads.add(download.id)
                        }
                    }
                    is Step.Failed -> {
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
            DownloadType.TRICKPLAY -> trickplayDirectory(download).deleteRecursively()
            // The finished ones can be used
            DownloadType.IMAGES ->
                deletePartialFiles(File(context.filesDir, "images/${download.itemId}"))
            else -> Unit
        }
        database.deleteDownload(download.id)
    }

    private suspend fun run(downloadId: Long): Step {
        // Could have been removed or changed since the queue was read
        val download = database.getDownload(downloadId) ?: return Step.Done
        if (database.startDownload(download.id) == 0) return Step.Done

        try {
            val session =
                getSession(download.serverId, download.userId)
                    ?: return Step.Failed(DownloadError.UNKNOWN)

            return when (download.type) {
                DownloadType.METADATA -> downloadMetadata(download, session)
                DownloadType.IMAGES -> downloadImages(download, session)
                DownloadType.SUBTITLE,
                DownloadType.VIDEO -> downloadFile(download, session)
                DownloadType.TRICKPLAY -> downloadTrickplay(download, session)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: InvalidStatusException) {
            Timber.e(e)
            return if (e.isPermanent) Step.Failed(DownloadError.SERVER_REJECTED) else Step.TryLater
        } catch (e: ApiClientException) {
            Timber.e(e)
            return Step.ConnectionLost
        } catch (e: IOException) {
            // Network errors are handled where they occur, so this is about a file
            Timber.e(e)
            return Step.Failed(e.toStorageError())
        } catch (e: Exception) {
            Timber.e(e)
            return Step.Failed(DownloadError.UNKNOWN)
        } finally {
            withContext(NonCancellable) {
                if (database.getDownload(download.id)?.state == DownloadState.RUNNING) {
                    database.setDownloadState(download.id, DownloadState.WAITING)
                }
            }
        }
    }

    /**
     * The user can switch to another server or to offline mode while there are still downloads in
     * the queue, therefore the shared api can't be used here.
     */
    private suspend fun getSession(serverId: String, userId: UUID): Session? =
        sessions.getOrPut(serverId to userId) {
            val address = database.getServerCurrentAddress(serverId) ?: return@getOrPut null
            val user = database.getUser(userId) ?: return@getOrPut null
            val api =
                JellyfinApi(
                    androidContext = context,
                    // Nobody is waiting for this, and a slow connection is not a lost connection
                    requestTimeout =
                        maxOf(
                            appPreferences.getValue(appPreferences.requestTimeout),
                            MIN_REQUEST_TIMEOUT_MILLIS,
                        ),
                    connectTimeout = appPreferences.getValue(appPreferences.connectTimeout),
                    socketTimeout = appPreferences.getValue(appPreferences.socketTimeout),
                )
            api.api.update(baseUrl = address.address, accessToken = user.accessToken)
            api.userId = user.id
            Session(api, JellyfinRepositoryImpl(context, api, database, appPreferences))
        }

    private suspend fun downloadMetadata(download: DownloadDto, session: Session): Step {
        val source =
            session.repository.getMediaSources(download.itemId, includePath = true).firstOrNull {
                it.id == download.sourceId && it.type == FindroidSourceType.REMOTE
            }
        if (source == null || source.path.isBlank()) {
            return Step.Failed(DownloadError.SERVER_REJECTED)
        }

        val item = session.repository.getItem(download.itemId)
        if (item is FindroidEpisode) {
            val show = session.repository.getShow(item.seriesId)
            val season = session.repository.getSeason(item.seasonId)
            database.upsertShow(show.toFindroidShowDto(download.serverId))
            database.upsertSeason(season.toFindroidSeasonDto())
        }

        try {
            session.api.mediaSegmentApi.getItemSegments(download.itemId).content.items.forEach {
                database.insertSegment(
                    it.toFindroidSegment().toFindroidSegmentsDto(download.itemId),
                )
            }
        } catch (e: InvalidStatusException) {
            // Not supported by older servers
            Timber.w(e)
        }

        val videoPath = download.path!!
        val subtitles =
            source.mediaStreams
                .filter { it.isExternal && !it.path.isNullOrBlank() }
                .map { mediaStream ->
                    val id = UUID.randomUUID()
                    val path =
                        videoPath.removeSuffix(PARTIAL_DOWNLOAD_SUFFIX) +
                            ".$id$PARTIAL_DOWNLOAD_SUFFIX"
                    mediaStream.toFindroidMediaStreamDto(id, source.id, path) to
                        DownloadDto(
                            sourceId = download.sourceId,
                            itemId = download.itemId,
                            serverId = download.serverId,
                            userId = download.userId,
                            mediaStreamId = id,
                            type = DownloadType.SUBTITLE,
                            url = relativeUrl(mediaStream.path!!, session.baseUrl),
                            path = path,
                            queuedAt = download.queuedAt,
                        )
                }

        database.finishMetadataDownload(
            download = download,
            videoUrl = relativeUrl(source.path, session.baseUrl),
            subtitles = subtitles,
        )
        return Step.Done
    }

    private suspend fun downloadImages(download: DownloadDto, session: Session): Step {
        val item = session.repository.getItem(download.itemId)
        val items = mutableListOf<FindroidItem?>(item)
        if (item is FindroidEpisode) {
            items.add(session.repository.getSeason(item.seasonId))
            items.add(session.repository.getShow(item.seriesId))
        }

        for (imageItem in items.filterNotNull()) {
            val directory = File(context.filesDir, "images/${imageItem.id}")
            val images =
                mapOf(
                    "primary" to imageItem.images.primary,
                    "backdrop" to imageItem.images.backdrop,
                )
            for ((name, uri) in images) {
                if (uri == null) continue
                val step = downloadImage(uri, File(directory, name))
                if (step != Step.Done) return step
            }
        }

        database.deleteDownload(download.id)
        return Step.Done
    }

    private suspend fun downloadImage(uri: Uri, file: File): Step {
        if (file.exists()) return Step.Done

        val partialFile = File(file.path + PARTIAL_DOWNLOAD_SUFFIX)
        val result = downloader.download(uri.toString(), partialFile, TransferPosition()) {}
        return when (result) {
            is TransferResult.Completed -> {
                rename(partialFile, file)
                Step.Done
            }
            // The other images could still be available
            is TransferResult.Rejected -> Step.Done
            else -> result.toStep()
        }
    }

    private suspend fun downloadFile(download: DownloadDto, session: Session): Step {
        val partialFile = File(download.path!!)
        val file = File(download.path!!.removeSuffix(PARTIAL_DOWNLOAD_SUFFIX))
        val isVideo = download.type == DownloadType.VIDEO

        // It can take a while before an SD card is available after the device is started
        if (Environment.getExternalStorageState(partialFile) != Environment.MEDIA_MOUNTED) {
            return if (download.attempts + 1 < MAX_ATTEMPTS) Step.TryLater
            else Step.Failed(DownloadError.STORAGE_UNAVAILABLE)
        }

        if (isVideo) {
            notifications.showProgress(download, download.downloadedBytes, download.totalBytes)
        }

        // The process was killed after renaming the file, but before the database was updated
        val isAlreadyRenamed =
            download.totalBytes > 0 &&
                download.downloadedBytes == download.totalBytes &&
                !partialFile.exists() &&
                file.length() == download.totalBytes

        val indexFile = indexFileOf(partialFile.path)

        if (!isAlreadyRenamed) {
            val url =
                absoluteUrl(
                    download.url ?: return Step.Failed(DownloadError.UNKNOWN),
                    session.baseUrl,
                )
            var startPosition =
                TransferPosition(
                    downloadedBytes = download.downloadedBytes,
                    totalBytes = download.totalBytes,
                    validator = download.validator,
                )
            if (isVideo) {
                val indexResult =
                    indexDownloader.download(
                        url = url,
                        videoFile = partialFile,
                        position = startPosition,
                        indexFile = indexFile,
                        onVersionFound = {
                            startPosition = it
                            saveProgress(download, it)
                        },
                        onProgress = { hasProgress = true },
                    )
                if (indexResult != TransferResult.Completed) return indexResult.toStep()
            }

            val result =
                downloader.download(url = url, file = partialFile, position = startPosition) {
                    position ->
                    if (position.downloadedBytes > download.downloadedBytes) hasProgress = true
                    if (isVideo && !position.isSameVersion(startPosition)) {
                        MediaIndexDownloader.delete(indexFile)
                    }
                    saveProgress(download, position)
                    if (isVideo) {
                        notifications.showProgress(
                            download,
                            position.downloadedBytes,
                            position.totalBytes,
                        )
                    }
                }
            if (result != TransferResult.Completed) return result.toStep()
            rename(partialFile, file)
        }

        // Before the download is removed from the database, otherwise it could be left behind
        if (isVideo) MediaIndexDownloader.delete(indexFile)
        database.finishFileDownload(download, file.path)
        if (isVideo) {
            notifications.cancelProgress()
            notifications.showFinished(download)
        }
        return Step.Done
    }

    /**
     * Blocks on purpose, the progress also has to be saved when the download is being cancelled.
     */
    private fun saveProgress(download: DownloadDto, position: TransferPosition) = runBlocking {
        database.setDownloadProgress(
            id = download.id,
            downloadedBytes = position.downloadedBytes,
            totalBytes = position.totalBytes,
            validator = position.validator,
        )
    }

    /** The size and validator are not known before the first response. */
    private fun TransferPosition.isSameVersion(start: TransferPosition): Boolean =
        start.totalBytes == 0L ||
            (totalBytes == start.totalBytes &&
                (start.validator == null || validator == start.validator))

    private suspend fun downloadTrickplay(download: DownloadDto, session: Session): Step {
        val item = session.repository.getItem(download.itemId)
        val trickplayInfo = (item as? FindroidSources)?.trickplayInfo?.get(download.sourceId)

        if (trickplayInfo != null) {
            val tileCount =
                ceil(
                        trickplayInfo.thumbnailCount
                            .toDouble()
                            .div(trickplayInfo.tileWidth * trickplayInfo.tileHeight),
                    )
                    .toInt()
            val directory = trickplayDirectory(download)
            directory.mkdirs()

            for (index in 0 until tileCount) {
                val file = File(directory, index.toString())
                if (file.exists()) continue
                val data =
                    session.api.trickPlayApi
                        .getTrickplayTileImage(download.itemId, trickplayInfo.width, index)
                        .content
                val partialFile = File(directory, "$index$PARTIAL_DOWNLOAD_SUFFIX")
                partialFile.writeBytes(data)
                rename(partialFile, file)
                hasProgress = true
            }

            database.insertTrickplayInfo(
                trickplayInfo.toFindroidTrickplayInfoDto(download.sourceId),
            )
        }

        database.deleteDownload(download.id)
        return Step.Done
    }

    private fun trickplayDirectory(download: DownloadDto) =
        File(context.filesDir, "trickplay/${download.itemId}/${download.sourceId}")

    private fun rename(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Failed to rename ${from.name}")
    }

    private fun TransferResult.toStep(): Step =
        when (this) {
            is TransferResult.Completed -> Step.Done
            is TransferResult.ConnectionLost -> {
                Timber.w(cause, "Connection lost during download")
                Step.ConnectionLost
            }
            is TransferResult.ServerError -> Step.TryLater
            is TransferResult.Rejected -> Step.Failed(DownloadError.SERVER_REJECTED)
            is TransferResult.StorageError -> {
                Timber.e(cause)
                Step.Failed(cause.toStorageError())
            }
        }

    private fun IOException.toStorageError(): DownloadError {
        val causes = generateSequence<Throwable>(this) { it.cause }
        val errno = causes.firstNotNullOfOrNull { (it as? ErrnoException)?.errno }
        return if (
            errno == OsConstants.ENOSPC ||
                errno == OsConstants.EDQUOT ||
                causes.any { it is StorageFullException }
        ) {
            DownloadError.STORAGE_FULL
        } else {
            DownloadError.STORAGE_UNAVAILABLE
        }
    }

    private val InvalidStatusException.isPermanent
        get() = status in 400..499 && status !in setOf(408, 425, 429)

    private companion object {
        const val MAX_ATTEMPTS = 5
        const val MIN_REQUEST_TIMEOUT_MILLIS = 5 * 60 * 1000L

        val client by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
        }
    }
}
