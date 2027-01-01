package dev.jdtech.jellyfin.seerr.presentation.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.presentation.tryWithSeerr
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Finds movies or shows by what they are like, for example by genre and rating. */
@HiltViewModel
class SeerrBrowseViewModel @Inject constructor(private val repository: SeerrRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(SeerrBrowseState())
    val state = _state.asStateFlow()

    private var job: Job? = null
    private var page = 0

    /** Starts over, also with the same [filter]. Null ends it. */
    fun browse(filter: SeerrFilter?) {
        job?.cancel()
        page = 0
        _state.value = SeerrBrowseState(filter = filter)
        if (filter != null) loadPage(filter)
    }

    fun loadMore() {
        val state = _state.value
        if (state.filter == null || state.isLoading || !state.hasMore) return
        loadPage(state.filter)
    }

    private fun loadPage(filter: SeerrFilter) {
        _state.update { it.copy(isLoading = true, error = null) }
        job = viewModelScope.launch {
            val result =
                tryWithSeerr(
                    onError = { error ->
                        // What follows can still be loaded with another try
                        _state.update { it.copy(error = error, hasMore = it.hasMore && page > 0) }
                    },
                ) {
                    repository.getFiltered(filter, page + 1)
                }
            if (result != null) page++
            _state.update { state ->
                if (result == null) state.copy(isLoading = false)
                else
                    state.copy(
                        isLoading = false,
                        items = (state.items + result.items).distinctBy { it.type to it.id },
                        hasMore = result.hasMore,
                    )
            }
        }
    }
}
