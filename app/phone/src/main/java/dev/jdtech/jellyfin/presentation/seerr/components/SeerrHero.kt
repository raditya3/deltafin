package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.SafePadding
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia

private val MAX_CONTENT_WIDTH = 480.dp

/** Space for the buttons or the search field that float above the artwork. */
private val TOP_BAR_HEIGHT = 72.dp

/** With less space than this next to the text, it is on the artwork instead of beside it. */
private val MIN_ARTWORK_WIDTH = 200.dp

/**
 * Artwork from edge to edge with the title, and [content] below it, on top. It fades into the
 * background of the theme, so that the text is readable on any artwork, and grows with the text.
 * The [reason] explains why this title is shown.
 */
@Composable
fun SeerrHero(
    media: SeerrMedia,
    safePadding: SafePadding,
    modifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    reason: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val paddingStart = safePadding.start + MaterialTheme.spacings.default

    Box(
        modifier = modifier.fillMaxWidth().heightIn(min = heroHeight()).clipToBounds(),
        contentAlignment = Alignment.BottomStart,
    ) {
        Box(modifier = Modifier.matchParentSize().then(artworkModifier)) { Artwork(media) }
        Box(
            modifier =
                Modifier.matchParentSize()
                    .sideScrim(
                        color = MaterialTheme.colorScheme.background,
                        textEnd = paddingStart + MAX_CONTENT_WIDTH,
                    ),
        )
        Box(
            modifier =
                Modifier.fillMaxWidth()
                    .textScrim(
                        color = MaterialTheme.colorScheme.background,
                        textEnd = paddingStart + MAX_CONTENT_WIDTH,
                    )
                    .padding(
                        start = paddingStart,
                        top = safePadding.top + TOP_BAR_HEIGHT,
                        end = safePadding.end + MaterialTheme.spacings.default,
                        bottom = MaterialTheme.spacings.medium,
                    ),
        ) {
            Column(
                modifier = Modifier.widthIn(max = MAX_CONTENT_WIDTH),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
            ) {
                Column {
                    reason?.let { Text(text = it, style = MaterialTheme.typography.titleSmall) }
                    Text(
                        text = media.title,
                        fontWeight = FontWeight.Bold,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 5,
                        style = MaterialTheme.typography.displaySmall,
                    )
                }
                content()
            }
        }
    }
}

/** Keeps the space, so that nothing moves when the title is there. */
@Composable
fun SeerrHeroPlaceholder() {
    Box(
        modifier = Modifier.fillMaxWidth().height(heroHeight()),
        contentAlignment = Alignment.Center,
    ) {
        CircularProgressIndicator()
    }
}

@Composable
private fun Artwork(media: SeerrMedia) {
    Box(modifier = Modifier.fillMaxSize().background(artworkPlaceholder())) {
        AsyncImage(
            model = media.backdropUrl ?: media.posterUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
    }
}

/** Keeps the status bar readable, because its icons follow the theme and not the artwork. */
@Composable
fun StatusBarScrim(safePadding: SafePadding) {
    val color = MaterialTheme.colorScheme.background
    Box(
        modifier =
            Modifier.fillMaxWidth()
                .height(safePadding.top * 2)
                .background(
                    Brush.verticalGradient(
                        0f to color.copy(alpha = 0.8f),
                        0.5f to color.copy(alpha = 0.6f),
                        1f to Color.Transparent,
                    ),
                ),
    )
}

/** Shown when there is no artwork, or until it is loaded. */
@Composable
internal fun artworkPlaceholder(): Brush =
    Brush.linearGradient(
        listOf(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    )

/** Most of the window, but always with a part of what follows. */
@Composable
private fun heroHeight(): Dp {
    val windowHeight =
        with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    return (windowHeight * 0.62f).coerceIn(240.dp, 560.dp)
}

/** If there is enough space next to the text, the artwork stays visible there. */
private fun Density.isWide(size: Size, textEnd: Dp) =
    size.width >= (textEnd + MIN_ARTWORK_WIDTH).toPx()

/** Covers the side with the text in a wide window. */
private fun Modifier.sideScrim(color: Color, textEnd: Dp) = drawWithCache {
    val side =
        Brush.horizontalGradient(
            0f to color.copy(alpha = 0.95f),
            (textEnd.toPx() / size.width).coerceAtMost(1f) to color.copy(alpha = 0.75f),
            1f to Color.Transparent,
        )
    val bottom =
        Brush.verticalGradient(
            listOf(Color.Transparent, color),
            startY = size.height - TOP_BAR_HEIGHT.toPx(),
            endY = size.height,
        )
    onDrawBehind {
        if (isWide(size, textEnd)) {
            drawRect(side)
            drawRect(bottom)
        }
    }
}

/** Is as high as the text, and ends above it, in a narrow window. */
private fun Modifier.textScrim(color: Color, textEnd: Dp) = drawWithCache {
    val titleStart = (TOP_BAR_HEIGHT.toPx() / size.height).coerceAtMost(0.75f)
    val scrim =
        Brush.verticalGradient(
            0f to Color.Transparent,
            titleStart to color.copy(alpha = 0.65f),
            0.75f to color.copy(alpha = 0.92f),
            1f to color,
        )
    onDrawBehind { if (!isWide(size, textEnd)) drawRect(scrim) }
}

@PreviewLightDark
@Composable
private fun SeerrHeroPreview() {
    FindroidTheme {
        SeerrHero(
            media = dummySeerrMedia.copy(title = "A very long title that needs several lines"),
            safePadding = SafePadding(0.dp, 0.dp, 0.dp, 0.dp),
        ) {
            SeerrFacts(media = dummySeerrMedia, runtimeMinutes = 33)
        }
    }
}
