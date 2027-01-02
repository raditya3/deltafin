package dev.jdtech.jellyfin.seerr.presentation.person

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.presentation.tryWithSeerr
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The movies of one actor, to watch them one after another or to request what is missing. */
@HiltViewModel
class SeerrPersonViewModel @Inject constructor(private val repository: SeerrRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(SeerrPersonState())
    val state = _state.asStateFlow()

    private var loading: Job? = null
    private var preparing: Job? = null
    private var loadedChanges = 0

    /** Also when the user returns, but then only if something was requested in the meantime. */
    fun load(personId: Int) {
        // Nothing starts to play after the user has left
        preparing?.cancel()
        _state.update { it.copy(isPreparing = false, playlist = null) }

        val changes = repository.changes
        if (_state.value.filmography != null && changes == loadedChanges) return
        loading?.cancel()
        _state.update { it.copy(error = null) }
        loading = viewModelScope.launch {
            tryWithSeerr(onError = { error -> _state.update { it.copy(error = error) } }) {
                    repository.getFilmography(personId)
                }
                ?.let { filmography ->
                    loadedChanges = changes
                    _state.update { it.copy(filmography = filmography) }
                }
        }
    }

    /** Asks only now what is left, because that changes with every movie. */
    fun play() {
        val movieIds = _state.value.filmography?.library.orEmpty().mapNotNull { it.jellyfinId }
        if (movieIds.isEmpty() || _state.value.isPreparing) return
        _state.update { it.copy(isPreparing = true) }
        preparing = viewModelScope.launch {
            val playlist = repository.getPlaylist(movieIds)
            _state.update { it.copy(isPreparing = false, playlist = playlist) }
        }
    }

    fun onPlaylistStarted() = _state.update { it.copy(playlist = null) }
}
