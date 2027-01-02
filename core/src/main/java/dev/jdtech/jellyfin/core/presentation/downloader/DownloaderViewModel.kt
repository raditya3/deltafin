package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.DownloadManager
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.download.DownloadEstimates
import dev.jdtech.jellyfin.download.DownloadPlan
import dev.jdtech.jellyfin.download.DownloadPlanner
import dev.jdtech.jellyfin.download.DownloadSpeeds
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.utils.DownloadProgress
import dev.jdtech.jellyfin.utils.DownloadRequest
import dev.jdtech.jellyfin.utils.Downloader
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class DownloaderViewModel
@Inject
constructor(
    private val downloader: Downloader,
    private val planner: DownloadPlanner,
    private val speeds: DownloadSpeeds,
) : ViewModel() {
    private val _state = MutableStateFlow(DownloaderState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<DownloaderEvent>()
    val events = eventsChannel.receiveAsFlow()

    private var observedSourceId: String? = null
    private var observeJob: Job? = null
    private var item: FindroidItem? = null
    private var storageIndex = 0
    private var estimates = DownloadEstimates()

    init {
        viewModelScope.launch {
            speeds.observe().collect { estimates ->
                this@DownloaderViewModel.estimates = estimates
                _state.update { it.withEstimates() }
            }
        }
    }

    private fun show(state: DownloaderState) {
        _state.value = state.withEstimates()
    }

    private fun DownloaderState.withEstimates(): DownloaderState {
        val item = item ?: return this
        return copy(
            estimatedMillis =
                plan?.let { estimates.millis(item, it) }?.let { (it * (1 - progress)).toLong() },
            alternativeMillis = alternative?.let { estimates.millis(item, it) },
        )
    }

    fun update(item: FindroidItem) {
        this.item = item
        showPlan()
        viewModelScope.launch {
            planner.loadPermission()
            showPlan()
        }
        val source = item.sources.firstOrNull { it.isPartialDownload } ?: return
        observeDownload(source.id)
    }

    /** As long as nothing is downloaded, this is what the next download would be. */
    private fun showPlan() {
        val item = item ?: return
        if (observedSourceId != null) return
        val plan = planner.plan(item)
        _state.update {
            it.copy(
                    plan = plan,
                    alternative = plan?.let { planner.findAlternative(item, it) },
                    remainingMillis = null,
                )
                .withEstimates()
        }
    }

    private fun switchQuality(item: FindroidItem) {
        val state = _state.value
        val alternative = state.alternative ?: return
        val isFailed = state.status == DownloadManager.STATUS_FAILED
        // The user still wants smaller files if that is only impossible for this one
        if (!isFailed || state.plan?.isConverted != true) planner.remember(item, alternative)

        val sourceId = observedSourceId
        if (sourceId == null) {
            showPlan()
            // There was not enough storage for the other one
            if (isFailed) download(item, storageIndex)
            return
        }
        stopObserving()
        viewModelScope.launch {
            show(
                DownloaderState(status = DownloadManager.STATUS_PENDING, plan = alternative),
            )
            val errorText = downloader.replaceDownload(sourceId, DownloadRequest(item, alternative))
            if (errorText == null) {
                observeDownload(alternative.sourceId)
            } else {
                _state.emit(state.copy(errorText = errorText))
                observeDownload(sourceId, skipFirst = true)
            }
        }
    }

    private fun download(item: FindroidItem, storageIndex: Int = 0) {
        this.storageIndex = storageIndex
        // A failed download is continued in the quality in which it was started
        val current = _state.value.plan?.takeIf { it.sourceId == observedSourceId }
        val request =
            (current ?: planner.plan(item))?.let { DownloadRequest(item, it) }
                ?: DownloadRequest(item, observedSourceId ?: item.sources.first().id)
        viewModelScope.launch {
            _state.emit(
                _state.value.copy(status = DownloadManager.STATUS_PENDING, errorText = null),
            )
            val errorText = downloader.downloadItems(listOf(request), storageIndex)
            if (errorText == null) {
                observeDownload(request.sourceId)
            } else {
                stopObserving()
                _state.emit(
                    DownloaderState(status = DownloadManager.STATUS_FAILED, errorText = errorText),
                )
                showPlan()
            }
        }
    }

    private fun cancelDownload(item: FindroidItem) {
        val sourceId = observedSourceId
        stopObserving()
        viewModelScope.launch {
            // There is nothing to cancel when the download could not be added to the queue
            sourceId?.let { downloader.cancelDownload(item = item, sourceId = it) }

            // Emit empty DownloadState
            _state.emit(DownloaderState())
            showPlan()
        }
    }

    private fun pauseDownload() {
        val sourceId = observedSourceId ?: return
        viewModelScope.launch { downloader.pauseDownload(sourceId) }
    }

    private fun resumeDownload() {
        val sourceId = observedSourceId ?: return
        viewModelScope.launch { downloader.resumeDownload(sourceId) }
    }

    private fun deleteDownload(item: FindroidItem) {
        viewModelScope.launch {
            downloader.deleteItem(
                item = item,
                source = item.sources.first { it.type == FindroidSourceType.LOCAL },
            )
            eventsChannel.send(DownloaderEvent.Deleted)
        }
    }

    /** @param skipFirst Keeps what is shown until something changes. */
    private fun observeDownload(sourceId: String, skipFirst: Boolean = false) {
        if (observedSourceId == sourceId && observeJob?.isActive == true) return
        stopObserving()
        observedSourceId = sourceId
        val remainingTime = RemainingTime(SystemClock::elapsedRealtime)
        observeJob = viewModelScope.launch {
            downloader
                .observeDownload(sourceId)
                .transformWhile {
                    emit(it)
                    it.status != DownloadManager.STATUS_SUCCESSFUL
                }
                .drop(if (skipFirst) 1 else 0)
                .collect { download ->
                    val plan = download.toPlan(sourceId)
                    show(
                        DownloaderState(
                            status = download.status,
                            progress = download.progress,
                            errorText = download.errorText,
                            waitText =
                                download.waitText
                                    ?: UiText.StringResource(CoreR.string.download_wait_server)
                                        .takeIf { download.isPreparedByServer },
                            canStartNow = download.canStartNow,
                            canPause = download.canPause,
                            canResume = download.canResume,
                            plan = plan,
                            alternative =
                                item?.let { item ->
                                    plan?.let {
                                        planner.findAlternative(
                                            item = item,
                                            current = it,
                                            downloadedBytes =
                                                (download.fraction * it.bytes).toLong(),
                                            isFailed =
                                                download.status == DownloadManager.STATUS_FAILED,
                                        )
                                    }
                                },
                            remainingMillis =
                                remainingTime.update(
                                    download.fraction.takeIf { download.hasKnownSpeed(sourceId) },
                                ),
                        ),
                    )
                }
            observedSourceId = null
            eventsChannel.send(DownloaderEvent.Successful)
        }
    }

    private fun getRuntimeTicks(sourceId: String): Long {
        val item = item ?: return 0
        val sources = item.sources.filter { it.id == sourceId }
        return sources.maxOfOrNull { it.runtimeTicks }?.takeIf { it > 0 } ?: item.runtimeTicks
    }

    private val DownloadProgress.fraction: Double
        get() = if (totalBytes > 0) downloadedBytes.toDouble() / totalBytes else 0.0

    private val DownloadProgress.isConverted: Boolean
        get() = quality != null && quality != DownloadQuality.ORIGINAL

    private val DownloadProgress.isPreparedByServer: Boolean
        get() = isConverted && status == DownloadManager.STATUS_RUNNING && downloadedBytes == 0L

    /** The size of a smaller video is only estimated after its first minute. */
    private fun DownloadProgress.hasKnownSpeed(sourceId: String): Boolean {
        if (status != DownloadManager.STATUS_RUNNING || totalBytes <= 0) return false
        return !isConverted ||
            fraction * getRuntimeTicks(sourceId) > 60 * DownloadQuality.TICKS_PER_SECOND
    }

    private fun DownloadProgress.toPlan(sourceId: String): DownloadPlan? {
        val quality = quality ?: return null
        val item = item
        val bytes =
            when {
                // The estimate changes all the time, the limit doesn't
                isConverted -> quality.maxBytes(getRuntimeTicks(sourceId))
                totalBytes > 0 -> totalBytes
                else -> item?.sources?.find { it.id == sourceId }?.size ?: 0
            }
        return DownloadPlan(sourceId, quality, bytes)
    }

    private fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
        observedSourceId = null
    }

    fun onAction(action: DownloaderAction) {
        when (action) {
            is DownloaderAction.Download -> download(action.item, action.storageIndex)
            is DownloaderAction.SwitchQuality -> switchQuality(action.item)
            is DownloaderAction.DeleteDownload -> deleteDownload(action.item)
            is DownloaderAction.CancelDownload -> cancelDownload(action.item)
            is DownloaderAction.PauseDownload -> pauseDownload()
            is DownloaderAction.ResumeDownload -> resumeDownload()
            is DownloaderAction.StartNow -> downloader.startNow()
        }
    }
}
