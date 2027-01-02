package dev.jdtech.jellyfin.presentation.seerr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.film.components.ItemTopBar
import dev.jdtech.jellyfin.presentation.film.components.OverviewText
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrButton
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrError
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrFacts
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrHero
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrPersonRow
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrRow
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrSeasonRow
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrSeasonSheet
import dev.jdtech.jellyfin.presentation.seerr.components.StatusBarScrim
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrDetails
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrMedia
import dev.jdtech.jellyfin.presentation.seerr.components.requestSeasonsText
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.parallaxLayoutModifier
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson
import dev.jdtech.jellyfin.seerr.domain.SeerrSeason
import dev.jdtech.jellyfin.seerr.presentation.details.SeerrDetailsAction
import dev.jdtech.jellyfin.seerr.presentation.details.SeerrDetailsState
import dev.jdtech.jellyfin.seerr.presentation.details.SeerrDetailsViewModel
import java.util.UUID

@Composable
fun SeerrDetailsScreen(
    type: SeerrMediaType,
    id: Int,
    navigateBack: () -> Unit,
    navigateHome: () -> Unit,
    navigateToLibrary: (jellyfinId: UUID) -> Unit,
    onMediaClick: (SeerrMedia) -> Unit,
    onPersonClick: (SeerrPerson) -> Unit,
    viewModel: SeerrDetailsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(true) { viewModel.load(type, id) }

    SeerrDetailsScreenLayout(
        state = state,
        onAction = { action ->
            when (action) {
                is SeerrDetailsAction.OnBackClick -> navigateBack()
                is SeerrDetailsAction.OnHomeClick -> navigateHome()
                is SeerrDetailsAction.OnOpenClick -> navigateToLibrary(action.jellyfinId)
                is SeerrDetailsAction.OnSimilarClick -> onMediaClick(action.media)
                is SeerrDetailsAction.OnPersonClick -> onPersonClick(action.person)
                else -> Unit
            }
            viewModel.onAction(action)
        },
    )
}

@Composable
private fun SeerrDetailsScreenLayout(
    state: SeerrDetailsState,
    onAction: (SeerrDetailsAction) -> Unit,
) {
    val safePadding = rememberSafePadding()
    val scrollState = rememberScrollState()

    Box(modifier = Modifier.fillMaxSize()) {
        val details = state.details
        val error = state.error
        if (details != null) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(scrollState)) {
                SeerrHero(
                    media = details.media,
                    safePadding = safePadding,
                    artworkModifier = Modifier.parallaxLayoutModifier(scrollState, rate = 2),
                ) {
                    SeerrFacts(media = details.media, runtimeMinutes = details.runtimeMinutes)
                    if (details.genres.isNotEmpty()) {
                        Text(
                            text = details.genres.joinToString(),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    error?.let {
                        Text(text = it.asString(), color = MaterialTheme.colorScheme.error)
                    }
                    Actions(details, state.isSending, onAction)
                }
                Column(
                    modifier =
                        Modifier.padding(
                                start = safePadding.start + MaterialTheme.spacings.default,
                                top = MaterialTheme.spacings.small,
                                end = safePadding.end + MaterialTheme.spacings.default,
                                bottom = MaterialTheme.spacings.default,
                            )
                            .widthIn(max = 720.dp),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.default),
                ) {
                    OverviewText(text = details.media.overview, maxCollapsedLines = 4)
                    if (details.seasons.isNotEmpty()) Seasons(details.seasons)
                }
                val rowPadding =
                    PaddingValues(
                        start = safePadding.start + MaterialTheme.spacings.default,
                        end = safePadding.end + MaterialTheme.spacings.default,
                    )
                if (details.cast.isNotEmpty()) {
                    SeerrPersonRow(
                        title = stringResource(SeerrR.string.seerr_section_cast),
                        people = details.cast,
                        padding = rowPadding,
                        onPersonClick = { onAction(SeerrDetailsAction.OnPersonClick(it)) },
                    )
                    Spacer(modifier = Modifier.height(MaterialTheme.spacings.default))
                }
                if (state.similar.isNotEmpty()) {
                    SeerrRow(
                        title = stringResource(SeerrR.string.seerr_section_similar),
                        items = state.similar,
                        padding = rowPadding,
                        onMediaClick = { onAction(SeerrDetailsAction.OnSimilarClick(it)) },
                    )
                }
                Spacer(
                    modifier = Modifier.height(safePadding.bottom + MaterialTheme.spacings.default),
                )
            }
        } else if (error != null) {
            SeerrError(
                error = error,
                onRetryClick = { onAction(SeerrDetailsAction.OnRetryClick) },
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
        }

        StatusBarScrim(safePadding)
        ItemTopBar(
            hasBackButton = true,
            hasHomeButton = true,
            onBackClick = { onAction(SeerrDetailsAction.OnBackClick) },
            onHomeClick = { onAction(SeerrDetailsAction.OnHomeClick) },
        )
    }
}

@Composable
private fun Actions(
    details: SeerrDetails,
    isSending: Boolean,
    onAction: (SeerrDetailsAction) -> Unit,
) {
    var showCancelDialog by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
        details.jellyfinId?.let { jellyfinId ->
            SeerrButton(
                text = stringResource(SeerrR.string.seerr_open),
                onClick = { onAction(SeerrDetailsAction.OnOpenClick(jellyfinId)) },
                icon = CoreR.drawable.ic_library,
            )
        }
        if (details.canBeRequested && details.isAllowedToRequest) {
            RequestButton(details, isSending, onAction)
        } else if (details.canBeRequested) {
            Text(text = stringResource(SeerrR.string.seerr_request_not_allowed))
        }
        if (details.pendingRequestIds.isNotEmpty()) {
            SeerrButton(
                text = stringResource(SeerrR.string.seerr_cancel_request),
                onClick = { showCancelDialog = true },
                icon = CoreR.drawable.ic_x,
                isPrimary = false,
                enabled = !isSending,
            )
        }
    }

    if (showCancelDialog) {
        CancelRequestDialog(
            onConfirm = {
                showCancelDialog = false
                onAction(SeerrDetailsAction.OnCancelRequestClick)
            },
            onDismiss = { showCancelDialog = false },
        )
    }
}

/** Requests at once, or asks for the seasons when there is something to choose. */
@Composable
private fun RequestButton(
    details: SeerrDetails,
    isSending: Boolean,
    onAction: (SeerrDetailsAction) -> Unit,
) {
    val requestable = details.requestableSeasons
    val isShow = details.media.type == SeerrMediaType.SHOW
    val canChoose = isShow && details.canChooseSeasons && requestable.size > 1
    var showSeasons by rememberSaveable { mutableStateOf(false) }

    SeerrButton(
        text =
            if (isShow && !canChoose) requestSeasonsText(requestable.size)
            else stringResource(SeerrR.string.seerr_request),
        onClick = {
            if (canChoose) showSeasons = true
            else
                onAction(
                    SeerrDetailsAction.OnRequestClick(if (isShow) requestable else emptyList()),
                )
        },
        icon = CoreR.drawable.ic_plus,
        // What is there already can be watched right away
        isPrimary = details.jellyfinId == null,
        isLoading = isSending,
    )

    if (showSeasons && canChoose) {
        SeerrSeasonSheet(
            seasons = details.seasons,
            onRequestClick = { seasons ->
                showSeasons = false
                onAction(SeerrDetailsAction.OnRequestClick(seasons))
            },
            onDismiss = { showSeasons = false },
        )
    }
}

@Composable
private fun Seasons(seasons: List<SeerrSeason>) {
    Column {
        Text(
            text = stringResource(CoreR.string.seasons),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
        )
        seasons.forEach { SeerrSeasonRow(name = it.name, status = it.status) }
    }
}

@Composable
private fun CancelRequestDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        title = { Text(text = stringResource(SeerrR.string.seerr_cancel_request)) },
        text = { Text(text = stringResource(SeerrR.string.seerr_cancel_request_message)) },
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(text = stringResource(SeerrR.string.seerr_cancel_request))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(text = stringResource(SeerrR.string.seerr_keep_request))
            }
        },
    )
}

@Composable
private fun DetailsPreview(state: SeerrDetailsState) {
    FindroidTheme { Surface { SeerrDetailsScreenLayout(state = state, onAction = {}) } }
}

@PreviewScreenSizes
@PreviewLightDark
@Composable
private fun SeerrDetailsScreenLayoutPreview() {
    DetailsPreview(
        SeerrDetailsState(
            details = dummySeerrDetails,
            similar = List(5) { dummySeerrMedia.copy(id = it) },
        ),
    )
}

@Preview(showBackground = true)
@Composable
private fun SeerrDetailsScreenLayoutErrorPreview() {
    DetailsPreview(
        SeerrDetailsState(
            details = dummySeerrDetails,
            error = UiText.StringResource(SeerrR.string.seerr_error_unreachable),
        ),
    )
}
