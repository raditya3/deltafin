package dev.jdtech.jellyfin.repository

import java.util.UUID
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Tells the screen below the player when the new position is stored. That's only after the player
 * is closed, so loading the item again when the screen is visible would be too early.
 */
class PlaybackStops {
    private val _items =
        MutableSharedFlow<UUID>(
            extraBufferCapacity = 8,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
    val items = _items.asSharedFlow()

    fun report(itemId: UUID) {
        _items.tryEmit(itemId)
    }
}
