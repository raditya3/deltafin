package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.graphics.toColorInt
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.domain.SeerrMediaType

/** The status first, because it decides what the user can do. */
@Composable
fun SeerrFacts(media: SeerrMedia, modifier: Modifier = Modifier, runtimeMinutes: Int? = null) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.extraSmall),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        media.status?.let { SeerrStatusBadge(it) }
        media.year?.let { Fact(it) }
        Fact(
            stringResource(
                when (media.type) {
                    SeerrMediaType.MOVIE -> SeerrR.string.seerr_movie
                    SeerrMediaType.SHOW -> SeerrR.string.seerr_show
                },
            ),
        )
        runtimeMinutes?.let { Fact(stringResource(CoreR.string.runtime_minutes, it)) }
        media.rating?.let { rating ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.extraSmall),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(CoreR.drawable.ic_star),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = Color("#F2C94C".toColorInt()),
                )
                Fact("%.1f".format(rating))
            }
        }
    }
}

@Composable
private fun Fact(text: String) {
    Text(text = text, style = MaterialTheme.typography.bodyMedium)
}

@Preview(showBackground = true)
@Composable
private fun SeerrFactsPreview() {
    FindroidTheme { SeerrFacts(media = dummySeerrMedia, runtimeMinutes = 33) }
}
