package dev.jdtech.jellyfin.presentation.seerr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.film.components.ItemTopBar
import dev.jdtech.jellyfin.presentation.film.components.OverviewText
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrError
import dev.jdtech.jellyfin.presentation.seerr.components.SeerrStatusBadge
import dev.jdtech.jellyfin.presentation.seerr.components.dummySeerrMedia
import dev.jdtech.jellyfin.presentation.setup.components.LoadingButton
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.parallaxLayoutModifier
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrDetails
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrSeason
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus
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
    val paddingStart = safePadding.start + MaterialTheme.spacings.default
    val paddingEnd = safePadding.end + MaterialTheme.spacings.default
    val scrollState = rememberScrollState()

    Box(modifier = Modifier.fillMaxSize()) {
        val details = state.details
        val error = state.error
        if (details != null) {
            Column(modifier = Modifier.fillMaxWidth().verticalScroll(scrollState)) {
                Box(modifier = Modifier.height(288.dp).clipToBounds()) {
                    Backdrop(
                        url = details.media.backdropUrl,
                        modifier = Modifier.parallaxLayoutModifier(scrollState, rate = 2),
                    )
                    Text(
                        text = details.media.title,
                        modifier =
                            Modifier.align(Alignment.BottomStart)
                                .padding(start = paddingStart, end = paddingEnd),
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 3,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
                Column(
                    modifier =
                        Modifier.padding(
                            start = paddingStart,
                            top = MaterialTheme.spacings.small,
                            end = paddingEnd,
                            bottom = safePadding.bottom + MaterialTheme.spacings.default,
                        ),
                    verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                ) {
                    Facts(details)
                    error?.let {
                        Text(text = it.asString(), color = MaterialTheme.colorScheme.error)
                    }
                    Actions(details, state.isSending, onAction)
                    OverviewText(text = details.media.overview, maxCollapsedLines = 3)
                }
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

        ItemTopBar(
            hasBackButton = true,
            hasHomeButton = true,
            onBackClick = { onAction(SeerrDetailsAction.OnBackClick) },
            onHomeClick = { onAction(SeerrDetailsAction.OnHomeClick) },
        )
    }
}

@Composable
private fun Backdrop(url: String?, modifier: Modifier = Modifier) {
    val backgroundColor = MaterialTheme.colorScheme.background

    AsyncImage(
        model = url,
        contentDescription = null,
        modifier = Modifier.fillMaxSize().then(modifier),
        contentScale = ContentScale.Crop,
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(Color.Black.copy(alpha = 0.1f))
        drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, backgroundColor)))
    }
}

@Composable
private fun Facts(details: SeerrDetails) {
    val media = details.media
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            media.year?.let { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
            details.runtimeMinutes?.let {
                Text(
                    text = stringResource(CoreR.string.runtime_minutes, it),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            media.rating?.let { rating ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_star),
                        contentDescription = null,
                        tint = Color("#F2C94C".toColorInt()),
                    )
                    Spacer(Modifier.width(MaterialTheme.spacings.extraSmall))
                    Text(
                        text = "%.1f".format(rating),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            media.status?.let { SeerrStatusBadge(it) }
        }
        if (details.genres.isNotEmpty()) {
            Text(
                text = details.genres.joinToString(),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ColumnScope.Actions(
    details: SeerrDetails,
    isSending: Boolean,
    onAction: (SeerrDetailsAction) -> Unit,
) {
    var showCancelDialog by rememberSaveable { mutableStateOf(false) }

    details.jellyfinId?.let { jellyfinId ->
        LoadingButton(
            text = stringResource(SeerrR.string.seerr_open),
            onClick = { onAction(SeerrDetailsAction.OnOpenClick(jellyfinId)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (details.media.type == SeerrMediaType.SHOW) {
        SeasonRequest(details, isSending, onAction)
    } else if (details.canBeRequested && details.isAllowedToRequest) {
        LoadingButton(
            text = stringResource(SeerrR.string.seerr_request),
            onClick = { onAction(SeerrDetailsAction.OnRequestClick(emptyList())) },
            isLoading = isSending,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (details.canBeRequested && !details.isAllowedToRequest) {
        Text(text = stringResource(SeerrR.string.seerr_request_not_allowed))
    }
    if (details.pendingRequestIds.isNotEmpty()) {
        OutlinedButton(
            onClick = { showCancelDialog = true },
            enabled = !isSending,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(SeerrR.string.seerr_cancel_request))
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

@Composable
private fun ColumnScope.SeasonRequest(
    details: SeerrDetails,
    isSending: Boolean,
    onAction: (SeerrDetailsAction) -> Unit,
) {
    val requestable = details.requestableSeasons
    val canRequest = details.canBeRequested && details.isAllowedToRequest
    val canChoose = canRequest && details.canChooseSeasons
    // A single season doesn't have to be chosen
    var selected by
        rememberSaveable(requestable, canChoose) {
            mutableStateOf(if (!canChoose || requestable.size == 1) requestable else emptyList())
        }

    Column {
        if (canChoose && requestable.size > 1) {
            SeasonRow(
                name = stringResource(SeerrR.string.seerr_all_seasons),
                isSelected = selected.size == requestable.size,
                onSelectedChange = { selected = if (it) requestable else emptyList() },
                enabled = !isSending,
            )
        }
        details.seasons.forEach { season ->
            SeasonRow(
                name = season.name,
                isSelected = season.number in selected,
                onSelectedChange = {
                    selected = if (it) selected + season.number else selected - season.number
                },
                enabled = canChoose && !isSending,
                status = season.status,
                showCheckbox = canChoose && season.status == null,
            )
        }
    }
    if (canRequest) {
        val text =
            if (selected.isEmpty()) stringResource(SeerrR.string.seerr_request)
            else
                pluralStringResource(
                    SeerrR.plurals.seerr_request_seasons,
                    selected.size,
                    selected.size,
                )
        SeasonRequestButton(text, isSending, selected.isNotEmpty()) {
            onAction(SeerrDetailsAction.OnRequestClick(selected.sorted()))
        }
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
private fun SeasonRequestButton(
    text: String,
    isSending: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    if (enabled) {
        LoadingButton(
            text = text,
            onClick = onClick,
            isLoading = isSending,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        Button(onClick = onClick, enabled = false, modifier = Modifier.fillMaxWidth()) {
            Text(text = text)
        }
    }
}

@Composable
private fun SeasonRow(
    name: String,
    isSelected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    enabled: Boolean,
    status: SeerrStatus? = null,
    showCheckbox: Boolean = true,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .then(
                    if (showCheckbox) {
                        Modifier.toggleable(
                            value = isSelected,
                            enabled = enabled,
                            role = Role.Checkbox,
                            onValueChange = onSelectedChange,
                        )
                    } else {
                        Modifier
                    },
                )
                .heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = name, modifier = Modifier.weight(1f))
        status?.let { SeerrStatusBadge(it) }
        if (showCheckbox) {
            Checkbox(checked = isSelected, onCheckedChange = null, enabled = enabled)
        }
    }
}

@PreviewScreenSizes
@Composable
private fun SeerrDetailsScreenLayoutPreview() {
    FindroidTheme {
        SeerrDetailsScreenLayout(
            state =
                SeerrDetailsState(
                    details =
                        SeerrDetails(
                            media = dummySeerrMedia,
                            genres = listOf("Drama", "Science fiction"),
                            runtimeMinutes = 33,
                            seasons =
                                listOf(
                                    SeerrSeason(1, "Season 1", SeerrStatus.AVAILABLE),
                                    SeerrSeason(2, "Season 2", null),
                                    SeerrSeason(3, "Season 3", null),
                                ),
                            isAllowedToRequest = true,
                            canChooseSeasons = true,
                            pendingRequestIds = listOf(1),
                            jellyfinId = null,
                        ),
                ),
            onAction = {},
        )
    }
}
