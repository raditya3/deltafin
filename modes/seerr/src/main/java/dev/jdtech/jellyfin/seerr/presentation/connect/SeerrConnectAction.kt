package dev.jdtech.jellyfin.seerr.presentation.connect

import dev.jdtech.jellyfin.seerr.domain.SeerrAccountType

sealed interface SeerrConnectAction {
    data class OnConnectClick(val address: String) : SeerrConnectAction

    data class OnLoginClick(
        val username: String,
        val password: String,
        val accountType: SeerrAccountType,
    ) : SeerrConnectAction

    data object OnChangeAddressClick : SeerrConnectAction

    data object OnDisconnectClick : SeerrConnectAction

    data object OnBackClick : SeerrConnectAction
}
