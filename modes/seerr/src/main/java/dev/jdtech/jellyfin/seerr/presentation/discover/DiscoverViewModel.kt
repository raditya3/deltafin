package dev.jdtech.jellyfin.seerr.presentation.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.R
import dev.jdtech.jellyfin.seerr.domain.SeerrList
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.presentation.tryWithSeerr
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class DiscoverViewModel @Inject constructor(private val repository: SeerrRepository) : ViewModel() {
    private val _state = MutableStateFlow(DiscoverState())
    val state = _state.asStateFlow()

    private var job: Job? = null

    private val sources =
        listOf<Pair<Int, suspend () -> List<SeerrMedia>>>(
            R.string.seerr_section_trending to { repository.getList(SeerrList.TRENDING) },
            // Not at the top, where a list that is already shown would hide it above the screen
            R.string.seerr_section_requests to { repository.getOwnRequests() },
            R.string.seerr_section_popular_movies to
                {
                    repository.getList(SeerrList.POPULAR_MOVIES)
                },
            R.string.seerr_section_popular_shows to
                {
                    repository.getList(SeerrList.POPULAR_SHOWS)
                },
            R.string.seerr_section_upcoming_movies to
                {
                    repository.getList(SeerrList.UPCOMING_MOVIES)
                },
            R.string.seerr_section_upcoming_shows to
                {
                    repository.getList(SeerrList.UPCOMING_SHOWS)
                },
        )

    /** Keeps showing the old content until the new one is there. */
    fun load() {
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            var error: UiText? = null
            val sections =
                sources
                    .map { (title, getItems) ->
                        async {
                            tryWithSeerr(onError = { error = it }, block = getItems)?.let {
                                DiscoverSection(title, it)
                            }
                        }
                    }
                    .awaitAll()
                    .filterNotNull()
                    .filter { it.items.isNotEmpty() }
            _state.update {
                // A section that can't be loaded doesn't matter as long as there are others
                if (sections.isEmpty()) it.copy(isLoading = false, error = error)
                else DiscoverState(sections = sections)
            }
        }
    }
}
