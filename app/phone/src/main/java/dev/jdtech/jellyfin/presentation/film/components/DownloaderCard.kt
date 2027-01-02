package dev.jdtech.jellyfin.presentation.film.components

import android.app.DownloadManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.downloader.DownloaderState
import dev.jdtech.jellyfin.download.DownloadPlan
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import kotlin.math.roundToInt

@Composable
fun DownloaderCard(
    state: DownloaderState,
    onCancelClick: () -> Unit,
    onRetryClick: () -> Unit,
    onStartNowClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onSwitchQualityClick: () -> Unit = {},
) {
    val animatedProgress by
        animateFloatAsState(
            targetValue = state.progress,
            animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
        )

    val textColor =
        when (state.status) {
            DownloadManager.STATUS_PAUSED -> MaterialTheme.colorScheme.onSurfaceVariant
            DownloadManager.STATUS_FAILED -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.onSurface
        }

    val statusText =
        when (state.status) {
            DownloadManager.STATUS_PENDING -> stringResource(CoreR.string.download_pending)
            DownloadManager.STATUS_PAUSED ->
                stringResource(
                    if (state.waitText != null) CoreR.string.download_waiting
                    else CoreR.string.download_paused,
                )
            DownloadManager.STATUS_FAILED -> stringResource(CoreR.string.download_failed)
            else -> stringResource(CoreR.string.download_downloading)
        }

    val progressIndicatorColor =
        when (state.status) {
            DownloadManager.STATUS_PAUSED -> MaterialTheme.colorScheme.outline
            DownloadManager.STATUS_SUCCESSFUL -> Color.Green
            DownloadManager.STATUS_FAILED -> MaterialTheme.colorScheme.error
            else -> ProgressIndicatorDefaults.linearColor
        }

    val progressTrackColor =
        when (state.status) {
            DownloadManager.STATUS_FAILED -> MaterialTheme.colorScheme.errorContainer
            else -> ProgressIndicatorDefaults.linearTrackColor
        }

    OutlinedCard {
        Row(
            modifier = Modifier.fillMaxWidth().padding(MaterialTheme.spacings.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = statusText,
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = animatedProgress.times(100).roundToInt().toString() + "%",
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                Spacer(Modifier.height(MaterialTheme.spacings.small))
                when (state.status) {
                    DownloadManager.STATUS_PENDING -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    else -> {
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier.fillMaxWidth(),
                            color = progressIndicatorColor,
                            trackColor = progressTrackColor,
                        )
                    }
                }
                Spacer(Modifier.height(MaterialTheme.spacings.small))
                state.plan?.let { plan ->
                    Text(
                        text = describe(plan, state.remainingMillis, state.estimatedMillis),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (state.errorText != null) {
                    Text(
                        text = state.errorText!!.asString(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                state.waitText?.let { waitText ->
                    Text(
                        text = waitText.asString(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                FlowRow {
                    if (state.canStartNow) {
                        TextButton(onClick = onStartNowClick) {
                            Text(text = stringResource(CoreR.string.download_start_now))
                        }
                    }
                    SwitchQualityButton(state, onSwitchQualityClick)
                }
            }
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                when (state.status) {
                    DownloadManager.STATUS_PENDING,
                    DownloadManager.STATUS_PAUSED,
                    DownloadManager.STATUS_RUNNING -> {
                        if (state.canPause) {
                            FilledTonalIconButton(onClick = onPauseClick) {
                                Icon(
                                    painter = painterResource(CoreR.drawable.ic_pause),
                                    contentDescription =
                                        stringResource(CoreR.string.download_pause),
                                )
                            }
                        }
                        if (state.canResume) {
                            FilledTonalIconButton(onClick = onResumeClick) {
                                Icon(
                                    painter = painterResource(CoreR.drawable.ic_play),
                                    contentDescription =
                                        stringResource(CoreR.string.download_resume),
                                )
                            }
                        }
                        FilledTonalIconButton(onClick = onCancelClick) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_x),
                                contentDescription = stringResource(CoreR.string.download_cancel),
                            )
                        }
                    }
                    DownloadManager.STATUS_FAILED -> {
                        FilledTonalIconButton(onClick = onRetryClick) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_rotate_ccw),
                                contentDescription = null,
                            )
                        }
                        FilledTonalIconButton(onClick = onCancelClick) {
                            Icon(
                                painter = painterResource(CoreR.drawable.ic_x),
                                contentDescription = null,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Only exists when there is something to choose. */
@Composable
internal fun SwitchQualityButton(
    state: DownloaderState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val plan = state.plan ?: return
    val alternative = state.alternative ?: return
    // In line with the texts above it
    TextButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(vertical = MaterialTheme.spacings.small),
    ) {
        Text(text = describeAlternative(alternative, plan, state.alternativeMillis))
    }
}

@Composable
@Preview
private fun DownloaderCardPendingPreview() {
    FindroidTheme {
        DownloaderCard(
            state = DownloaderState(status = DownloadManager.STATUS_PENDING),
            onCancelClick = {},
            onRetryClick = {},
            onStartNowClick = {},
            onPauseClick = {},
            onResumeClick = {},
        )
    }
}

@Composable
@Preview
private fun DownloaderCardDownloadingPreview() {
    FindroidTheme {
        DownloaderCard(
            state =
                DownloaderState(
                    status = DownloadManager.STATUS_RUNNING,
                    progress = 0.05f,
                    plan = DownloadPlan("source", DownloadQuality.ORIGINAL, 7_200_000_000),
                    alternative = DownloadPlan("source", DownloadQuality.MEDIUM, 1_800_000_000),
                    remainingMillis = 100 * 60 * 1000,
                    alternativeMillis = 135 * 60 * 1000,
                ),
            onCancelClick = {},
            onRetryClick = {},
            onStartNowClick = {},
            onPauseClick = {},
            onResumeClick = {},
        )
    }
}

@Composable
@Preview
private fun DownloaderCardWaitingForBatteryPreview() {
    FindroidTheme {
        DownloaderCard(
            state =
                DownloaderState(
                    status = DownloadManager.STATUS_PAUSED,
                    progress = 0.5f,
                    waitText = UiText.DynamicString("Waiting for a charger or 40% battery"),
                    canStartNow = true,
                    canPause = true,
                ),
            onCancelClick = {},
            onRetryClick = {},
            onStartNowClick = {},
            onPauseClick = {},
            onResumeClick = {},
        )
    }
}

@Composable
@Preview
private fun DownloaderCardFailedPreview() {
    FindroidTheme {
        DownloaderCard(
            state =
                DownloaderState(
                    status = DownloadManager.STATUS_FAILED,
                    progress = 0.5f,
                    errorText = UiText.DynamicString("Not enough storage space"),
                ),
            onCancelClick = {},
            onRetryClick = {},
            onStartNowClick = {},
            onPauseClick = {},
            onResumeClick = {},
        )
    }
}
