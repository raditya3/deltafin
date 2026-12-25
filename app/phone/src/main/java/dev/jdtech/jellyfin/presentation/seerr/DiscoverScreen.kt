package dev.jdtech.jellyfin.presentation.seerr

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrError
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrMediaCard
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrMedia
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.GridCellsAdaptiveWithMinColumns
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.presentation.discover.DiscoverSection
import dev.jdtech.jellyfin.seerr.presentation.discover.DiscoverState
import dev.jdtech.jellyfin.seerr.presentation.discover.DiscoverViewModel
import dev.jdtech.jellyfin.seerr.presentation.search.SeerrSearchState
import dev.jdtech.jellyfin.seerr.presentation.search.SeerrSearchViewModel

@Composable
fun DiscoverScreen(
    onMediaClick: (SeerrMedia) -> Unit,
    onConnectClick: () -> Unit,
    viewModel: DiscoverViewModel = hiltViewModel(),
    searchViewModel: SeerrSearchViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val searchState by searchViewModel.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }

    // Also when the user returns, because something may have been requested
    LaunchedEffect(true) { viewModel.load() }
    LaunchedEffect(query) { searchViewModel.search(query) }

    BackHandler(enabled = query.isNotEmpty()) { query = "" }

    DiscoverScreenLayout(
        state = state,
        searchState = searchState,
        query = query,
        onQueryChange = { query = it },
        onMediaClick = onMediaClick,
        onConnectClick = onConnectClick,
        onRetryClick = {
            if (query.isBlank()) viewModel.load() else searchViewModel.search(query)
        },
        onEndReached = searchViewModel::loadMore,
    )
}

@Composable
private fun DiscoverScreenLayout(
    state: DiscoverState,
    searchState: SeerrSearchState,
    query: String,
    onQueryChange: (String) -> Unit,
    onMediaClick: (SeerrMedia) -> Unit,
    onConnectClick: () -> Unit,
    onRetryClick: () -> Unit,
    onEndReached: () -> Unit,
) {
    val safePadding = rememberSafePadding(handleStartInsets = false)
    val contentPadding =
        PaddingValues(
            start = safePadding.start + MaterialTheme.spacings.default,
            end = safePadding.end + MaterialTheme.spacings.default,
            bottom = safePadding.bottom + MaterialTheme.spacings.default,
        )

    Column(modifier = Modifier.fillMaxSize()) {
        SearchField(
            query = query,
            onQueryChange = onQueryChange,
            modifier =
                Modifier.fillMaxWidth()
                    .padding(
                        start = safePadding.start + MaterialTheme.spacings.default,
                        top = safePadding.top + MaterialTheme.spacings.small,
                        end = safePadding.end + MaterialTheme.spacings.default,
                        bottom = MaterialTheme.spacings.medium,
                    ),
        )
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (query.isBlank()) {
                Sections(state, contentPadding, onMediaClick, onConnectClick, onRetryClick)
            } else {
                SearchResults(
                    searchState,
                    contentPadding,
                    onMediaClick,
                    onConnectClick,
                    onRetryClick,
                    onEndReached,
                )
            }
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current

    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier,
        placeholder = {
            Text(
                text = stringResource(SeerrR.string.seerr_search),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            Icon(painter = painterResource(CoreR.drawable.ic_search), contentDescription = null)
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_x),
                        contentDescription = stringResource(SeerrR.string.seerr_clear_search),
                    )
                }
            }
        },
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sections(
    state: DiscoverState,
    contentPadding: PaddingValues,
    onMediaClick: (SeerrMedia) -> Unit,
    onConnectClick: () -> Unit,
    onRetryClick: () -> Unit,
) {
    val error = state.error
    if (state.sections.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (state.isLoading) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else if (error != null) {
                SeerrError(
                    error = error,
                    onRetryClick = onRetryClick,
                    modifier = Modifier.align(Alignment.Center),
                    onConnectClick = onConnectClick,
                )
            }
        }
        return
    }
    val rowPadding = contentPadding.horizontal()
    PullToRefreshBox(isRefreshing = false, onRefresh = onRetryClick) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        ) {
            items(state.sections, key = { it.title }) { section ->
                Column {
                    Text(
                        text = stringResource(section.title),
                        modifier = Modifier.padding(rowPadding),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(MaterialTheme.spacings.small))
                    LazyRow(
                        contentPadding = rowPadding,
                        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                    ) {
                        items(section.items, key = { "${it.type}-${it.id}" }) { media ->
                            SeerrMediaCard(
                                media = media,
                                onClick = { onMediaClick(media) },
                                modifier = Modifier.width(120.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResults(
    state: SeerrSearchState,
    contentPadding: PaddingValues,
    onMediaClick: (SeerrMedia) -> Unit,
    onConnectClick: () -> Unit,
    onRetryClick: () -> Unit,
    onEndReached: () -> Unit,
) {
    val error = state.error
    if (state.items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                state.isLoading ->
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                error != null ->
                    SeerrError(
                        error = error,
                        onRetryClick = onRetryClick,
                        modifier = Modifier.align(Alignment.Center),
                        onConnectClick = onConnectClick,
                    )
                state.query.isNotBlank() ->
                    Text(
                        text = stringResource(SeerrR.string.seerr_no_results),
                        modifier = Modifier.align(Alignment.Center),
                    )
            }
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCellsAdaptiveWithMinColumns(minSize = 120.dp, minColumns = 2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
    ) {
        items(state.items, key = { "${it.type}-${it.id}" }) { media ->
            SeerrMediaCard(media = media, onClick = { onMediaClick(media) })
        }
        if (state.hasMore) {
            item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                // Starts again after every page, for as long as the end is visible
                LaunchedEffect(state.items.size) { onEndReached() }
                Box(modifier = Modifier.fillMaxWidth()) {
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                }
            }
        }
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

@PreviewScreenSizes
@Composable
private fun DiscoverScreenLayoutPreview() {
    FindroidTheme {
        DiscoverScreenLayout(
            state =
                DiscoverState(
                    sections =
                        listOf(
                            DiscoverSection(
                                SeerrR.string.seerr_section_trending,
                                List(5) { dummySeerrMedia.copy(id = it) },
                            ),
                        ),
                ),
            searchState = SeerrSearchState(),
            query = "",
            onQueryChange = {},
            onMediaClick = {},
            onConnectClick = {},
            onRetryClick = {},
            onEndReached = {},
        )
    }
}
