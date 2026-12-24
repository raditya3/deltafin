package dev.jdtech.jellyfin.download

/**
 * @property level Between 0 and 100
 * @property isPlugged Connected to a charger, which does not have to be strong enough to charge
 * @property isCharging Connected to a charger, and not discharging
 */
data class BatteryStatus(val level: Int, val isPlugged: Boolean, val isCharging: Boolean)

/** Downloads are allowed while charging, or when there is enough battery left. */
data class BatteryRule(val allowOnBattery: Boolean, val minLevel: Int) {
    fun canStart(status: BatteryStatus): Boolean =
        status.isCharging || (allowOnBattery && status.level >= minLevel)

    /** Somewhat lower than the starting level, prevents starting and stopping all the time. */
    fun canContinue(status: BatteryStatus): Boolean =
        status.isCharging || (allowOnBattery && status.level > minLevel - MARGIN)

    private companion object {
        const val MARGIN = 5
    }
}
