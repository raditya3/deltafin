package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.SafePadding
import dev.jdtech.jellyfin.presentation.utils.parallaxLayoutModifier
import dev.jdtech.jellyfin.seerr.R as SeerrR
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia
import dev.jdtech.jellyfin.seerr.presentation.discover.DiscoverSection
import dev.jdtech.jellyfin.seerr.presentation.discover.FeaturedMedia

/**
 * A few titles to swipe through. It doesn't move by itself, because every title loads a large
 * image, which costs data and battery.
 */
@Composable
fun SeerrFeatured(
    featured: List<FeaturedMedia>,
    safePadding: SafePadding,
    listState: LazyListState,
    onMediaClick: (SeerrMedia) -> Unit,
) {
    val pagerState = rememberPagerState { featured.size }

    Column {
        HorizontalPager(
            state = pagerState,
            verticalAlignment = Alignment.Bottom,
            key = { featured[it].key },
        ) { page ->
            FeaturedTitle(featured[page], safePadding, listState) {
                onMediaClick(featured[page].media)
            }
        }
        if (featured.size > 1) PageDots(pagerState)
    }
}

@Composable
private fun FeaturedTitle(
    featured: FeaturedMedia,
    safePadding: SafePadding,
    listState: LazyListState,
    onClick: () -> Unit,
) {
    val media = featured.media
    SeerrHero(
        media = media,
        safePadding = safePadding,
        modifier = Modifier.clickable(onClick = onClick),
        artworkModifier = Modifier.parallaxLayoutModifier(listState, rate = 2),
        reason = featured.section.text(),
    ) {
        SeerrFacts(media = media)
        if (media.overview.isNotBlank()) {
            Text(
                text = media.overview,
                overflow = TextOverflow.Ellipsis,
                maxLines = 2,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SeerrButton(
            text = stringResource(SeerrR.string.seerr_view_details),
            onClick = onClick,
            icon = CoreR.drawable.ic_info,
        )
    }
}

/** Shows that there is more at the side. */
@Composable
private fun PageDots(pagerState: PagerState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement =
            Arrangement.spacedBy(
                MaterialTheme.spacings.small,
                Alignment.CenterHorizontally,
            ),
    ) {
        repeat(pagerState.pageCount) { page ->
            val color =
                if (page == pagerState.currentPage) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant
            Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
        }
    }
}

@Composable
internal fun DiscoverSection.text(): String =
    titleArgument?.let { stringResource(title, it) } ?: stringResource(title)
