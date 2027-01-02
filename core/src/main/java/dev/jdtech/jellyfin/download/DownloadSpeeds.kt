package dev.jdtech.jellyfin.download

import android.content.Context
import android.os.SystemClock
import androidx.work.NetworkType
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import org.jellyfin.sdk.model.api.MediaStreamType
import timber.log.Timber

/**
 * What a speed depends on.
 *
 * @property isLarge The server needs several times as long to make a 4K video smaller. Always false
 *   for an original, where only the amount of bytes matters.
 */
data class SpeedKey(
    val serverId: String,
    val isMetered: Boolean,
    val quality: DownloadQuality,
    val isLarge: Boolean,
) {
    override fun toString() = "$serverId|$isMetered|$quality|$isLarge"
}

/** @property amount Bytes of an original, or seconds of a video that the server makes smaller. */
data class MeasuredSpeed(val amount: Double, val seconds: Double)

/** How long a download will take, as far as earlier ones tell it. */
data class DownloadEstimates(
    private val serverId: String? = null,
    private val isMetered: Boolean = false,
    private val speeds: Map<String, MeasuredSpeed> = emptyMap(),
) {
    /** For the whole video, without waiting for other downloads. Null when unknown. */
    fun millis(item: FindroidItem, plan: DownloadPlan): Long? {
        val source = item.sources.find { it.id == plan.sourceId } ?: return null
        val video = source.mediaStreams.firstOrNull { it.type == MediaStreamType.VIDEO }
        val key =
            SpeedKey(
                serverId = serverId ?: return null,
                isMetered = isMetered,
                quality = plan.quality,
                isLarge = plan.isConverted && isLargeVideo(video?.width, video?.height),
            )
        val amount =
            if (plan.isConverted) source.runtime(item) / DownloadQuality.TICKS_PER_SECOND
            else plan.bytes
        val speed = speeds["$key"] ?: return null
        if (amount <= 0) return null
        return (amount * speed.seconds / speed.amount * 1000).roundToLong()
    }
}

/** Everything above Full HD. */
internal fun isLargeVideo(width: Int?, height: Int?): Boolean =
    (width ?: 0) > 2000 || (height ?: 0) > 1200

/**
 * Remembers how fast downloads were. Nothing is asked from the server for it.
 *
 * It's a file of its own, because the settings are part of backups, and another phone can be faster
 * or slower.
 */
@Singleton
class DownloadSpeeds
@Inject
constructor(
    @ApplicationContext context: Context,
    private val appPreferences: AppPreferences,
    private val conditions: DownloadConditions,
    private val networkMonitor: NetworkMonitor,
) {
    private val file by lazy { File(context.noBackupFilesDir, "download_speeds") }
    private val speeds by lazy { MutableStateFlow(read()) }

    /** For the current server, and the network on which the next download will run. */
    fun observe(): Flow<DownloadEstimates> = flow {
        emitAll(
            combine(networkMonitor.status, speeds) { network, speeds ->
                DownloadEstimates(
                    serverId = appPreferences.getValue(appPreferences.currentServer),
                    // It will wait for Wi-Fi otherwise
                    isMetered =
                        network.isMetered &&
                            conditions.requiredNetworkType != NetworkType.UNMETERED,
                    speeds = speeds,
                )
            },
        )
    }
        .flowOn(Dispatchers.IO)

    /** Call it when a download starts or continues, its speed is stored from time to time. */
    suspend fun measure(
        serverId: String,
        quality: DownloadQuality,
        isLarge: Boolean = false,
    ): SpeedMeasurement {
        val key = SpeedKey(serverId, networkMonitor.status.first().isMetered, quality, isLarge)
        return SpeedMeasurement(
            previous = speeds.value["$key"],
            getMillis = SystemClock::elapsedRealtime,
            onMeasured = { store(key, it) },
        )
    }

    @Synchronized
    private fun store(key: SpeedKey, speed: MeasuredSpeed) {
        speeds.update { it + ("$key" to speed) }
        try {
            file.writeText(
                speeds.value.entries.joinToString("\n") { (key, speed) ->
                    "$key ${speed.amount} ${speed.seconds}"
                },
            )
        } catch (e: IOException) {
            // Only an estimate is missing then
            Timber.w(e)
        }
    }

    private fun read(): Map<String, MeasuredSpeed> =
        try {
            if (file.exists()) file.readLines().mapNotNull(::parse).toMap() else emptyMap()
        } catch (e: IOException) {
            Timber.w(e)
            emptyMap()
        }

    private fun parse(line: String): Pair<String, MeasuredSpeed>? {
        val parts = line.split(' ')
        val amount = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
        val seconds = parts.getOrNull(2)?.toDoubleOrNull() ?: return null
        return (parts[0] to MeasuredSpeed(amount, seconds)).takeIf { amount > 0 && seconds > 0 }
    }
}

/**
 * The speed of one download until it is finished or interrupted, together with what was measured
 * before. The last minutes count most, because a server or network can change.
 */
class SpeedMeasurement(
    previous: MeasuredSpeed?,
    private val getMillis: () -> Long,
    private val onMeasured: (MeasuredSpeed) -> Unit,
) {
    private val previous =
        previous?.let {
            val part = minOf(1.0, MAX_PREVIOUS_SECONDS / it.seconds)
            MeasuredSpeed(it.amount * part, it.seconds * part)
        } ?: MeasuredSpeed(0.0, 0.0)

    private var startAmount = 0.0
    private var startMillis: Long? = null
    private var lastAmount: Double? = null
    private var lastMillis = 0L
    private var storedMillis = 0L

    /** @param amount Everything that is on the device, in the unit of [MeasuredSpeed.amount]. */
    fun update(amount: Double) {
        val last = lastAmount
        if (amount == last) return
        val now = getMillis()
        lastAmount = amount
        val start = startMillis
        // The time until the first bytes isn't the speed. Android could also have frozen the app
        if (last == null || amount < last) {
            startMillis = null
            return
        }
        if (start == null || now - lastMillis > MAX_BREAK_MILLIS) {
            startAmount = amount
            startMillis = now
            lastMillis = now
            storedMillis = now
            return
        }
        lastMillis = now
        if (now - storedMillis < STORE_INTERVAL_MILLIS) return
        storedMillis = now
        onMeasured(
            MeasuredSpeed(
                amount = previous.amount + amount - startAmount,
                seconds = previous.seconds + (now - start) / 1000.0,
            ),
        )
    }

    private companion object {
        const val MAX_PREVIOUS_SECONDS = 600.0
        const val STORE_INTERVAL_MILLIS = 10_000L
        /** Longer than any connection waits for an answer. */
        const val MAX_BREAK_MILLIS = 200_000L
    }
}
