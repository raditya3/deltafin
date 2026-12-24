package dev.jdtech.jellyfin.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

@Singleton
class BatteryMonitor @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)

    /** Emits the current status right away, because the broadcast is sticky. */
    val status: Flow<BatteryStatus> =
        callbackFlow {
                val receiver =
                    object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            trySend(intent.toBatteryStatus())
                        }
                    }
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    filter,
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                awaitClose { context.unregisterReceiver(receiver) }
            }
            .conflate()
            .distinctUntilChanged()

    fun getStatus(): BatteryStatus {
        val intent =
            ContextCompat.registerReceiver(
                context,
                null,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        return intent.toBatteryStatus()
    }

    private fun Intent?.toBatteryStatus(): BatteryStatus {
        // Devices without a battery, these always have power
        if (this == null || !getBooleanExtra(BatteryManager.EXTRA_PRESENT, true)) {
            return BatteryStatus(level = 100, isPlugged = true, isCharging = true)
        }
        val level = getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val isPlugged = getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        // Not the same as BATTERY_STATUS_CHARGING, because devices can stop charging at 80%
        val isDischarging =
            getIntExtra(BatteryManager.EXTRA_STATUS, -1) ==
                BatteryManager.BATTERY_STATUS_DISCHARGING
        return BatteryStatus(
            level = level * 100 / scale,
            isPlugged = isPlugged,
            isCharging = isPlugged && !isDischarging,
        )
    }
}
