package dev.jdtech.jellyfin.presentation.seerr

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrError
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrFeatured
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrFilterBar
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrFilterSheet
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrGenreCard
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrHeroPlaceholder
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrMediaGrid
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrPersonRow
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrRow
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrSearchField
import dev.jdtech.jellyfin.presentation.seerr.components.StatusBarScrim
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrGenres
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrMedia
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrPeople
import dev.jdtech.jellyfin.presentation.seerr.components.text
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.SafePadding
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
import dev.jdtech.jellyfin.seerr.presentation.browse.SeerrBrowseState
import dev.jdtech.jellyfin.seerr.presentation.browse.SeerrBrowseViewModel
import dev.jdtech.jellyfin.seerr.presentation.discover.DiscoverSection
import dev.jdtech.jellyfin.seerr.presentation.discover.DiscoverState
import dev.jdtech.jellyfin.seerr.presentation.discover.DiscoverViewModel
import dev.jdtech.jellyfin.seerr.presentation.discover.FeaturedMedia
import dev.jdtech.jellyfin.seerr.presentation.search.SeerrSearchState
import dev.jdtech.jellyfin.seerr.presentation.search.SeerrSearchViewModel

/** With the space around the bar, which floats above the content. */
private val BAR_HEIGHT = 72.dp

/** The filters in use, which are shown below the bar. */
private val FILTER_ROW_HEIGHT = 48.dp

/** How far the featured title is scrolled when the bar hides what is below it. */
private val SOLID_AFTER = 160.dp

/** Helps to find something to watch: with recommendations, by actor or filters, or by its title. */
@Composable
fun DiscoverScreen(
    onMediaClick: (SeerrMedia) -> Unit,
    onPersonClick: (SeerrPerson) -> Unit,
    onConnectClick: () -> Unit,
    librarySearch: MutableState<String?>,
    viewModel: DiscoverViewModel = hiltViewModel(),
    browseViewModel: SeerrBrowseViewModel = hiltViewModel(),
    searchViewModel: SeerrSearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val browseState by browseViewModel.state.collectAsStateWithLifecycle()
    val searchState by searchViewModel.state.collectAsStateWithLifecycle()
    // Null when the user isn't searching
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    val activity = LocalActivity.current
    var opensTitle by remember { mutableStateOf(false) }

    // Also when the user returns, but then it only loads what is new
    LaunchedEffect(true) { viewModel.load() }
    // Something else to choose from every time, but not when the user returns from a title
    DisposableEffect(viewModel) {
        onDispose {
            if (!opensTitle && activity?.isChangingConfigurations != true)
                viewModel.changeFeatured()
        }
    }
    // Continue with what wasn't found in the library, but only once
    LaunchedEffect(librarySearch.value) {
        librarySearch.value?.let {
            query = it
            librarySearch.value = null
        }
    }
    LaunchedEffect(query) { searchViewModel.search(query.orEmpty()) }

    BackHandler(enabled = query != null || browseState.filter != null) {
        if (query != null) query = null else browseViewModel.browse(null)
    }

    DiscoverScreenLayout(
        state = state,
        browseState = browseState,
        searchState = searchState,
        query = query,
        onQueryChange = { query = it },
        onFilterChange = browseViewModel::browse,
        onMediaClick = {
            opensTitle = true
            onMediaClick(it)
        },
        onPersonClick = {
            opensTitle = true
            onPersonClick(it)
        },
        onConnectClick = onConnectClick,
        onRetryClick = {
            val currentQuery = query
            when {
                !currentQuery.isNullOrBlank() -> searchViewModel.search(currentQuery)
                browseState.filter != null -> browseViewModel.browse(browseState.filter)
                else -> viewModel.refresh()
            }
        },
        onEndReached = {
            if (query.isNullOrBlank()) browseViewModel.loadMore() else searchViewModel.loadMore()
        },
    )
}

@Composable
private fun DiscoverScreenLayout(
    state: DiscoverState,
    browseState: SeerrBrowseState,
    searchState: SeerrSearchState,
    query: String?,
    onQueryChange: (String?) -> Unit,
    onFilterChange: (SeerrFilter?) -> Unit,
    onMediaClick: (SeerrMedia) -> Unit,
    onPersonClick: (SeerrPerson) -> Unit,
    onConnectClick: () -> Unit,
    onRetryClick: () -> Unit,
    onEndReached: () -> Unit,
) {
    val safePadding = rememberSafePadding(handleStartInsets = false)
    val listState = rememberLazyListState()
    val filter = browseState.filter
    val hasFilterRow = filter != null && filter.count > 0 && query == null
    val contentPadding =
        PaddingValues(
            start = safePadding.start + MaterialTheme.spacings.default,
            top = safePadding.top + BAR_HEIGHT + if (hasFilterRow) FILTER_ROW_HEIGHT else 0.dp,
            end = safePadding.end + MaterialTheme.spacings.default,
            bottom = safePadding.bottom + MaterialTheme.spacings.default,
        )
    val isSearching = !query.isNullOrBlank()
    val showsHome = !isSearching && filter == null
    var showFilters by rememberSaveable { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            isSearching ->
                SeerrMediaGrid(
                    items = searchState.items,
                    isLoading = searchState.isLoading,
                    hasMore = searchState.hasMore,
                    error = searchState.error,
                    emptyText =
                        stringResource(SeerrR.string.seerr_no_results).takeIf {
                            searchState.query.isNotBlank()
                        },
                    contentPadding = contentPadding,
                    onMediaClick = onMediaClick,
                    onConnectClick = onConnectClick,
                    onRetryClick = onRetryClick,
                    onEndReached = onEndReached,
                    header =
                        searchState.people
                            .ifEmpty { null }
                            ?.let { people ->
                                {
                                    SeerrPersonRow(
                                        title = stringResource(SeerrR.string.seerr_section_people),
                                        people = people,
                                        padding = PaddingValues(),
                                        onPersonClick = onPersonClick,
                                    )
                                }
                            },
                )
            filter != null ->
                SeerrMediaGrid(
                    items = browseState.items,
                    isLoading = browseState.isLoading,
                    hasMore = browseState.hasMore,
                    error = browseState.error,
                    emptyText = stringResource(SeerrR.string.seerr_filters_empty),
                    contentPadding = contentPadding,
                    onMediaClick = onMediaClick,
                    onConnectClick = onConnectClick,
                    onRetryClick = onRetryClick,
                    onEndReached = onEndReached,
                )
            else ->
                Home(
                    state,
                    safePadding,
                    contentPadding,
                    listState,
                    onGenreClick = { type, genre ->
                        onFilterChange(SeerrFilter(type = type, genreIds = setOf(genre.id)))
                    },
                    onMediaClick,
                    onPersonClick,
                    onConnectClick,
                    onRetryClick,
                )
        }
        StatusBarScrim(safePadding)
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .barBackground(MaterialTheme.colorScheme.background) {
                        when {
                            !showsHome || query != null || !state.hasFeatured -> 1f
                            listState.firstVisibleItemIndex > 0 -> 1f
                            else -> listState.firstVisibleItemScrollOffset / SOLID_AFTER.toPx()
                        }
                    }
                    .padding(
                        start = safePadding.start + MaterialTheme.spacings.default,
                        top = safePadding.top + MaterialTheme.spacings.small,
                        end = safePadding.end + MaterialTheme.spacings.default,
                        bottom = MaterialTheme.spacings.small,
                    ),
        ) {
            if (query != null) {
                SeerrSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    onCloseClick = { onQueryChange(null) },
                )
            } else {
                SeerrFilterBar(
                    filter = filter,
                    genres = state.genres,
                    onFilterChange = onFilterChange,
                    onFiltersClick = { showFilters = true },
                    onSearchClick = { onQueryChange("") },
                )
            }
        }
    }

    if (showFilters) {
        SeerrFilterSheet(
            filter = filter ?: SeerrFilter(),
            genres = state.genres,
            onApply = {
                showFilters = false
                onFilterChange(it)
            },
            onDismiss = { showFilters = false },
        )
    }
}

/** Hides what is scrolled below the bar. */
private fun Modifier.barBackground(color: Color, alpha: Density.() -> Float) = drawBehind {
    drawRect(color, alpha = alpha().coerceIn(0f, 1f))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(
    state: DiscoverState,
    safePadding: SafePadding,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onGenreClick: (SeerrMediaType, SeerrGenre) -> Unit,
    onMediaClick: (SeerrMedia) -> Unit,
    onPersonClick: (SeerrPerson) -> Unit,
    onConnectClick: () -> Unit,
    onRetryClick: () -> Unit,
) {
    val error = state.error
    if (state.sections.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (state.isLoading) {
                CircularProgressIndicator()
            } else if (error != null) {
                SeerrError(
                    error = error,
                    onRetryClick = onRetryClick,
                    onConnectClick = onConnectClick,
                )
            }
        }
        return
    }
    val refreshState = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = onRetryClick,
        state = refreshState,
        indicator = {
            PullToRefreshDefaults.Indicator(
                state = refreshState,
                isRefreshing = false,
                modifier =
                    Modifier.align(Alignment.TopCenter)
                        .padding(top = contentPadding.calculateTopPadding()),
            )
        },
    ) {
        Sections(
            state,
            safePadding,
            contentPadding,
            listState,
            onGenreClick,
            onMediaClick,
            onPersonClick,
        )
    }
}

@Composable
private fun Sections(
    state: DiscoverState,
    safePadding: SafePadding,
    contentPadding: PaddingValues,
    listState: LazyListState,
    onGenreClick: (SeerrMediaType, SeerrGenre) -> Unit,
    onMediaClick: (SeerrMedia) -> Unit,
    onPersonClick: (SeerrPerson) -> Unit,
) {
    val featured = state.featured
    val rowPadding = contentPadding.horizontal()
    val (recommendations, others) = state.sections.partition { it.isRecommendation }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding =
            PaddingValues(
                // The artwork of the featured title begins at the edge of the screen
                top = if (state.hasFeatured) 0.dp else contentPadding.calculateTopPadding(),
                bottom = contentPadding.calculateBottomPadding(),
            ),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
    ) {
        if (state.hasFeatured) {
            item(key = "featured") {
                // A new choice starts with its first title
                key(state.featuredChoice) {
                    if (featured.isEmpty()) SeerrHeroPlaceholder()
                    else SeerrFeatured(featured, safePadding, listState, onMediaClick)
                }
            }
        }
        itemsIndexed(recommendations, key = { index, _ -> "recommendation-$index" }) { _, section ->
            SeerrRow(section.text(), section.items, rowPadding, onMediaClick)
        }
        val actors = state.actors.orEmpty()
        if (actors.isNotEmpty() || state.isLoadingActors) {
            item(key = "actors") {
                SeerrPersonRow(
                    title = stringResource(SeerrR.string.seerr_section_actors),
                    // The same size as the real ones
                    people = actors.ifEmpty { null },
                    padding = rowPadding,
                    onPersonClick = onPersonClick,
                )
            }
        }
        SeerrMediaType.entries.forEach { type ->
            val genres = state.genres[type].orEmpty()
            if (genres.isNotEmpty()) {
                item(key = "genres-$type") {
                    GenreRow(type, genres, rowPadding) { onGenreClick(type, it) }
                }
            }
        }
        itemsIndexed(others, key = { _, section -> section.title }) { _, section ->
            SeerrRow(
                title = section.text(),
                items = section.items,
                padding = rowPadding,
                onMediaClick = onMediaClick,
                isWide = section.title == SeerrR.string.seerr_section_requests,
            )
        }
    }
}

@Composable
private fun GenreRow(
    type: SeerrMediaType,
    genres: List<SeerrGenre>,
    padding: PaddingValues,
    onClick: (SeerrGenre) -> Unit,
) {
    val title =
        when (type) {
            SeerrMediaType.MOVIE -> SeerrR.string.seerr_section_movie_genres
            SeerrMediaType.SHOW -> SeerrR.string.seerr_section_show_genres
        }
    SeerrRow(stringResource(title), genres, { it.id }, padding) { genre ->
        SeerrGenreCard(genre, onClick = { onClick(genre) }, Modifier.width(168.dp))
    }
}

@Composable
private fun PaddingValues.horizontal(): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction),
        end = calculateEndPadding(direction),
    )
}

@Composable
private fun DiscoverPreview(
    state: DiscoverState,
    filter: SeerrFilter? = null,
    query: String? = null,
) {
    val items = List(9) { dummySeerrMedia.copy(id = it) }
    FindroidTheme {
        Surface {
            DiscoverScreenLayout(
                state = state,
                browseState = SeerrBrowseState(filter = filter, items = items),
                searchState = SeerrSearchState(query.orEmpty(), items, dummySeerrPeople),
                query = query,
                onQueryChange = {},
                onFilterChange = {},
                onMediaClick = {},
                onPersonClick = {},
                onConnectClick = {},
                onRetryClick = {},
                onEndReached = {},
            )
        }
    }
}

@PreviewScreenSizes
@PreviewLightDark
@Composable
private fun DiscoverScreenLayoutPreview() {
    val items = List(5) { dummySeerrMedia.copy(id = it, backdropUrl = "") }
    DiscoverPreview(
        DiscoverState(
            sections =
                listOf(
                    DiscoverSection(SeerrR.string.seerr_section_watched, items, "Sintel"),
                    DiscoverSection(SeerrR.string.seerr_section_requests, items),
                ),
            genres = dummySeerrGenres,
            actors = dummySeerrPeople,
            featured =
                items.map {
                    val title = SeerrR.string.seerr_section_watched
                    FeaturedMedia(it, DiscoverSection(title, items, "Sintel"))
                },
        ),
    )
}

@PreviewScreenSizes
@Composable
private fun DiscoverScreenLayoutFilterPreview() {
    DiscoverPreview(
        DiscoverState(genres = dummySeerrGenres),
        filter = SeerrFilter(genreIds = setOf(1), minRating = 7),
    )
}

@Preview(showBackground = true)
@Composable
private fun DiscoverScreenLayoutSearchPreview() {
    DiscoverPreview(DiscoverState(), query = "Pioneer")
}

@Preview(showBackground = true)
@Composable
private fun DiscoverScreenLayoutErrorPreview() {
    DiscoverPreview(
        DiscoverState(error = UiText.StringResource(SeerrR.string.seerr_error_unreachable)),
    )
}
