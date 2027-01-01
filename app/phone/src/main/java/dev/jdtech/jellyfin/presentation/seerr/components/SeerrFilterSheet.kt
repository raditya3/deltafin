package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrLength
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrPeriod
import dev.jdtech.jellyfin.seerr.domain.SeerrSort

/** Lets the user describe what they would like to watch. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeerrFilterSheet(
    filter: SeerrFilter,
    genres: Map<SeerrMediaType, List<SeerrGenre>>,
    onApply: (SeerrFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState =
            rememberBottomSheetState(
                initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
            ),
    ) {
        FilterSheetContent(filter, genres, onApply)
    }
}

@Composable
private fun FilterSheetContent(
    filter: SeerrFilter,
    genres: Map<SeerrMediaType, List<SeerrGenre>>,
    onApply: (SeerrFilter) -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf(filter) }
    val shownGenres = genres[draft.type].orEmpty()

    Column(
        modifier =
            Modifier.padding(
                start = MaterialTheme.spacings.default,
                end = MaterialTheme.spacings.default,
                bottom = MaterialTheme.spacings.medium,
            ),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
    ) {
        // The buttons stay visible
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        ) {
            Choices(
                title = stringResource(SeerrR.string.seerr_filter_type),
                options = SeerrMediaType.entries,
                label = { it.label() },
                isSelected = { it == draft.type },
                onClick = { draft = draft.withType(it, genres[it].orEmpty()) },
            )
            Choices(
                title = stringResource(SeerrR.string.seerr_filter_sort),
                options = SeerrSort.entries,
                label = { it.label() },
                isSelected = { it == draft.sort },
                onClick = { draft = draft.copy(sort = it) },
            )
            if (shownGenres.isNotEmpty()) {
                Choices(
                    title = stringResource(SeerrR.string.seerr_filter_genres),
                    options = shownGenres,
                    label = { it.name },
                    isSelected = { it.id in draft.genreIds },
                    onClick = {
                        val ids = draft.genreIds
                        draft =
                            draft.copy(genreIds = if (it.id in ids) ids - it.id else ids + it.id)
                    },
                )
            }
            Choices(
                title = stringResource(SeerrR.string.seerr_filter_rating),
                options = SeerrFilter.RATINGS,
                label = { ratingLabel(it) },
                isSelected = { it == draft.minRating },
                onClick = { draft = draft.copy(minRating = it.takeIf { it != draft.minRating }) },
            )
            Choices(
                title = stringResource(SeerrR.string.seerr_filter_period),
                options = SeerrPeriod.entries,
                label = { it.label() },
                isSelected = { it == draft.period },
                onClick = { draft = draft.copy(period = it.takeIf { it != draft.period }) },
            )
            if (draft.type == SeerrMediaType.MOVIE) {
                Choices(
                    title = stringResource(SeerrR.string.seerr_filter_length),
                    options = SeerrLength.entries,
                    label = { it.label() },
                    isSelected = { it == draft.length },
                    onClick = { draft = draft.copy(length = it.takeIf { it != draft.length }) },
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            SeerrButton(
                text = stringResource(SeerrR.string.seerr_filters_reset),
                onClick = { draft = SeerrFilter(type = draft.type) },
                modifier = Modifier.weight(1f),
                isPrimary = false,
                enabled = draft.count > 0,
            )
            SeerrButton(
                text = stringResource(SeerrR.string.seerr_filters_apply),
                onClick = { onApply(draft) },
                modifier = Modifier.weight(2f),
            )
        }
    }
}

@Composable
private fun <T> Choices(
    title: String,
    options: List<T>,
    label: @Composable (T) -> String,
    isSelected: (T) -> Boolean,
    onClick: (T) -> Unit,
) {
    Column {
        Text(
            text = title,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleMedium,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            options.forEach { option ->
                FilterChip(
                    selected = isSelected(option),
                    onClick = { onClick(option) },
                    label = { Text(text = label(option)) },
                )
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun SeerrFilterSheetPreview() {
    FindroidTheme {
        Surface {
            FilterSheetContent(
                filter = SeerrFilter(genreIds = setOf(1), minRating = 7),
                genres = dummySeerrGenres,
                onApply = {},
            )
        }
    }
}
