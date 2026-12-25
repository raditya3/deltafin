package dev.jdtech.jellyfin.seerr.presentation.connect

import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.seerr.domain.SeerrConnection

data class SeerrConnectState(
    val isLoading: Boolean = false,
    /** Null when not connected. */
    val connectedAddress: String? = null,
    /** Set when the user has to enter a password. */
    val login: SeerrConnection.NeedsPassword? = null,
    val error: UiText? = null,
)
