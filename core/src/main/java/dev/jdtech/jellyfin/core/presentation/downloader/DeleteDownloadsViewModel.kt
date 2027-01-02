package dev.jdtech.jellyfin.core.presentation.downloader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.download.StoredDownloads
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Deletes the downloads of a movie, show or season, after the user has confirmed it. */
@HiltViewModel
class DeleteDownloadsViewModel @Inject constructor(private val storedDownloads: StoredDownloads) :
    ViewModel() {
    private val _state = MutableStateFlow<DeleteDownloadsState?>(null)

    /** Null as long as nothing is open. */
    val state = _state.asStateFlow()

    private val eventsChannel = Channel<DownloadsDeleted>(Channel.BUFFERED)
    val events = eventsChannel.receiveAsFlow()

    fun onAction(action: DeleteDownloadsAction) {
        when (action) {
            is DeleteDownloadsAction.Open -> open(action)
            is DeleteDownloadsAction.Close -> _state.value = null
            is DeleteDownloadsAction.Select ->
                select { state ->
                    if (action.isSelected) state.selectedIds + action.sourceId
                    else state.selectedIds - action.sourceId
                }
            is DeleteDownloadsAction.SelectAll ->
                select { state ->
                    if (action.isSelected) state.downloads.mapTo(mutableSetOf()) { it.sourceId }
                    else emptySet()
                }
            is DeleteDownloadsAction.SelectWatched ->
                select { state ->
                    state.downloads.filter { it.isWatched }.mapTo(mutableSetOf()) { it.sourceId }
                }
            is DeleteDownloadsAction.Delete -> delete()
        }
    }

    private fun select(getIds: (DeleteDownloadsState) -> Set<String>) {
        _state.update { state ->
            if (state == null || state.isDeleting) state
            else state.copy(selectedIds = getIds(state))
        }
    }

    private fun open(action: DeleteDownloadsAction.Open) {
        viewModelScope.launch {
            val downloads = storedDownloads.load(action.itemId)
            if (downloads.isEmpty()) {
                // Deleted somewhere else, so the screen is out of date
                eventsChannel.send(DownloadsDeleted(isEverything = true))
            } else {
                _state.value = DeleteDownloadsState(action.title, downloads)
            }
        }
    }

    private fun delete() {
        val state = _state.value ?: return
        if (state.isDeleting || state.selected.isEmpty()) return
        _state.value = state.copy(isDeleting = true)
        viewModelScope.launch {
            storedDownloads.delete(state.selected)
            _state.value = null
            eventsChannel.send(DownloadsDeleted(isEverything = state.isEverythingSelected))
        }
    }
}
