package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.domain.SeerrGenre
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia

private const val POSTER = 2f / 3f
private const val BACKDROP = 16f / 9f

/** Only the poster, which nearly always contains the title. */
@Composable
fun SeerrPosterCard(media: SeerrMedia, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ArtworkCard(media, media.posterUrl, POSTER, onClick, modifier) {
        // The poster covers it. Also read by screen readers
        Text(
            text = media.title,
            modifier = Modifier.align(Alignment.Center).padding(MaterialTheme.spacings.small),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 4,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

/** The poster with the title and the year on it, to find the right one of several. */
@Composable
fun SeerrSearchCard(media: SeerrMedia, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ArtworkCard(media, media.posterUrl, POSTER, onClick, modifier, above = { CardTitle(media) })
}

/** A wide picture with the title on it. */
@Composable
fun SeerrWideCard(media: SeerrMedia, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ArtworkCard(
        media,
        media.backdropUrl ?: media.posterUrl,
        BACKDROP,
        onClick,
        modifier,
        above = { CardTitle(media) },
    )
}

/** The name of a genre on a picture of one of its titles. */
@Composable
fun SeerrGenreCard(genre: SeerrGenre, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .aspectRatio(BACKDROP)
                .clip(MaterialTheme.shapes.small)
                .background(artworkPlaceholder())
                .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = genre.backdropUrl,
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        Box(modifier = Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.55f)))
        Text(
            text = genre.name,
            modifier = Modifier.padding(MaterialTheme.spacings.small),
            color = Color.White,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
private fun ArtworkCard(
    media: SeerrMedia,
    url: String?,
    ratio: Float,
    onClick: () -> Unit,
    modifier: Modifier,
    above: @Composable BoxScope.() -> Unit = {},
    below: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier =
            modifier
                .aspectRatio(ratio)
                .clip(MaterialTheme.shapes.small)
                .background(artworkPlaceholder())
                .clickable(onClick = onClick),
    ) {
        below()
        AsyncImage(
            model = url,
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
        )
        above()
        media.status?.let { status ->
            SeerrStatusBadge(
                status = status,
                modifier =
                    Modifier.align(Alignment.TopEnd).padding(MaterialTheme.spacings.extraSmall),
            )
        }
    }
}

@Composable
private fun BoxScope.CardTitle(media: SeerrMedia) {
    Column(
        modifier =
            Modifier.align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.4f to Color.Black.copy(alpha = 0.6f),
                        1f to Color.Black.copy(alpha = 0.85f),
                    ),
                )
                .padding(
                    start = MaterialTheme.spacings.small,
                    top = MaterialTheme.spacings.large,
                    end = MaterialTheme.spacings.small,
                    bottom = MaterialTheme.spacings.small,
                ),
    ) {
        Text(
            text = media.title,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            overflow = TextOverflow.Ellipsis,
            maxLines = 3,
            style = MaterialTheme.typography.titleSmall,
        )
        media.year?.let {
            Text(
                text = it,
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@PreviewLightDark
@Composable
private fun SeerrMediaCardPreview() {
    FindroidTheme {
        Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
            SeerrPosterCard(dummySeerrMedia, onClick = {}, modifier = Modifier.width(112.dp))
            SeerrSearchCard(dummySeerrMedia, onClick = {}, modifier = Modifier.width(112.dp))
            SeerrWideCard(dummySeerrMedia, onClick = {}, modifier = Modifier.width(260.dp))
        }
    }
}
