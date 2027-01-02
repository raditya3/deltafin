package dev.jdtech.jellyfin.seerr.presentation.discover

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.R
import dev.jdtech.jellyfin.seerr.domain.SeerrList
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrRecommendation
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.seerr.presentation.tryWithSeerr
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What is loaded separately, in the order in which it is shown. */
private enum class Part(@param:StringRes val title: Int?, val list: SeerrList?) {
    // First, because they are made for the user
    RECOMMENDATIONS(null, null),
    // Not a section of titles, see DiscoverState.actors
    ACTORS(null, null),
    TRENDING(R.string.seerr_section_trending, SeerrList.TRENDING),
    REQUESTS(R.string.seerr_section_requests, null),
    POPULAR_MOVIES(R.string.seerr_section_popular_movies, SeerrList.POPULAR_MOVIES),
    POPULAR_SHOWS(R.string.seerr_section_popular_shows, SeerrList.POPULAR_SHOWS),
    UPCOMING_MOVIES(R.string.seerr_section_upcoming_movies, SeerrList.UPCOMING_MOVIES),
    UPCOMING_SHOWS(R.string.seerr_section_upcoming_shows, SeerrList.UPCOMING_SHOWS),
}

@HiltViewModel
class DiscoverViewModel @Inject constructor(private val repository: SeerrRepository) : ViewModel() {
    private val _state = MutableStateFlow(DiscoverState())
    val state = _state.asStateFlow()

    internal var now: () -> Long = System::currentTimeMillis

    private var job: Job? = null
    private var userId: UUID? = null

    private val content = mutableMapOf<Part, List<DiscoverSection>>()
    private var requests = emptyList<SeerrMedia>()

    /** What has to be loaded, also because it didn't work the last time. */
    private val missing = Part.entries.toMutableSet()
    private var loadedAt = 0L
    private var loadedChanges = 0

    /** The featured titles wait for the recommendations, but not for long. */
    private var waitsForRecommendations = false

    /**
     * Shows every section as soon as it is there, and the old ones until then. Only loads what is
     * missing, unless it is old or the user has requested something in the meantime.
     */
    fun load() = load(isForced = false)

    /** The user wants to see something else. */
    fun refresh() {
        changeFeatured()
        load(isForced = true)
    }

    /** When the user leaves, so that others are already there the next time. */
    fun changeFeatured() = _state.update {
        if (it.featured.isEmpty()) it
        else
            it.copy(
                featured = chooseFeatured(it.sections, previous = it.featured),
                featuredChoice = it.featuredChoice + 1,
            )
    }

    private fun load(isForced: Boolean) {
        // What another user has watched and requested is private
        if (userId != repository.userId) reset()
        val changes = repository.changes
        if (isForced || changes != loadedChanges || now() - loadedAt !in 0..MAX_AGE_MILLIS) {
            missing += Part.entries
            loadedAt = now()
            loadedChanges = changes
        } else if (job?.isActive == true) {
            // It has continued while the user was looking at a title
            return
        }
        val genres = SeerrMediaType.entries.filter { it !in _state.value.genres }
        job?.cancel()
        if (missing.isEmpty() && genres.isEmpty()) return
        job = viewModelScope.launch { load(missing.toSet(), genres) }
    }

    private fun reset() {
        job?.cancel()
        userId = repository.userId
        content.clear()
        requests = emptyList()
        missing += Part.entries
        _state.value = DiscoverState()
    }

    private suspend fun load(parts: Set<Part>, genres: List<SeerrMediaType>) {
        _state.update { it.copy(isLoading = true, error = null) }
        waitsForRecommendations = Part.RECOMMENDATIONS in parts
        var error: UiText? = null
        coroutineScope {
            val patience = launch {
                delay(MAX_WAIT_MILLIS)
                waitsForRecommendations = false
                showContent()
            }
            val jobs = genres.map { launch { loadGenres(it) } } + loadParts(parts) { error = it }
            jobs.forEach { it.join() }
            patience.cancel()
        }
        _state.update {
            // A section that can't be loaded doesn't matter as long as there are others
            it.copy(isLoading = false, error = if (it.sections.isEmpty()) error else null)
        }
    }

    private fun CoroutineScope.loadParts(parts: Set<Part>, onError: (UiText) -> Unit): List<Job> {
        val newRequests = async {
            if (Part.REQUESTS in parts) {
                tryWithSeerr(onError) { repository.getOwnRequests() }?.also { requests = it }
            } else null
        }
        return parts.map { part ->
            launch {
                val sections =
                    when (part) {
                        Part.RECOMMENDATIONS ->
                            tryWithSeerr(onError) {
                                    repository.getRecommendations {
                                        newRequests.await() ?: requests
                                    }
                                }
                                // There are none as well when the servers couldn't be asked
                                ?.ifEmpty { null }
                                ?.map { it.toSection() }
                        Part.ACTORS -> loadActors()
                        Part.REQUESTS -> newRequests.await()?.let { part.toSections(it) }
                        else ->
                            tryWithSeerr(onError) { repository.getList(part.list!!) }
                                ?.let { part.toSections(it) }
                    }
                if (sections != null) {
                    content[part] = sections
                    missing -= part
                }
                if (part == Part.RECOMMENDATIONS) waitsForRecommendations = false
                showContent()
            }
        }
    }

    /** Only an addition, so the page is also shown without them. */
    private suspend fun loadActors(): List<DiscoverSection>? {
        _state.update { it.copy(isLoadingActors = it.actors == null) }
        val actors = tryWithSeerr(onError = {}) { repository.getWatchedActors() }
        _state.update { it.copy(actors = actors ?: it.actors, isLoadingActors = false) }
        return if (actors != null) emptyList() else null
    }

    private suspend fun loadGenres(type: SeerrMediaType) {
        // Seerr needs longer for them, and they are still there after the first time
        val genres = tryWithSeerr(onError = {}) { repository.getGenres(type) } ?: return
        _state.update { it.copy(genres = it.genres + (type to genres)) }
    }

    private fun showContent() = _state.update {
        val sections = Part.entries.flatMap { part -> content[part].orEmpty() }
        when {
            it.featured.isNotEmpty() ->
                it.copy(sections = sections, featured = it.featured.updatedFrom(sections))
            waitsForRecommendations -> it.copy(sections = sections)
            else -> it.copy(sections = sections, featured = chooseFeatured(sections))
        }
    }

    private fun Part.toSections(items: List<SeerrMedia>) =
        if (items.isEmpty()) emptyList() else listOf(DiscoverSection(title!!, items))

    private fun SeerrRecommendation.toSection() =
        DiscoverSection(
            title =
                if (isWatched) R.string.seerr_section_watched else R.string.seerr_section_requested,
            items = items,
            titleArgument = title,
        )

    internal companion object {
        /** Requests can become available, and the other lists change slowly. */
        const val MAX_AGE_MILLIS = 15 * 60 * 1000L
        const val MAX_WAIT_MILLIS = 3_000L
    }
}
