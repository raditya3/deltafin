package dev.jdtech.jellyfin.utils

import android.app.DownloadManager
import android.content.Context
import android.os.Environment
import android.os.StatFs
import android.text.format.Formatter
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.download.DownloadGate
import dev.jdtech.jellyfin.download.DownloadNotifications
import dev.jdtech.jellyfin.download.DownloadScheduler
import dev.jdtech.jellyfin.download.DownloadWaitReason
import dev.jdtech.jellyfin.download.MediaIndexDownloader
import dev.jdtech.jellyfin.download.NetworkMonitor
import dev.jdtech.jellyfin.download.NetworkStatus
import dev.jdtech.jellyfin.download.RESERVED_STORAGE_BYTES
import dev.jdtech.jellyfin.download.messageRes
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadState
import dev.jdtech.jellyfin.models.DownloadType
import dev.jdtech.jellyfin.models.FindroidEpisode
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidMovie
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSources
import dev.jdtech.jellyfin.models.PARTIAL_DOWNLOAD_SUFFIX
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.models.indexFileOf
import dev.jdtech.jellyfin.models.toFindroidEpisodeDto
import dev.jdtech.jellyfin.models.toFindroidMovieDto
import dev.jdtech.jellyfin.models.toFindroidSource
import dev.jdtech.jellyfin.models.toFindroidSourceDto
import dev.jdtech.jellyfin.models.toFindroidUserDataDto
import dev.jdtech.jellyfin.models.toPlaceholderSeasonDto
import dev.jdtech.jellyfin.models.toPlaceholderShowDto
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext
import timber.log.Timber

class DownloaderImpl(
    private val context: Context,
    private val database: ServerDatabaseDao,
    private val jellyfinRepository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val scheduler: DownloadScheduler,
    private val gate: DownloadGate,
    private val networkMonitor: NetworkMonitor,
    private val notifications: DownloadNotifications,
) : Downloader {
    /** Only used for downloads which were started by older versions of the app. */
    private val downloadManager = context.getSystemService(DownloadManager::class.java)

    // Only stores what is already known, everything that needs a connection is done by the worker.
    // That way it does not matter if the connection is lost or if the user leaves the screen.
    override suspend fun downloadItem(
        item: FindroidItem,
        sourceId: String,
        storageIndex: Int,
    ): UiText? =
        withContext(NonCancellable + Dispatchers.IO) {
            try {
                if (database.getDownloadsBySourceId(sourceId).isNotEmpty()) {
                    database.requeueFailedDownloads(sourceId)
                    notifications.cancelResult(sourceId)
                } else {
                    val error = queueItem(item, sourceId, storageIndex)
                    if (error != null) return@withContext error
                }
                scheduler.start()
                null
            } catch (e: Exception) {
                Timber.e(e)
                e.message?.let { UiText.DynamicString(it) }
                    ?: UiText.StringResource(CoreR.string.unknown_error)
            }
        }

    override suspend fun pauseDownload(sourceId: String) =
        withContext(NonCancellable + Dispatchers.IO) {
            database.pauseDownloads(sourceId)
            gate.stop(sourceId)
            // Parts could have been added or changed until the download was stopped
            database.pauseDownloads(sourceId)
        }

    override suspend fun resumeDownload(sourceId: String) =
        withContext(NonCancellable + Dispatchers.IO) {
            database.resumeDownloads(sourceId)
            scheduler.start()
        }

    override fun startNow() {
        scheduler.startNow()
    }

    private suspend fun queueItem(
        item: FindroidItem,
        sourceId: String,
        storageIndex: Int,
    ): UiText? {
        val existingPath = database.getSource(sourceId)?.path
        if (existingPath != null && !existingPath.endsWith(PARTIAL_DOWNLOAD_SUFFIX)) {
            // Already downloaded
            return null
        }

        val source = item.sources.first { it.id == sourceId }
        val storageLocation = context.getExternalFilesDirs(null).getOrNull(storageIndex)
        if (
            storageLocation == null ||
                Environment.getExternalStorageState(storageLocation) != Environment.MEDIA_MOUNTED
        ) {
            return UiText.StringResource(CoreR.string.storage_unavailable)
        }
        val stats = StatFs(storageLocation.path)
        val neededBytes = source.size + RESERVED_STORAGE_BYTES
        if (stats.availableBytes < neededBytes) {
            return UiText.StringResource(
                CoreR.string.not_enough_storage,
                Formatter.formatFileSize(context, neededBytes),
                Formatter.formatFileSize(context, stats.availableBytes),
            )
        }

        removeLegacyDownload(sourceId)

        val serverId =
            appPreferences.getValue(appPreferences.currentServer)
                ?: return UiText.StringResource(CoreR.string.unknown_error)
        val userId = jellyfinRepository.getUserId()
        val path =
            File(storageLocation, "downloads/${item.id}.${source.id}$PARTIAL_DOWNLOAD_SUFFIX").path

        when (item) {
            is FindroidMovie -> database.insertMovie(item.toFindroidMovieDto(serverId))
            is FindroidEpisode -> {
                // Completed by the worker, these are ignored when they already exist
                database.insertShow(item.toPlaceholderShowDto(serverId))
                database.insertSeason(item.toPlaceholderSeasonDto())
                database.insertEpisode(item.toFindroidEpisodeDto(serverId))
            }
            else -> return UiText.StringResource(CoreR.string.unknown_error)
        }

        val types = buildList {
            add(DownloadType.METADATA)
            add(DownloadType.IMAGES)
            add(DownloadType.VIDEO)
            if ((item as? FindroidSources)?.trickplayInfo?.get(sourceId) != null) {
                add(DownloadType.TRICKPLAY)
            }
        }
        val queuedAt = System.currentTimeMillis()
        database.insertDownloads(
            source = source.toFindroidSourceDto(item.id, path),
            userData = item.toFindroidUserDataDto(userId),
            downloads =
                types.map { type ->
                    DownloadDto(
                        sourceId = sourceId,
                        itemId = item.id,
                        serverId = serverId,
                        userId = userId,
                        type = type,
                        path =
                            path.takeIf {
                                type == DownloadType.METADATA || type == DownloadType.VIDEO
                            },
                        queuedAt = queuedAt,
                    )
                },
        )
        return null
    }

    /** A failed download of an older version of the app has to start over. */
    private suspend fun removeLegacyDownload(sourceId: String) {
        val source = database.getSource(sourceId) ?: return
        if (!source.path.endsWith(PARTIAL_DOWNLOAD_SUFFIX)) return
        for (mediaStream in database.getMediaStreamsBySourceId(sourceId)) {
            mediaStream.downloadId?.let { downloadManager.remove(it) }
            File(mediaStream.path).delete()
        }
        database.deleteMediaStreamsBySourceId(sourceId)
        source.downloadId?.let { downloadManager.remove(it) }
        File(source.path).delete()
        MediaIndexDownloader.delete(indexFileOf(source.path))
    }

    override suspend fun cancelDownload(item: FindroidItem, sourceId: String) {
        val source =
            withContext(Dispatchers.IO) { database.getSource(sourceId)?.toFindroidSource(database) }
                ?: return
        deleteItem(item, source)
    }

    override suspend fun deleteItem(item: FindroidItem, source: FindroidSource) =
        withContext(NonCancellable + Dispatchers.IO) { deleteFiles(item, source) }

    private suspend fun deleteFiles(item: FindroidItem, source: FindroidSource) {
        database.deleteDownloadsBySourceId(source.id)
        gate.stop(source.id)
        notifications.cancelResult(source.id)

        // The download could have been finished since the source was loaded
        val path = database.getSource(source.id)?.path ?: source.path
        if (source.downloadId != null && path.endsWith(PARTIAL_DOWNLOAD_SUFFIX)) {
            downloadManager.remove(source.downloadId!!)
        }

        when (item) {
            is FindroidMovie -> {
                database.deleteMovie(item.id)
            }
            is FindroidEpisode -> {
                database.deleteEpisode(item.id)
                val remainingEpisodes = database.getEpisodesBySeasonId(item.seasonId)
                if (remainingEpisodes.isEmpty()) {
                    database.deleteSeason(item.seasonId)
                    database.deleteUserData(item.seasonId)
                    File(context.filesDir, "trickplay/${item.seasonId}").deleteRecursively()
                    File(context.filesDir, "images/${item.seasonId}").deleteRecursively()
                    val remainingSeasons = database.getSeasonsByShowId(item.seriesId)
                    if (remainingSeasons.isEmpty()) {
                        database.deleteShow(item.seriesId)
                        database.deleteUserData(item.seriesId)
                        File(context.filesDir, "trickplay/${item.seriesId}").deleteRecursively()
                        File(context.filesDir, "images/${item.seriesId}").deleteRecursively()
                    }
                }
            }
        }

        database.deleteSource(source.id)
        File(path).delete()
        MediaIndexDownloader.delete(indexFileOf(path))

        val mediaStreams = database.getMediaStreamsBySourceId(source.id)
        for (mediaStream in mediaStreams) {
            File(mediaStream.path).delete()
        }
        database.deleteMediaStreamsBySourceId(source.id)

        database.deleteUserData(item.id)

        File(context.filesDir, "trickplay/${item.id}").deleteRecursively()
        File(context.filesDir, "images/${item.id}").deleteRecursively()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeDownload(sourceId: String): Flow<DownloadProgress> =
        combine(
                database.observeVideoDownload(sourceId),
                networkMonitor.status,
                scheduler.isWaitingForBattery,
            ) { download, network, isBatteryLow ->
                download?.toDownloadProgress(network, isBatteryLow)
            }
            .distinctUntilChanged()
            .transformLatest { progress ->
                if (progress != null) {
                    emit(progress)
                    return@transformLatest
                }
                val source = database.getSource(sourceId)
                when {
                    source == null -> emit(DownloadProgress())
                    !source.path.endsWith(PARTIAL_DOWNLOAD_SUFFIX) ->
                        emit(DownloadProgress(DownloadManager.STATUS_SUCCESSFUL, 1f))
                    source.downloadId != null ->
                        emitAll(observeLegacyDownload(sourceId, source.downloadId!!))
                    else -> emit(DownloadProgress(DownloadManager.STATUS_FAILED))
                }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    private fun DownloadDto.toDownloadProgress(
        network: NetworkStatus,
        isBatteryLow: Boolean,
    ): DownloadProgress {
        val waitReason =
            DownloadWaitReason.of(state, network, scheduler.requiredNetworkType, isBatteryLow)
        return DownloadProgress(
            waitText = waitReason?.toUiText(),
            canStartNow = waitReason == DownloadWaitReason.BATTERY,
            canPause = state != DownloadState.PAUSED && state != DownloadState.FAILED,
            canResume = state == DownloadState.PAUSED,
            status =
                when (state) {
                    DownloadState.QUEUED ->
                        if (waitReason != null) DownloadManager.STATUS_PAUSED
                        else DownloadManager.STATUS_PENDING
                    DownloadState.RUNNING -> DownloadManager.STATUS_RUNNING
                    DownloadState.WAITING,
                    DownloadState.PAUSED -> DownloadManager.STATUS_PAUSED
                    DownloadState.FAILED -> DownloadManager.STATUS_FAILED
                },
            progress =
                if (totalBytes > 0) downloadedBytes.toDouble().div(totalBytes).toFloat() else 0f,
            errorText = error?.let { UiText.StringResource(it.messageRes) },
        )
    }

    private fun DownloadWaitReason.toUiText(): UiText =
        when (this) {
            DownloadWaitReason.NETWORK -> UiText.StringResource(CoreR.string.download_wait_network)
            DownloadWaitReason.WIFI -> UiText.StringResource(CoreR.string.download_wait_wifi)
            DownloadWaitReason.BATTERY -> {
                val rule = scheduler.batteryRule
                if (rule.allowOnBattery) {
                    UiText.StringResource(CoreR.string.download_wait_battery, rule.minLevel)
                } else {
                    UiText.StringResource(CoreR.string.download_wait_charger)
                }
            }
            DownloadWaitReason.RETRY -> UiText.StringResource(CoreR.string.download_wait_retry)
        }

    private fun observeLegacyDownload(sourceId: String, downloadId: Long) = flow {
        while (true) {
            val path = database.getSource(sourceId)?.path
            if (path == null) {
                emit(DownloadProgress())
                return@flow
            }
            if (!path.endsWith(PARTIAL_DOWNLOAD_SUFFIX)) {
                emit(DownloadProgress(DownloadManager.STATUS_SUCCESSFUL, 1f))
                return@flow
            }
            emit(getLegacyProgress(downloadId))
            delay(1000L)
        }
    }

    private fun getLegacyProgress(downloadId: Long): DownloadProgress {
        val query = DownloadManager.Query().setFilterById(downloadId)
        downloadManager.query(query).use { cursor ->
            if (!cursor.moveToFirst()) return DownloadProgress(DownloadManager.STATUS_FAILED)
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val totalBytes =
                cursor.getLong(
                    cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES),
                )
            val downloadedBytes =
                cursor.getLong(
                    cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR),
                )
            return DownloadProgress(
                // The file still has to be renamed by the DownloadReceiver
                status =
                    if (status == DownloadManager.STATUS_SUCCESSFUL) DownloadManager.STATUS_RUNNING
                    else status,
                progress =
                    if (totalBytes > 0) downloadedBytes.toDouble().div(totalBytes).toFloat()
                    else 0f,
            )
        }
    }
}
