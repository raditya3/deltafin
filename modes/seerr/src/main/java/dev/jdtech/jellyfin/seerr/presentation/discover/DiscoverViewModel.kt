package dev.jdtech.jellyfin.seerr.presentation.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.R
import dev.jdtech.jellyfin.seerr.domain.SeerrList
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrRecommendation
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.presentation.tryWithSeerr
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class DiscoverViewModel @Inject constructor(private val repository: SeerrRepository) : ViewModel() {
    private val _state = MutableStateFlow(DiscoverState())
    val state = _state.asStateFlow()

    private var job: Job? = null

    /** Keeps showing the old content until the new one is there. */
    fun load() {
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            // Seerr needs longer for them, and they are still there after the first time
            SeerrMediaType.entries
                .filter { it !in _state.value.genres }
                .forEach { launch { loadGenres(it) } }
            var error: UiText? = null
            val sections = loadSections(onError = { error = it })
            _state.update {
                // A section that can't be loaded doesn't matter as long as there are others
                if (sections.isEmpty()) it.copy(isLoading = false, error = error)
                else it.copy(isLoading = false, sections = sections, error = null)
            }
        }
    }

    private suspend fun loadGenres(type: SeerrMediaType) {
        val genres = tryWithSeerr(onError = {}) { repository.getGenres(type) } ?: return
        _state.update { it.copy(genres = it.genres + (type to genres)) }
    }

    private suspend fun loadSections(onError: (UiText) -> Unit): List<DiscoverSection> =
        coroutineScope {
            val lists =
                SeerrList.entries.associateWith { list ->
                    async { tryWithSeerr(onError) { repository.getList(list) }.orEmpty() }
                }
            val requests = async { tryWithSeerr(onError) { repository.getOwnRequests() }.orEmpty() }
            val recommendations = async {
                tryWithSeerr(onError) { repository.getRecommendations { requests.await() } }
                    .orEmpty()
            }
            suspend fun section(title: Int, list: SeerrList) =
                DiscoverSection(title, lists.getValue(list).await())

            buildList {
                // First, because they are made for the user
                addAll(recommendations.await().map { it.toSection() })
                add(section(R.string.seerr_section_trending, SeerrList.TRENDING))
                // Not at the top, where a list that is already shown would hide it above the screen
                add(DiscoverSection(R.string.seerr_section_requests, requests.await()))
                add(section(R.string.seerr_section_popular_movies, SeerrList.POPULAR_MOVIES))
                add(section(R.string.seerr_section_popular_shows, SeerrList.POPULAR_SHOWS))
                add(section(R.string.seerr_section_upcoming_movies, SeerrList.UPCOMING_MOVIES))
                add(section(R.string.seerr_section_upcoming_shows, SeerrList.UPCOMING_SHOWS))
            }
                .filter { it.items.isNotEmpty() }
        }

    private fun SeerrRecommendation.toSection() =
        DiscoverSection(
            title =
                if (isWatched) R.string.seerr_section_watched else R.string.seerr_section_requested,
            items = items,
            titleArgument = title,
        )
}
