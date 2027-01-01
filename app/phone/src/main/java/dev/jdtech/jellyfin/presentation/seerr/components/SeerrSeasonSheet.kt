package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrSeason
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus

/** Lets the user choose the seasons of a show to request. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeerrSeasonSheet(
    seasons: List<SeerrSeason>,
    onRequestClick: (List<Int>) -> Unit,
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
        SeasonSheetContent(seasons, onRequestClick)
    }
}

@Composable
private fun SeasonSheetContent(seasons: List<SeerrSeason>, onRequestClick: (List<Int>) -> Unit) {
    val requestable = seasons.filter { it.status == null }.map { it.number }
    var selected by rememberSaveable(requestable) { mutableStateOf(emptyList<Int>()) }

    Column(
        modifier =
            Modifier.padding(
                start = MaterialTheme.spacings.default,
                end = MaterialTheme.spacings.default,
                bottom = MaterialTheme.spacings.medium,
            ),
    ) {
        Text(
            text = stringResource(SeerrR.string.seerr_choose_seasons),
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.titleLarge,
        )
        // The button stays visible below a long list
        Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            SeerrSeasonRow(
                name = stringResource(SeerrR.string.seerr_all_seasons),
                isSelected = selected.size == requestable.size,
                onSelectedChange = { selected = if (it) requestable else emptyList() },
            )
            seasons.forEach { season ->
                SeerrSeasonRow(
                    name = season.name,
                    status = season.status,
                    isSelected = season.number in selected,
                    onSelectedChange = { isSelected: Boolean ->
                            selected =
                                if (isSelected) selected + season.number
                                else selected - season.number
                        }
                            .takeIf { season.status == null },
                )
            }
        }
        SeerrButton(
            text =
                if (selected.isEmpty()) stringResource(SeerrR.string.seerr_request)
                else requestSeasonsText(selected.size),
            onClick = { onRequestClick(selected.sorted()) },
            modifier = Modifier.padding(top = MaterialTheme.spacings.medium),
            icon = CoreR.drawable.ic_plus,
            enabled = selected.isNotEmpty(),
        )
    }
}

/** With a checkbox if the season can be selected, which needs [onSelectedChange]. */
@Composable
fun SeerrSeasonRow(
    name: String,
    status: SeerrStatus? = null,
    isSelected: Boolean = false,
    onSelectedChange: ((Boolean) -> Unit)? = null,
) {
    val toggleable =
        if (onSelectedChange == null) Modifier
        else
            Modifier.toggleable(
                value = isSelected,
                role = Role.Checkbox,
                onValueChange = onSelectedChange,
            )
    Row(
        modifier = Modifier.fillMaxWidth().then(toggleable).heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = name, modifier = Modifier.weight(1f))
        status?.let { SeerrStatusBadge(it) }
        if (onSelectedChange != null) Checkbox(checked = isSelected, onCheckedChange = null)
    }
}

@Composable
internal fun requestSeasonsText(count: Int): String =
    pluralStringResource(SeerrR.plurals.seerr_request_seasons, count, count)

@PreviewLightDark
@Composable
private fun SeerrSeasonSheetPreview() {
    FindroidTheme { Surface { SeasonSheetContent(dummySeerrDetails.seasons, onRequestClick = {}) } }
}
