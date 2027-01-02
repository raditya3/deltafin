package dev.jdtech.jellyfin.core.presentation.downloader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.download.DownloadSpeeds
import dev.jdtech.jellyfin.download.EpisodeDownloads
import dev.jdtech.jellyfin.models.UiText
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** Downloads several episodes of a show or season at once. */
@HiltViewModel
class EpisodeDownloadViewModel
@Inject
constructor(
    private val episodeDownloads: EpisodeDownloads,
    private val speeds: DownloadSpeeds,
) : ViewModel() {
    private val _state = MutableStateFlow(EpisodeDownloadState())
    val state = _state.asStateFlow()

    private var observedId: UUID? = null
    private var observeJob: Job? = null
    private var loadJob: Job? = null
    private var opened: EpisodeDownloadAction.Open? = null

    /** @param parentId of the show or season that is shown */
    fun observe(parentId: UUID) {
        if (observedId == parentId) return
        observedId = parentId
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            episodeDownloads.observe(parentId).collect { progress ->
                _state.update { it.copy(progress = progress) }
            }
        }
    }

    fun onAction(action: EpisodeDownloadAction) {
        when (action) {
            is EpisodeDownloadAction.Open -> {
                opened = action
                load(action)
            }
            is EpisodeDownloadAction.Close -> {
                loadJob?.cancel()
                _state.update { it.copy(sheet = null) }
            }
            is EpisodeDownloadAction.Retry -> opened?.let(::load)
            is EpisodeDownloadAction.SelectWholeSeason ->
                updateSheet { it.copy(isWholeSeason = action.isWholeSeason, errorText = null) }
            is EpisodeDownloadAction.SelectSmaller ->
                updateSheet { it.copy(isSmaller = action.isSmaller, errorText = null) }
            is EpisodeDownloadAction.SelectStorage ->
                updateSheet { it.copy(storageIndex = action.storageIndex, errorText = null) }
            is EpisodeDownloadAction.Download -> download()
            is EpisodeDownloadAction.CancelAll -> {
                val parentId = observedId ?: return
                viewModelScope.launch { episodeDownloads.cancelAll(parentId) }
            }
        }
    }

    private fun load(action: EpisodeDownloadAction.Open) {
        loadJob?.cancel()
        _state.update { it.copy(sheet = EpisodeDownloadSheetState()) }
        loadJob = viewModelScope.launch {
            try {
                val choices = episodeDownloads.loadChoices(action.showId, action.seasonId)
                val volumes = episodeDownloads.getVolumes()
                val isWaitingForWifi = episodeDownloads.isWaitingForWifi()
                val estimates = speeds.observe().first()
                updateSheet {
                    it.copy(
                        choices = choices,
                        isSmaller = episodeDownloads.isSmallerPreferred,
                        volumes = volumes,
                        storageIndex = volumes.firstOrNull()?.index ?: 0,
                        isWaitingForWifi = isWaitingForWifi,
                        estimates = estimates,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e)
                updateSheet {
                    it.copy(
                        errorText =
                            UiText.StringResource(CoreR.string.episode_downloads_load_error),
                    )
                }
            }
        }
    }

    private fun download() {
        val sheet = _state.value.sheet ?: return
        if (sheet.isAdding || sheet.fitting.isEmpty()) return
        updateSheet { it.copy(isAdding = true, errorText = null) }
        if (sheet.canBeSmaller) episodeDownloads.isSmallerPreferred = sheet.isSmaller
        viewModelScope.launch {
            val errorText = episodeDownloads.download(sheet.fitting, sheet.storageIndex)
            _state.update { state ->
                state.copy(
                    sheet =
                        errorText?.let {
                            state.sheet?.copy(isAdding = false, errorText = errorText)
                        },
                )
            }
        }
    }

    private fun updateSheet(change: (EpisodeDownloadSheetState) -> EpisodeDownloadSheetState) {
        _state.update { state -> state.copy(sheet = state.sheet?.let(change)) }
    }
}
