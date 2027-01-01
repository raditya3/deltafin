package dev.jdtech.jellyfin.download

import android.net.Uri
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.images.downloadedImageUrl
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadError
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
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlin.math.ceil
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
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
            DownloadType.SUBTITLE,
            DownloadType.VIDEO -> downloadFile(download, session, onProgress)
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
        return DownloadStep.Done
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

    private suspend fun downloadFile(
        download: DownloadDto,
        session: DownloadSession,
        onProgress: () -> Unit,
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

            val result =
                downloader.download(url = url, file = partialFile, position = startPosition) {
                    position ->
                    if (position.downloadedBytes > download.downloadedBytes) onProgress()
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
        val client by lazy {
            OkHttpClient.Builder()
                .connectTimeout(30, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()
        }
    }
}
