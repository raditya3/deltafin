package dev.jdtech.jellyfin.utils

import android.app.DownloadManager
import android.content.Context
import android.text.format.Formatter
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.download.ConversionDownloader
import dev.jdtech.jellyfin.download.DownloadConditions
import dev.jdtech.jellyfin.download.DownloadGate
import dev.jdtech.jellyfin.download.DownloadNotifications
import dev.jdtech.jellyfin.download.DownloadScheduler
import dev.jdtech.jellyfin.download.DownloadStorage
import dev.jdtech.jellyfin.download.DownloadWaitReason
import dev.jdtech.jellyfin.download.MediaIndexDownloader
import dev.jdtech.jellyfin.download.NetworkMonitor
import dev.jdtech.jellyfin.download.NetworkStatus
import dev.jdtech.jellyfin.download.RESERVED_STORAGE_BYTES
import dev.jdtech.jellyfin.download.isSafeName
import dev.jdtech.jellyfin.download.messageRes
import dev.jdtech.jellyfin.models.DownloadDto
import dev.jdtech.jellyfin.models.DownloadQuality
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
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.withContext
import timber.log.Timber

@Singleton
class DownloaderImpl
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val database: ServerDatabaseDao,
    private val jellyfinRepository: JellyfinRepository,
    private val appPreferences: AppPreferences,
    private val storage: DownloadStorage,
    private val scheduler: DownloadScheduler,
    private val conditions: DownloadConditions,
    private val gate: DownloadGate,
    private val networkMonitor: NetworkMonitor,
    private val notifications: DownloadNotifications,
) : Downloader {
    // Only stores what is already known, everything that needs a connection is done by the worker.
    // That way it does not matter if the connection is lost or if the user leaves the screen.
    override suspend fun downloadItem(
        item: FindroidItem,
        sourceId: String,
        storageIndex: Int,
    ): UiText? = downloadItems(listOf(DownloadRequest(item, sourceId)), storageIndex)

    override suspend fun downloadItems(
        requests: List<DownloadRequest>,
        storageIndex: Int,
    ): UiText? =
        withContext(NonCancellable + Dispatchers.IO) {
            // Different for every item, because it decides about the order
            val queuedAt = System.currentTimeMillis()
            var added = 0
            try {
                val error = requests.firstNotNullOfOrNull { request ->
                    queueOrRetry(request, storageIndex, queuedAt + added).also {
                        if (it == null) added++
                    }
                }
                if (added > 0) scheduler.start()
                error
            } catch (e: Exception) {
                Timber.e(e)
                if (added > 0) scheduler.start()
                e.message?.let { UiText.DynamicString(it) }
                    ?: UiText.StringResource(CoreR.string.unknown_error)
            }
        }

    private suspend fun queueOrRetry(
        request: DownloadRequest,
        storageIndex: Int,
        queuedAt: Long,
    ): UiText? {
        val sourceId = request.sourceId
        if (database.getDownloadsBySourceId(sourceId).isEmpty()) {
            return queueItem(request, storageIndex, queuedAt)
        }
        database.requeueFailedDownloads(sourceId)
        notifications.cancelResult(sourceId)
        return null
    }

    override suspend fun replaceDownload(sourceId: String, request: DownloadRequest): UiText? =
        withContext(NonCancellable + Dispatchers.IO) {
            val source =
                database.getSource(sourceId)
                    ?: return@withContext downloadItems(listOf(request), storageIndex = 0)
            val queuedAt = database.getDownloadsBySourceId(sourceId).minOfOrNull { it.queuedAt }
            val volume = storage.getVolumes().find { File(source.path).startsWith(it.value) }
            val neededBytes = request.bytes + RESERVED_STORAGE_BYTES - File(source.path).length()
            if (volume == null) {
                return@withContext UiText.StringResource(CoreR.string.storage_unavailable)
            }
            // Checked before the current download is lost
            checkStorage(volume.value, neededBytes)?.let {
                return@withContext it
            }
            deleteFiles(request.item, source.toFindroidSource(database))
            try {
                queueItem(request, volume.index, queuedAt ?: System.currentTimeMillis()).also {
                    scheduler.start()
                }
            } catch (e: Exception) {
                Timber.e(e)
                UiText.StringResource(CoreR.string.unknown_error)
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

    private fun checkStorage(volume: File, neededBytes: Long): UiText? {
        val availableBytes = storage.getAvailableBytes(volume)
        if (availableBytes >= neededBytes) return null
        return UiText.StringResource(
            CoreR.string.not_enough_storage,
            Formatter.formatFileSize(context, neededBytes),
            Formatter.formatFileSize(context, availableBytes),
        )
    }

    private suspend fun queueItem(
        request: DownloadRequest,
        storageIndex: Int,
        queuedAt: Long,
    ): UiText? {
        val item = request.item
        val sourceId = request.sourceId
        val existingPath = database.getSource(sourceId)?.path
        if (existingPath != null && !existingPath.endsWith(PARTIAL_DOWNLOAD_SUFFIX)) {
            // Already downloaded
            return null
        }

        val source = item.sources.first { it.id == sourceId }
        if (!isSafeName(sourceId)) return UiText.StringResource(CoreR.string.unknown_error)
        val volume =
            storage.getVolume(storageIndex)
                ?: return UiText.StringResource(CoreR.string.storage_unavailable)
        checkStorage(volume, request.bytes + RESERVED_STORAGE_BYTES)?.let {
            return it
        }

        val serverId =
            appPreferences.getValue(appPreferences.currentServer)
                ?: return UiText.StringResource(CoreR.string.unknown_error)
        val userId = jellyfinRepository.getUserId()
        val path = storage.partialVideoFile(volume, item.id, sourceId).path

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
        database.insertDownloads(
            source = source.toFindroidSourceDto(item.id, path, request.quality),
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
                        totalBytes = if (type == DownloadType.METADATA) request.bytes else 0,
                        queuedAt = queuedAt,
                    )
                },
        )
        return null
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
                    storage.deleteItemFiles(item.seasonId)
                    val remainingSeasons = database.getSeasonsByShowId(item.seriesId)
                    if (remainingSeasons.isEmpty()) {
                        database.deleteShow(item.seriesId)
                        database.deleteUserData(item.seriesId)
                        storage.deleteItemFiles(item.seriesId)
                    }
                }
            }
        }

        database.deleteSource(source.id)
        File(path).delete()
        MediaIndexDownloader.delete(indexFileOf(path))
        ConversionDownloader.deleteFiles(path)

        val mediaStreams = database.getMediaStreamsBySourceId(source.id)
        for (mediaStream in mediaStreams) {
            File(mediaStream.path).delete()
        }
        database.deleteMediaStreamsBySourceId(source.id)

        // What was watched offline is still sent to the server later
        database.deleteSyncedUserData(item.id)

        storage.deleteItemFiles(item.id)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeDownload(sourceId: String): Flow<DownloadProgress> =
        combine(
                database.observeVideoDownload(sourceId),
                networkMonitor.status,
                conditions.isWaitingForBattery,
            ) { download, network, isBatteryLow ->
                download?.toDownloadProgress(
                    network = network,
                    isBatteryLow = isBatteryLow,
                    quality = database.getSource(sourceId)?.quality,
                )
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
                    else ->
                        emit(
                            DownloadProgress(
                                status = DownloadManager.STATUS_FAILED,
                                quality = source.quality,
                            ),
                        )
                }
            }
            .distinctUntilChanged()
            .flowOn(Dispatchers.IO)

    private fun DownloadDto.toDownloadProgress(
        network: NetworkStatus,
        isBatteryLow: Boolean,
        quality: DownloadQuality?,
    ): DownloadProgress {
        val waitReason =
            DownloadWaitReason.of(state, network, conditions.requiredNetworkType, isBatteryLow)
        return DownloadProgress(
            waitText = waitReason?.toUiText(),
            canStartNow = waitReason == DownloadWaitReason.BATTERY,
            canPause = state != DownloadState.PAUSED && state != DownloadState.FAILED,
            canResume = state == DownloadState.PAUSED,
            quality = quality,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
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
                val rule = conditions.batteryRule
                if (rule.allowOnBattery) {
                    UiText.StringResource(CoreR.string.download_wait_battery, rule.minLevel)
                } else {
                    UiText.StringResource(CoreR.string.download_wait_charger)
                }
            }
            DownloadWaitReason.RETRY -> UiText.StringResource(CoreR.string.download_wait_retry)
        }
}
