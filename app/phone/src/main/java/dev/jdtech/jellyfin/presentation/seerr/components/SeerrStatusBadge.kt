package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import dev.jdtech.jellyfin.presentation.film.components.BaseBadge
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrStatus

@get:StringRes
private val SeerrStatus.text
    get() =
        when (this) {
            SeerrStatus.REQUESTED -> SeerrR.string.seerr_status_requested
            SeerrStatus.PROCESSING -> SeerrR.string.seerr_status_processing
            SeerrStatus.PARTIALLY_AVAILABLE -> SeerrR.string.seerr_status_partially_available
            SeerrStatus.AVAILABLE -> SeerrR.string.seerr_status_available
            SeerrStatus.DECLINED -> SeerrR.string.seerr_status_declined
            SeerrStatus.FAILED -> SeerrR.string.seerr_status_failed
            SeerrStatus.BLOCKED -> SeerrR.string.seerr_status_blocked
        }

@Composable
fun SeerrStatusBadge(status: SeerrStatus, modifier: Modifier = Modifier) {
    BaseBadge(modifier = modifier) {
        Text(
            text = stringResource(status.text),
            color = MaterialTheme.colorScheme.onPrimary,
            style = MaterialTheme.typography.labelMedium,
            modifier =
                Modifier.align(Alignment.Center).padding(horizontal = MaterialTheme.spacings.small),
        )
    }
}

@Composable
@Preview
private fun SeerrStatusBadgePreview() {
    FindroidTheme { SeerrStatusBadge(SeerrStatus.PARTIALLY_AVAILABLE) }
}
