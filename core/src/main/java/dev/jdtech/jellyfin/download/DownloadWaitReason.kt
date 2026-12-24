package dev.jdtech.jellyfin.download

import androidx.work.NetworkType
import dev.jdtech.jellyfin.models.DownloadState

enum class DownloadWaitReason {
    NETWORK,
    WIFI,
    BATTERY,
    /** Nothing has to change, the download continues after a while. */
    RETRY;

    companion object {
        /** Returns null when the download is not waiting, or only for other downloads. */
        fun of(
            state: DownloadState,
            network: NetworkStatus,
            requiredNetworkType: NetworkType,
            isBatteryLow: Boolean,
        ): DownloadWaitReason? {
            if (state != DownloadState.QUEUED && state != DownloadState.WAITING) return null
            return when {
                !network.isConnected -> NETWORK
                !network.meets(requiredNetworkType) -> WIFI
                isBatteryLow -> BATTERY
                state == DownloadState.WAITING -> RETRY
                else -> null
            }
        }
    }
}
