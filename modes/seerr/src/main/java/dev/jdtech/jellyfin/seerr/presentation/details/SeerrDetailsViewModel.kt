package dev.jdtech.jellyfin.seerr.presentation.details

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.presentation.tryWithSeerr
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SeerrDetailsViewModel @Inject constructor(private val repository: SeerrRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(SeerrDetailsState())
    val state = _state.asStateFlow()

    private lateinit var type: SeerrMediaType
    private var id = 0

    fun load(type: SeerrMediaType, id: Int) {
        this.type = type
        this.id = id
        viewModelScope.launch {
            _state.update { it.copy(error = null) }
            loadDetails()
        }
        viewModelScope.launch {
            // Only an addition, so the details are also shown without it
            tryWithSeerr(onError = {}) { repository.getSimilar(type, id) }
                ?.let { similar -> _state.update { it.copy(similar = similar) } }
        }
    }

    fun onAction(action: SeerrDetailsAction) {
        when (action) {
            is SeerrDetailsAction.OnRequestClick ->
                send {
                    repository.request(type, id, action.seasons)
                }
            is SeerrDetailsAction.OnCancelRequestClick -> {
                val requestIds = _state.value.details?.pendingRequestIds.orEmpty()
                send { repository.cancelRequests(requestIds) }
            }
            is SeerrDetailsAction.OnRetryClick -> load(type, id)
            else -> Unit
        }
    }

    private fun send(block: suspend () -> Unit) {
        if (_state.value.isSending) return
        _state.update { it.copy(isSending = true, error = null) }
        viewModelScope.launch {
            tryWithSeerr(::showError, block)
            // Also after an error, because somebody else may have requested it in the meantime
            loadDetails()
            _state.update { it.copy(isSending = false) }
        }
    }

    private suspend fun loadDetails() {
        tryWithSeerr(::showError) { repository.getDetails(type, id) }
            ?.let { details -> _state.update { it.copy(details = details) } }
    }

    private fun showError(error: UiText) = _state.update { it.copy(error = error) }
}
