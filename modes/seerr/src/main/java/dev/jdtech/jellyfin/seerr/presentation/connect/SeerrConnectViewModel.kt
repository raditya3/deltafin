package dev.jdtech.jellyfin.seerr.presentation.connect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.seerr.domain.SeerrConnection
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.presentation.tryWithSeerr
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SeerrConnectViewModel @Inject constructor(private val repository: SeerrRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(SeerrConnectState())
    val state = _state.asStateFlow()

    fun load() {
        viewModelScope.launch { showConnection() }
    }

    private suspend fun showConnection() {
        val address = repository.getAddress()
        _state.update { it.copy(connectedAddress = address) }
    }

    fun onAction(action: SeerrConnectAction) {
        when (action) {
            is SeerrConnectAction.OnConnectClick ->
                run {
                    val connection = repository.connect(action.address)
                    _state.update { it.copy(login = connection as? SeerrConnection.NeedsPassword) }
                }
            is SeerrConnectAction.OnLoginClick -> {
                val login = _state.value.login ?: return
                run {
                    repository.logIn(
                        login.address,
                        action.username,
                        action.password,
                        action.accountType,
                    )
                    _state.update { it.copy(login = null) }
                }
            }
            is SeerrConnectAction.OnDisconnectClick -> run { repository.disconnect() }
            is SeerrConnectAction.OnChangeAddressClick ->
                _state.update { it.copy(login = null, error = null) }
            is SeerrConnectAction.OnBackClick -> Unit
        }
    }

    private fun run(block: suspend () -> Unit) {
        if (_state.value.isLoading) return
        _state.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            tryWithSeerr(onError = { error -> _state.update { it.copy(error = error) } }) {
                block()
            }
            showConnection()
            _state.update { it.copy(isLoading = false) }
        }
    }
}
