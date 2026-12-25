package dev.jdtech.jellyfin.seerr.presentation.discover

import androidx.annotation.StringRes
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrMedia

data class DiscoverState(
    val isLoading: Boolean = false,
    val sections: List<DiscoverSection> = emptyList(),
    val error: UiText? = null,
)

data class DiscoverSection(@param:StringRes val title: Int, val items: List<SeerrMedia>)
