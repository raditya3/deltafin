package dev.jdtech.jellyfin.presentation.film.components

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.roundToMinutes
import dev.jdtech.jellyfin.download.DownloadPlan
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.settings.R as SettingsR

/**
 * For example "Medium · up to 1.8 GB · 12 min left".
 *
 * @param estimatedMillis Is only shown as long as the time that is left isn't known better.
 */
@Composable
internal fun describe(
    plan: DownloadPlan,
    remainingMillis: Long? = null,
    estimatedMillis: Long? = null,
): String {
    val quality =
        stringResource(
            when (plan.quality) {
                DownloadQuality.ORIGINAL -> SettingsR.string.download_quality_original
                DownloadQuality.HIGH -> SettingsR.string.download_quality_high
                DownloadQuality.MEDIUM -> SettingsR.string.download_quality_medium
                DownloadQuality.SMALL -> SettingsR.string.download_quality_small
            },
        )
    return listOfNotNull(
            quality,
            plan.bytes.takeIf { it > 0 }?.let { formatSize(it, isLimit = plan.isConverted) },
            remainingMillis?.let { formatRemainingTime(it) }
                ?: estimatedMillis?.let { formatEstimatedTime(it) },
        )
        .joinToString(" · ")
}

/** What a tap on the button does, for example "Smaller: 1.8 GB · about 50 min". */
@Composable
internal fun describeAlternative(
    alternative: DownloadPlan,
    current: DownloadPlan,
    estimatedMillis: Long? = null,
): String =
    stringResource(
        if (alternative.bytes < current.bytes) CoreR.string.download_smaller
        else CoreR.string.download_original,
        listOfNotNull(
                formatSize(alternative.bytes),
                estimatedMillis?.let { formatEstimatedTime(it) },
            )
            .joinToString(" · "),
    )

/** @param isLimit The server makes it smaller, and nobody knows before how small it gets. */
@Composable
internal fun formatSize(bytes: Long, isLimit: Boolean = false): String {
    val size = Formatter.formatShortFileSize(LocalContext.current, bytes)
    return if (isLimit) stringResource(CoreR.string.download_size_limit, size) else size
}

@Composable
private fun formatRemainingTime(millis: Long): String {
    val minutes = (millis / 60_000 + 1).toInt()
    return if (minutes < 90) stringResource(CoreR.string.download_minutes_left, minutes)
    else stringResource(CoreR.string.download_hours_left, minutes / 60, minutes % 60)
}

/** For example "about 2 h 15 min". */
@Composable
internal fun formatEstimatedTime(millis: Long): String {
    val minutes = roundToMinutes(millis)
    return when {
        minutes < 90 -> stringResource(CoreR.string.download_about_minutes, minutes)
        minutes % 60 == 0 -> stringResource(CoreR.string.download_about_hours, minutes / 60)
        else ->
            stringResource(
                CoreR.string.download_about_hours_minutes,
                minutes / 60,
                minutes % 60,
            )
    }
}
