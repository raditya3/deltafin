package dev.jdtech.jellyfin.core.presentation.downloader

import android.app.DownloadManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.utils.Downloader
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch

@HiltViewModel
class DownloaderViewModel @Inject constructor(private val downloader: Downloader) : ViewModel() {
    private val _state = MutableStateFlow(DownloaderState())
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<DownloaderEvent>()
    val events = eventsChannel.receiveAsFlow()

    private var observedSourceId: String? = null
    private var observeJob: Job? = null

    fun update(item: FindroidItem) {
        val source = item.sources.firstOrNull { it.isPartialDownload } ?: return
        observeDownload(source.id)
    }

    private fun download(item: FindroidItem, storageIndex: Int = 0) {
        val sourceId = observedSourceId ?: item.sources.first().id
        viewModelScope.launch {
            _state.emit(
                _state.value.copy(status = DownloadManager.STATUS_PENDING, errorText = null),
            )
            val errorText =
                downloader.downloadItem(
                    item = item,
                    sourceId = sourceId,
                    storageIndex = storageIndex,
                )
            if (errorText == null) {
                observeDownload(sourceId)
            } else {
                stopObserving()
                _state.emit(
                    DownloaderState(status = DownloadManager.STATUS_FAILED, errorText = errorText),
                )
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

    private fun observeDownload(sourceId: String) {
        if (observedSourceId == sourceId && observeJob?.isActive == true) return
        stopObserving()
        observedSourceId = sourceId
        observeJob = viewModelScope.launch {
            downloader
                .observeDownload(sourceId)
                .transformWhile {
                    emit(it)
                    it.status != DownloadManager.STATUS_SUCCESSFUL
                }
                .collect { download ->
                    _state.emit(
                        DownloaderState(
                            status = download.status,
                            progress = download.progress,
                            errorText = download.errorText,
                            waitText = download.waitText,
                            canStartNow = download.canStartNow,
                            canPause = download.canPause,
                            canResume = download.canResume,
                        ),
                    )
                }
            observedSourceId = null
            eventsChannel.send(DownloaderEvent.Successful)
        }
    }

    private fun stopObserving() {
        observeJob?.cancel()
        observeJob = null
        observedSourceId = null
    }

    fun onAction(action: DownloaderAction) {
        when (action) {
            is DownloaderAction.Download -> download(action.item, action.storageIndex)
            is DownloaderAction.DeleteDownload -> deleteDownload(action.item)
            is DownloaderAction.CancelDownload -> cancelDownload(action.item)
            is DownloaderAction.PauseDownload -> pauseDownload()
            is DownloaderAction.ResumeDownload -> resumeDownload()
            is DownloaderAction.StartNow -> downloader.startNow()
        }
    }
}
