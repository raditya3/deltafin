package dev.jdtech.jellyfin.seerr.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.presentation.tryWithSeerr
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class SeerrSearchViewModel @Inject constructor(private val repository: SeerrRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(SeerrSearchState())
    val state = _state.asStateFlow()

    private var job: Job? = null
    private var page = 0

    fun search(query: String) {
        // Already found, for example when the user returns from the details
        if (query == _state.value.query && _state.value.error == null) return
        job?.cancel()
        page = 0
        if (query.isBlank()) {
            _state.value = SeerrSearchState(query = query)
            return
        }
        _state.update { it.copy(query = query, isLoading = true, error = null) }
        job = viewModelScope.launch {
            // Wait until the user stops typing
            delay(TYPING_PAUSE)
            loadPage()
        }
    }

    fun loadMore() {
        if (_state.value.isLoading || !_state.value.hasMore) return
        _state.update { it.copy(isLoading = true, error = null) }
        job = viewModelScope.launch { loadPage() }
    }

    private suspend fun loadPage() {
        val result =
            tryWithSeerr(
                onError = { error ->
                    // What follows can still be loaded with another try
                    _state.update { it.copy(error = error, hasMore = it.hasMore && page > 0) }
                },
            ) {
                repository.search(_state.value.query, page + 1)
            }
        _state.update { state ->
            if (result == null) {
                state.copy(
                    isLoading = false,
                    // Don't show what was found for another text
                    items = if (page == 0) emptyList() else state.items,
                    people = if (page == 0) emptyList() else state.people,
                )
            } else {
                val previous = if (page == 0) emptyList() else state.items
                state.copy(
                    isLoading = false,
                    items = (previous + result.items).distinctBy { it.type to it.id },
                    people = if (page == 0) result.people else state.people,
                    hasMore = result.hasMore,
                )
            }
        }
        if (result != null) page++
    }

    private companion object {
        val TYPING_PAUSE = 300.milliseconds
    }
}
