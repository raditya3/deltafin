package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.download.DownloadSummary
import dev.jdtech.jellyfin.models.DownloadState

/** For example "1.8 GB", "12% · Downloading…" or "3 of 5 episodes · Waiting". */
@Composable
internal fun DownloadSummaryText(summary: DownloadSummary) {
    Text(
        text = describe(summary),
        color =
            if (summary.state == DownloadState.FAILED) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun describe(summary: DownloadSummary): String {
    val amount =
        when {
            !summary.isShow -> "${summary.percent}%".takeIf { summary.state != null }
            summary.state == null ->
                pluralStringResource(
                    CoreR.plurals.episode_downloads_count,
                    summary.total,
                    summary.total,
                )
            else -> stringResource(CoreR.string.downloads_partly, summary.finished, summary.total)
        }
    val state =
        when (summary.state) {
            null -> formatSize(summary.bytes)
            DownloadState.RUNNING -> stringResource(CoreR.string.download_downloading)
            DownloadState.QUEUED,
            DownloadState.WAITING -> stringResource(CoreR.string.download_waiting)
            DownloadState.PAUSED -> stringResource(CoreR.string.download_paused)
            DownloadState.FAILED -> stringResource(CoreR.string.download_failed)
        }
    return listOfNotNull(amount, state).joinToString(" · ")
}
