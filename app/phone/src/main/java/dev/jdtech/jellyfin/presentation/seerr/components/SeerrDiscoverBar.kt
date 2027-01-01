package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrFilter
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType
import dev.jdtech.jellyfin.seerr.domain.SeerrSort

/** Ways to narrow down what is shown. Searching for a title is the last one of them. */
@Composable
fun SeerrFilterBar(
    filter: SeerrFilter?,
    genres: Map<SeerrMediaType, List<SeerrGenre>>,
    onFilterChange: (SeerrFilter?) -> Unit,
    onFiltersClick: () -> Unit,
    onSearchClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.heightIn(min = 56.dp),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChipRow(modifier = Modifier.weight(1f)) {
                if (filter != null) {
                    BarButton(
                        icon = CoreR.drawable.ic_x,
                        description = stringResource(SeerrR.string.seerr_filters_close),
                        onClick = { onFilterChange(null) },
                    )
                }
                SeerrMediaType.entries.forEach { type ->
                    BarChip(
                        text = type.label(),
                        onClick = {
                            onFilterChange(
                                filter?.withType(type, genres[type].orEmpty())
                                    ?: SeerrFilter(type = type),
                            )
                        },
                        isSelected = filter?.type == type,
                    )
                }
                FiltersChip(count = filter?.count ?: 0, onClick = onFiltersClick)
            }
            BarButton(
                icon = CoreR.drawable.ic_search,
                description = stringResource(SeerrR.string.seerr_search),
                onClick = onSearchClick,
            )
        }
        if (filter != null && filter.count > 0) {
            ChipRow { ActiveFilters(filter, genres[filter.type].orEmpty(), onFilterChange) }
        }
    }
}

@Composable
private fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun FiltersChip(count: Int, onClick: () -> Unit) {
    val description =
        if (count == 0) null
        else pluralStringResource(SeerrR.plurals.seerr_filters_active, count, count)
    BarChip(
        text = stringResource(SeerrR.string.seerr_filters),
        onClick = onClick,
        modifier =
            if (description == null) Modifier
            else Modifier.semantics { contentDescription = description },
        icon = SeerrR.drawable.ic_sliders,
    )
}

/** Tapping one removes it. */
@Composable
private fun ActiveFilters(
    filter: SeerrFilter,
    genres: List<SeerrGenre>,
    onFilterChange: (SeerrFilter) -> Unit,
) {
    if (filter.sort != SeerrSort.POPULARITY) {
        RemovableChip(filter.sort.label()) {
            onFilterChange(filter.copy(sort = SeerrSort.POPULARITY))
        }
    }
    genres
        .filter { it.id in filter.genreIds }
        .forEach { genre ->
            RemovableChip(genre.name) {
                onFilterChange(filter.copy(genreIds = filter.genreIds - genre.id))
            }
        }
    filter.minRating?.let {
        RemovableChip(ratingLabel(it)) { onFilterChange(filter.copy(minRating = null)) }
    }
    filter.period?.let {
        RemovableChip(it.label()) { onFilterChange(filter.copy(period = null)) }
    }
    filter.length?.let {
        RemovableChip(it.label()) { onFilterChange(filter.copy(length = null)) }
    }
}

@Composable
private fun RemovableChip(text: String, onRemoveClick: () -> Unit) {
    BarChip(text = text, onClick = onRemoveClick, isSelected = true, isRemovable = true)
}

/** Readable on any artwork. */
@Composable
private fun BarChip(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isSelected: Boolean = false,
    isRemovable: Boolean = false,
    @DrawableRes icon: Int? = null,
) {
    val colors = MaterialTheme.colorScheme
    InputChip(
        selected = isSelected,
        onClick = onClick,
        label = { Text(text = text, style = MaterialTheme.typography.labelLarge) },
        modifier = modifier,
        leadingIcon =
            icon?.let {
                {
                    Icon(
                        painter = painterResource(it),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            },
        trailingIcon =
            if (isRemovable) {
                {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_x),
                        contentDescription = stringResource(SeerrR.string.seerr_filters_remove),
                        modifier = Modifier.size(16.dp),
                    )
                }
            } else {
                null
            },
        shape = CircleShape,
        colors =
            InputChipDefaults.inputChipColors(
                containerColor = colors.surfaceContainerHigh.copy(alpha = 0.85f),
                labelColor = colors.onSurface,
                leadingIconColor = colors.onSurface,
                selectedContainerColor = colors.onBackground,
                selectedLabelColor = colors.background,
                selectedTrailingIconColor = colors.background,
            ),
        border = null,
    )
}

@Composable
private fun BarButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
    ) {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(
                painter = painterResource(icon),
                contentDescription = description,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** Replaces the filters while the user looks for a title that they know. */
@Composable
fun SeerrSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onCloseClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh

    // Not when the user returns to what was found
    LaunchedEffect(true) { if (query.isEmpty()) focusRequester.requestFocus() }

    TextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().focusRequester(focusRequester),
        placeholder = {
            Text(
                text = stringResource(SeerrR.string.seerr_search),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        leadingIcon = {
            IconButton(onClick = onCloseClick) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_arrow_left),
                    contentDescription = stringResource(SeerrR.string.seerr_close_search),
                )
            }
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
        colors =
            TextFieldDefaults.colors(
                focusedContainerColor = containerColor,
                unfocusedContainerColor = containerColor,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
    )
}

@PreviewLightDark
@Composable
private fun SeerrFilterBarPreview() {
    FindroidTheme {
        Surface {
            SeerrFilterBar(
                filter = SeerrFilter(genreIds = setOf(1), minRating = 7),
                genres = dummySeerrGenres,
                onFilterChange = {},
                onFiltersClick = {},
                onSearchClick = {},
            )
        }
    }
}
