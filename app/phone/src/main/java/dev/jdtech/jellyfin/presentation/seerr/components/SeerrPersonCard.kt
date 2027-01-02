package dev.jdtech.jellyfin.presentation.seerr.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.seerr.domain.SeerrPerson

private const val PLACEHOLDERS = 6

/** Actors to choose from. Keeps the space for them while [people] is null. */
@Composable
fun SeerrPersonRow(
    title: String,
    people: List<SeerrPerson>?,
    padding: PaddingValues,
    onPersonClick: (SeerrPerson) -> Unit,
) {
    if (people == null) {
        SeerrRow(title, List(PLACEHOLDERS) { it }, { it }, padding) { SeerrPersonCard(null) {} }
        return
    }
    SeerrRow(title, people, { it.id }, padding) { person ->
        SeerrPersonCard(person, onClick = { onPersonClick(person) })
    }
}

/** Round, so that people aren't confused with titles. Empty if the [person] isn't known yet. */
@Composable
private fun SeerrPersonCard(person: SeerrPerson?, onClick: () -> Unit) {
    Column(
        modifier =
            Modifier.width(96.dp)
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = person != null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SeerrPortrait(person?.imageUrl, size = 88.dp)
        Spacer(modifier = Modifier.height(MaterialTheme.spacings.extraSmall))
        Text(
            text = person?.name.orEmpty(),
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            maxLines = 2,
            // All rows are equally high, also with short names or while they are loaded
            minLines = 2,
            style = MaterialTheme.typography.labelLarge,
        )
        person
            ?.role
            ?.takeIf { it.isNotBlank() }
            ?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 1,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
    }
}

@Composable
fun SeerrPortrait(imageUrl: String?, size: Dp, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(artworkPlaceholder()),
        contentAlignment = Alignment.Center,
    ) {
        // The picture covers it
        Icon(
            painter = painterResource(CoreR.drawable.ic_user),
            contentDescription = null,
            modifier = Modifier.size(size / 3),
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            // The face is in the upper part
            alignment = Alignment.TopCenter,
            contentScale = ContentScale.Crop,
        )
    }
}

@PreviewLightDark
@Composable
private fun SeerrPersonRowPreview() {
    FindroidTheme {
        Column {
            SeerrPersonRow("Cast", dummySeerrPeople, PaddingValues(24.dp), onPersonClick = {})
            SeerrPersonRow("Loading", null, PaddingValues(24.dp), onPersonClick = {})
        }
    }
}
