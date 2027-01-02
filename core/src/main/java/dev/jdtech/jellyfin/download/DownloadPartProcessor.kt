package dev.jdtech.jellyfin.download

import android.net.Uri
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.images.downloadedImageUrl
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadError
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMediaStream
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.FindroidSources
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import dev.jdtech.jellyfin.models.PieceList
import dev.jdtech.jellyfin.models.indexFileOf
import dev.jdtech.jellyfin.models.piecesFileOf
import dev.jdtech.jellyfin.models.toFindroidMediaStreamDto
import dev.jdtech.jellyfin.models.toFindroidSeasonDto
import dev.jdtech.jellyfin.models.toFindroidSegment
import dev.jdtech.jellyfin.models.toFindroidSegmentsDto
import dev.jdtech.jellyfin.models.toFindroidShowDto
import dev.jdtech.jellyfin.models.toFindroidTrickplayInfoDto
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.math.ceil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber

/** Downloads one part of an item, and removes it from the downloads table when it is finished. */
interface DownloadPartProcessor {
    /** Forgets the addresses and logins of servers, they can have changed since the last time. */
    fun reset()

    /** @param onProgress Is called when something is stored that does not have to be repeated. */
    suspend fun process(download: DownloadDto, onProgress: () -> Unit): DownloadStep
}

/** Gets everything from the server that the item belongs to. */
class JellyfinPartProcessor
@Inject
constructor(
    private val database: ServerDatabaseDao,
    private val sessionFactory: DownloadSessionFactory,
    private val storage: DownloadStorage,
    private val notifications: DownloadNotifications,
    private val speeds: DownloadSpeeds,
) : DownloadPartProcessor {
    private val downloader = ResumableFileDownloader(client)
    private val indexDownloader = MediaIndexDownloader(client)

    private val sessions = mutableMapOf<Pair<String, UUID>, DownloadSession?>()

    override fun reset() {
        sessions.clear()
    }

    override suspend fun process(download: DownloadDto, onProgress: () -> Unit): DownloadStep {
        val session =
            sessions.getOrPut(download.serverId to download.userId) {
                sessionFactory.create(download.serverId, download.userId)
            } ?: return DownloadStep.Failed(DownloadError.UNKNOWN)

        return when (download.type) {
            DownloadType.METADATA -> downloadMetadata(download, session)
            DownloadType.IMAGES -> downloadImages(download, session)
            DownloadType.SUBTITLE -> downloadFile(download, session, onProgress)
            DownloadType.VIDEO -> {
                val quality = database.getSource(download.sourceId)?.quality
                if (quality == null || quality == DownloadQuality.ORIGINAL) {
                    downloadFile(download, session, onProgress)
                } else {
                    downloadConverted(download, quality, session, onProgress)
                }
            }
            DownloadType.EMBEDDED_SUBTITLE ->
                downloadFile(download, session, onProgress, subtitleDownloader) { result ->
                    val cause = (result as? TransferResult.ConnectionLost)?.cause
                    if (cause is NoAnswerException) DownloadStep.TryLater else result.toStep()
                }
            DownloadType.TRICKPLAY -> downloadTrickplay(download, session, onProgress)
        }
    }

    private suspend fun downloadMetadata(
        download: DownloadDto,
        session: DownloadSession,
    ): DownloadStep {
        val source =
            session.repository.getMediaSources(download.itemId, includePath = true).firstOrNull {
                it.id == download.sourceId && it.type == FindroidSourceType.REMOTE
            }
        if (source == null || source.path.isBlank()) {
            return DownloadStep.Failed(DownloadError.SERVER_REJECTED)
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
        val quality = database.getSource(download.sourceId)?.quality
        val isConverted = quality != null && quality != DownloadQuality.ORIGINAL
        val subtitles =
            source.mediaStreams
                .mapNotNull { stream ->
                    val type =
                        if (stream.isExternal) DownloadType.SUBTITLE
                        else DownloadType.EMBEDDED_SUBTITLE
                    (if (isConverted) stream.asSubtitleFile() else stream)?.let { it to type }
                }
                .filter { (stream, _) -> stream.isExternal && !stream.path.isNullOrBlank() }
                .map { (mediaStream, type) ->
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
                            type = type,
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
        return DownloadStep.Done
    }

    /** A converted video has no subtitles in it, but the server sends them as files as well. */
    private fun FindroidMediaStream.asSubtitleFile(): FindroidMediaStream? {
        val address = path?.toHttpUrlOrNull()
        if (type != MediaStreamType.SUBTITLE || address == null) return null
        return copy(
            isExternal = true,
            // It doesn't need the login
            path = address.withParameters().toString(),
            codec =
                when (address.encodedPath.substringAfterLast('.')) {
                    "srt" -> "subrip"
                    "ass",
                    "ssa" -> "ass"
                    else -> codec
                },
        )
    }

    private suspend fun downloadImages(
        download: DownloadDto,
        session: DownloadSession,
    ): DownloadStep {
        val item = session.repository.getItem(download.itemId)
        val items = mutableListOf<FindroidItem?>(item)
        if (item is FindroidEpisode) {
            items.add(session.repository.getSeason(item.seasonId))
            items.add(session.repository.getShow(item.seriesId))
        }

        for (imageItem in items.filterNotNull()) {
            val directory = storage.imagesDirectory(imageItem.id)
            val images =
                mapOf(
                    "primary" to imageItem.images.primary,
                    "backdrop" to imageItem.images.backdrop,
                )
            for ((name, uri) in images) {
                if (uri == null) continue
                val step = downloadImage(uri, File(directory, name))
                if (step != DownloadStep.Done) return step
            }
        }

        database.deleteDownload(download.id)
        return DownloadStep.Done
    }

    private suspend fun downloadImage(uri: Uri, file: File): DownloadStep {
        if (file.exists()) return DownloadStep.Done

        val partialFile = File(file.path + PARTIAL_DOWNLOAD_SUFFIX)
        val result =
            downloader.download(
                downloadedImageUrl(uri.toString()),
                partialFile,
                TransferPosition(),
            ) {}
        return when (result) {
            is TransferResult.Completed -> {
                rename(partialFile, file)
                DownloadStep.Done
            }
            // The other images could still be available
            is TransferResult.Rejected -> DownloadStep.Done
            else -> result.toStep()
        }
    }

    private suspend fun downloadConverted(
        download: DownloadDto,
        quality: DownloadQuality,
        session: DownloadSession,
        onProgress: () -> Unit,
    ): DownloadStep {
        val partialFile = File(download.path!!)
        val file = File(download.path!!.removeSuffix(PARTIAL_DOWNLOAD_SUFFIX))
        if (!storage.isAvailable(partialFile)) {
            return if (download.attempts + 1 < MAX_DOWNLOAD_ATTEMPTS) DownloadStep.TryLater
            else DownloadStep.Failed(DownloadError.STORAGE_UNAVAILABLE)
        }
        notifications.showProgress(download, download.downloadedBytes, download.totalBytes)

        val piecesFile = piecesFileOf(partialFile.path)
        val server = ConversionClient(session, client)
        // The process could have been killed before or after renaming the file
        val stored = PieceList.read(piecesFile)?.takeIf { it.isComplete }
        val completeFile =
            listOf(file, partialFile).find { stored != null && it.length() == stored.bytes }
        if (completeFile == null) {
            val step =
                try {
                    val conversion =
                        server.request(
                            itemId = download.itemId,
                            sourceId = download.sourceId,
                            quality = quality,
                            language = session.audioLanguage,
                        ) ?: return DownloadStep.Failed(DownloadError.CONVERSION_FAILED)
                    val speed = speeds.measure(download.serverId, quality, conversion.isLarge)
                    val result =
                        ConversionDownloader(server).download(
                            conversion = conversion,
                            videoFile = partialFile,
                            position = download.validator,
                            estimatedBytes = quality.maxBytes(conversion.runtimeMicros * 10),
                        ) { progress ->
                            if (progress.downloadedBytes > download.downloadedBytes) onProgress()
                            speed.update(progress.availableMicros / 1_000_000.0)
                            saveProgress(
                                download,
                                TransferPosition(
                                    downloadedBytes = progress.downloadedBytes,
                                    totalBytes = progress.totalBytes,
                                    validator = progress.validator,
                                ),
                            )
                            notifications.showProgress(
                                download,
                                progress.downloadedBytes,
                                progress.totalBytes,
                            )
                        }
                    result.toStep(download)
                } catch (e: CancellationException) {
                    // The server would continue for a while otherwise, it is not needed for now
                    if (isStoppedByUser(download)) endConversion(server, piecesFile)
                    throw e
                }
            if (step != DownloadStep.Done) return step
        }
        if (completeFile != file) rename(partialFile, file)

        database.finishFileDownload(download, file.path)
        endConversion(server, piecesFile)
        notifications.cancelProgress()
        notifications.showFinished(download)
        return DownloadStep.Done
    }

    private fun ConversionResult.toStep(download: DownloadDto): DownloadStep =
        when (this) {
            is ConversionResult.Completed -> DownloadStep.Done
            is ConversionResult.Unusable -> DownloadStep.Failed(DownloadError.CONVERSION_FAILED)
            is ConversionResult.Interrupted -> {
                val step = result.toStep()
                val isAllowed = (result as? TransferResult.Rejected)?.code !in listOf(401, 403)
                when {
                    step != DownloadStep.TryLater && result !is TransferResult.Rejected -> step
                    !isAllowed -> step
                    // The server can forget a conversion, so the piece is not gone forever
                    download.attempts + 1 < MAX_DOWNLOAD_ATTEMPTS -> DownloadStep.TryLater
                    else -> DownloadStep.Failed(DownloadError.CONVERSION_FAILED)
                }
            }
        }

    /** Blocks on purpose, the download is being cancelled. */
    private fun isStoppedByUser(download: DownloadDto): Boolean = runBlocking {
        database.getDownload(download.id)?.let { it.state == DownloadState.PAUSED } ?: true
    }

    /** Nobody has to wait for this, and it doesn't matter if it fails. */
    private fun endConversion(server: ConversionClient, piecesFile: File) {
        val sessionId = PieceList.read(piecesFile)?.sessionId ?: return
        backgroundScope.launch { server.end(sessionId) }
    }

    private suspend fun downloadFile(
        download: DownloadDto,
        session: DownloadSession,
        onProgress: () -> Unit,
        downloader: ResumableFileDownloader = this.downloader,
        toStep: (TransferResult) -> DownloadStep = TransferResult::toStep,
    ): DownloadStep {
        val partialFile = File(download.path!!)
        val file = File(download.path!!.removeSuffix(PARTIAL_DOWNLOAD_SUFFIX))
        val isVideo = download.type == DownloadType.VIDEO

        // It can take a while before an SD card is available after the device is started
        if (!storage.isAvailable(partialFile)) {
            return if (download.attempts + 1 < MAX_DOWNLOAD_ATTEMPTS) DownloadStep.TryLater
            else DownloadStep.Failed(DownloadError.STORAGE_UNAVAILABLE)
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
                    download.url ?: return DownloadStep.Failed(DownloadError.UNKNOWN),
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
                        onProgress = { onProgress() },
                    )
                if (indexResult != TransferResult.Completed) return indexResult.toStep()
            }

            val speed =
                if (isVideo) speeds.measure(download.serverId, DownloadQuality.ORIGINAL) else null
            val result =
                downloader.download(url = url, file = partialFile, position = startPosition) {
                    position ->
                    if (position.downloadedBytes > download.downloadedBytes) onProgress()
                    speed?.update(position.downloadedBytes.toDouble())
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
            if (result != TransferResult.Completed) return toStep(result)
            rename(partialFile, file)
        }

        // Before the download is removed from the database, otherwise it could be left behind
        if (isVideo) MediaIndexDownloader.delete(indexFile)
        database.finishFileDownload(download, file.path)
        if (isVideo) {
            notifications.cancelProgress()
            notifications.showFinished(download)
        }
        return DownloadStep.Done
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

    private suspend fun downloadTrickplay(
        download: DownloadDto,
        session: DownloadSession,
        onProgress: () -> Unit,
    ): DownloadStep {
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
            val directory = storage.trickplayDirectory(download.itemId, download.sourceId)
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
                onProgress()
            }

            database.insertTrickplayInfo(
                trickplayInfo.toFindroidTrickplayInfoDto(download.sourceId),
            )
        }

        database.deleteDownload(download.id)
        return DownloadStep.Done
    }

    private fun rename(from: File, to: File) {
        if (!from.renameTo(to)) throw IOException("Failed to rename ${from.name}")
    }

    private companion object {
        val backgroundScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val client by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
        }

        /**
         * The server continues when nobody waits any longer, so the next try finds more of its
         * work.
         */
        val subtitleDownloader by lazy {
            ResumableFileDownloader(
                client
                    .newBuilder()
                    .readTimeout(3, TimeUnit.MINUTES)
                    // Is only called when there is a connection
                    .addNetworkInterceptor { chain ->
                        try {
                            chain.proceed(chain.request())
                        } catch (e: SocketTimeoutException) {
                            throw NoAnswerException(e)
                        }
                    }
                    .build(),
            )
        }
    }
}

/** The server was reached, but it needs more time. This type is not repeated by OkHttp. */
private class NoAnswerException(cause: IOException) : InterruptedIOException() {
    init {
        initCause(cause)
    }
}
