package dev.jdtech.jellyfin.presentation.seerr

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.PlayerActivity
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.film.components.ItemTopBar
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrButton
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrError
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrPortrait
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrSearchCard
import dev.jdtech.jellyfin.presentation.seerr.components.StatusBarScrim
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrMedia
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrPeople
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.GridCellsAdaptiveWithMinColumns
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrFilmography
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus
import dev.jdtech.jellyfin.seerr.presentation.person.SeerrPersonState
import dev.jdtech.jellyfin.seerr.presentation.person.SeerrPersonViewModel
import java.util.UUID
import org.jellyfin.sdk.model.api.BaseItemKind

/** An actor with their movies: what can be played now comes first, the rest can be requested. */
@Composable
fun SeerrPersonScreen(
    person: SeerrPerson,
    navigateBack: () -> Unit,
    navigateHome: () -> Unit,
    onMediaClick: (SeerrMedia) -> Unit,
    viewModel: SeerrPersonViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(true) { viewModel.load(person.id) }
    LaunchedEffect(state.playlist) {
        val playlist = state.playlist ?: return@LaunchedEffect
        viewModel.onPlaylistStarted()
        val intent = Intent(context, PlayerActivity::class.java)
        intent.putExtra("itemId", playlist.first().toString())
        intent.putExtra("itemKind", BaseItemKind.MOVIE.serialName)
        intent.putStringArrayListExtra("movieIds", ArrayList(playlist.map(UUID::toString)))
        context.startActivity(intent)
    }

    SeerrPersonScreenLayout(
        person = person,
        state = state,
        onPlayClick = viewModel::play,
        onMediaClick = onMediaClick,
        onRetryClick = { viewModel.load(person.id) },
        onBackClick = navigateBack,
        onHomeClick = navigateHome,
    )
}

@Composable
private fun SeerrPersonScreenLayout(
    person: SeerrPerson,
    state: SeerrPersonState,
    onPlayClick: () -> Unit,
    onMediaClick: (SeerrMedia) -> Unit,
    onRetryClick: () -> Unit,
    onBackClick: () -> Unit,
    onHomeClick: () -> Unit,
) {
    val safePadding = rememberSafePadding()
    val filmography = state.filmography
    val error = state.error

    Box(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCellsAdaptiveWithMinColumns(minSize = 104.dp, minColumns = 2),
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = safePadding.start + MaterialTheme.spacings.default,
                    top = safePadding.top + MaterialTheme.spacings.default,
                    end = safePadding.end + MaterialTheme.spacings.default,
                    bottom = safePadding.bottom + MaterialTheme.spacings.default,
                ),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        ) {
            // Already known, so it's there before the movies are
            fullWidthItem("person") {
                Header(person, filmography, isPreparing = state.isPreparing, onPlayClick)
            }
            when {
                filmography == null ->
                    fullWidthItem("status") {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (error == null) CircularProgressIndicator()
                            else SeerrError(error = error, onRetryClick = onRetryClick)
                        }
                    }
                filmography.isEmpty ->
                    fullWidthItem("status") {
                        Text(
                            text = stringResource(SeerrR.string.seerr_person_empty),
                            textAlign = TextAlign.Center,
                        )
                    }
                else -> {
                    section(
                        SeerrR.string.seerr_section_library,
                        filmography.library,
                        onMediaClick,
                    )
                    section(
                        if (filmography.library.isEmpty()) SeerrR.string.seerr_movies
                        else SeerrR.string.seerr_section_other_movies,
                        filmography.otherMovies,
                        onMediaClick,
                    )
                    section(SeerrR.string.seerr_shows, filmography.shows, onMediaClick)
                }
            }
        }
        StatusBarScrim(safePadding)
        ItemTopBar(
            hasBackButton = true,
            hasHomeButton = true,
            onBackClick = onBackClick,
            onHomeClick = onHomeClick,
        )
    }
}

private fun LazyGridScope.fullWidthItem(key: Any, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

private fun LazyGridScope.section(
    title: Int,
    items: List<SeerrMedia>,
    onMediaClick: (SeerrMedia) -> Unit,
) {
    if (items.isEmpty()) return
    fullWidthItem(title) {
        Text(
            text = stringResource(title),
            modifier = Modifier.padding(top = MaterialTheme.spacings.small),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
        )
    }
    items(items, key = { "${it.type}-${it.id}" }) { media ->
        SeerrSearchCard(media = media, onClick = { onMediaClick(media) })
    }
}

@Composable
private fun Header(
    person: SeerrPerson,
    filmography: SeerrFilmography?,
    isPreparing: Boolean,
    onPlayClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SeerrPortrait(person.imageUrl, size = 144.dp)
        Text(
            text = person.name,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.headlineMedium,
        )
        if (filmography != null && filmography.library.isNotEmpty()) {
            SeerrButton(
                text = stringResource(SeerrR.string.seerr_person_play),
                onClick = onPlayClick,
                modifier = Modifier.widthIn(max = 480.dp),
                icon = CoreR.drawable.ic_play,
                isLoading = isPreparing,
            )
            Text(
                text = stringResource(SeerrR.string.seerr_person_play_hint),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@PreviewScreenSizes
@PreviewLightDark
@Composable
private fun SeerrPersonScreenLayoutPreview() {
    val movies = List(7) { dummySeerrMedia.copy(id = it, status = null) }
    FindroidTheme {
        Surface {
            SeerrPersonScreenLayout(
                person = dummySeerrPeople.first(),
                state =
                    SeerrPersonState(
                        SeerrFilmography(
                            library =
                                movies.take(2).map { it.copy(status = SeerrStatus.AVAILABLE) },
                            otherMovies = movies.drop(2),
                        ),
                    ),
                onPlayClick = {},
                onMediaClick = {},
                onRetryClick = {},
                onBackClick = {},
                onHomeClick = {},
            )
        }
    }
}
