package dev.jdtech.jellyfin.download

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import timber.log.Timber

/** Processes the queue as long as the battery allows it, for everything that can be scheduled. */
@Singleton
class DownloadRunner
@Inject
constructor(
    private val gate: DownloadGate,
    private val queue: DownloadQueue,
    private val scheduler: DownloadScheduler,
    private val conditions: DownloadConditions,
    private val cleaner: DownloadCleaner,
    private val batteryMonitor: BatteryMonitor,
    private val notifications: DownloadNotifications,
) {
    /** @param isContinuation if the battery was already good enough to start. */
    suspend fun run(isContinuation: Boolean): DownloadQueue.Outcome =
        try {
            gate.withQueue { processWhileAllowed(isContinuation) }.also(::onOutcome)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Otherwise the downloads would only continue after the app is opened again
            Timber.e(e)
            DownloadQueue.Outcome.INTERRUPTED
        }

    private suspend fun processWhileAllowed(isContinuation: Boolean): DownloadQueue.Outcome {
        val status = batteryMonitor.getStatus()
        val rule = conditions.batteryRule
        val isAllowed = if (isContinuation) rule.canContinue(status) else rule.canStart(status)
        if (!isAllowed) return DownloadQueue.Outcome.LOW_BATTERY

        scheduler.stopWaitingForBattery()
        cleaner.awaitFinished()

        // The first outcome cancels the other flow, and waits until the position is saved
        return try {
            merge(
                    flow { emit(queue.process()) },
                    batteryMonitor.status
                        .onEach { if (it.isCharging) conditions.resetIgnoreBattery() }
                        .filterNot { conditions.batteryRule.canContinue(it) }
                        .map { DownloadQueue.Outcome.LOW_BATTERY },
                )
                .first()
        } finally {
            notifications.cancelProgress()
        }
    }

    private fun onOutcome(outcome: DownloadQueue.Outcome) {
        when (outcome) {
            DownloadQueue.Outcome.FINISHED -> {
                notifications.cancelStopped()
                conditions.resetIgnoreBattery()
            }
            DownloadQueue.Outcome.LOW_BATTERY ->
                scheduler.waitForBattery(batteryMonitor.getStatus())
            else -> Unit
        }
    }

    companion object {
        /** Gives an unstable connection a moment to recover. */
        const val RETRY_DELAY_MILLIS = 15_000L
    }
}
