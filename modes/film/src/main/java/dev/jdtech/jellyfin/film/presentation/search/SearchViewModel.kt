package dev.jdtech.jellyfin.film.presentation.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.repository.JellyfinRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltViewModel
class SearchViewModel @Inject constructor(private val repository: JellyfinRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(SearchState())
    val state = _state.asStateFlow()

    var currentJob: Job? = null

    private fun search(query: String) {
        currentJob?.cancel()
        currentJob = viewModelScope.launch {
            try {
                if (query.isBlank()) {
                    _state.emit(SearchState())
                    return@launch
                }

                _state.emit(_state.value.copy(query = query, loading = true, error = null))
                val items = repository.getSearchItems(query)

                _state.emit(SearchState(query = query, items = items))
            } catch (_: CancellationException) {} catch (e: Exception) {
                Timber.e(e)
                // Don't show what was found for another text
                _state.emit(SearchState(query = query, error = e))
            }
        }
    }

    fun onAction(action: SearchAction) {
        when (action) {
            is SearchAction.Search -> {
                search(query = action.query)
            }
            is SearchAction.OnRetryClick -> {
                search(query = _state.value.query)
            }
            else -> Unit
        }
    }
}
