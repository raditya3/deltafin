package dev.jdtech.jellyfin.download

import androidx.work.NetworkType
import dev.jdtech.jellyfin.models.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadWaitReasonTest {
    private val wifi = NetworkStatus(isConnected = true)
    private val mobile = NetworkStatus(isConnected = true, isMetered = true)
    private val roaming = mobile.copy(isRoaming = true)
    private val offline = NetworkStatus(isConnected = false)

    private fun reason(
        state: DownloadState = DownloadState.WAITING,
        network: NetworkStatus = wifi,
        type: NetworkType = NetworkType.UNMETERED,
        isBatteryLow: Boolean = false,
    ) = DownloadWaitReason.of(state, network, type, isBatteryLow)

    @Test
    fun `only waiting downloads have a reason`() {
        for (state in listOf(DownloadState.RUNNING, DownloadState.PAUSED, DownloadState.FAILED)) {
            assertNull(reason(state = state, network = offline, isBatteryLow = true))
        }
    }

    @Test
    fun `a queued download can be waiting for another download`() {
        assertNull(reason(state = DownloadState.QUEUED))
        assertEquals(DownloadWaitReason.RETRY, reason(state = DownloadState.WAITING))
    }

    @Test
    fun `network is checked against the settings`() {
        assertEquals(DownloadWaitReason.NETWORK, reason(network = offline))
        assertEquals(DownloadWaitReason.WIFI, reason(network = mobile))
        assertEquals(
            DownloadWaitReason.WIFI,
            reason(network = roaming, type = NetworkType.NOT_ROAMING),
        )
        assertNull(reason(DownloadState.QUEUED, network = mobile, type = NetworkType.NOT_ROAMING))
        assertNull(reason(DownloadState.QUEUED, network = roaming, type = NetworkType.CONNECTED))
    }

    @Test
    fun `network comes before battery because it can't be skipped`() {
        assertEquals(DownloadWaitReason.NETWORK, reason(network = offline, isBatteryLow = true))
        assertEquals(DownloadWaitReason.BATTERY, reason(isBatteryLow = true))
    }
}
