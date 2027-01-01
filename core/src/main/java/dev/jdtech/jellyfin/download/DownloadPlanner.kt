package dev.jdtech.jellyfin.download

import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.models.DownloadQuality
import dev.jdtech.jellyfin.models.FindroidItem
import dev.jdtech.jellyfin.models.FindroidSource
import dev.jdtech.jellyfin.models.FindroidSourceType
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import timber.log.Timber

/**
 * What is downloaded of an item.
 *
 * @property bytes 0 when unknown, and an upper limit if the server converts the video.
 */
data class DownloadPlan(val sourceId: String, val quality: DownloadQuality, val bytes: Long) {
    val isConverted: Boolean
        get() = quality != DownloadQuality.ORIGINAL
}

/** Decides which file of an item is downloaded, and if the server has to make it smaller. */
@Singleton
class DownloadPlanner
@Inject
constructor(private val appPreferences: AppPreferences, private val jellyfinApi: JellyfinApi) {
    /** What the user has chosen last, also used for everything that is downloaded afterwards. */
    var preferredQuality: DownloadQuality
        get() = DownloadQuality.fromName(appPreferences.getValue(appPreferences.downloadQuality))
        set(value) = appPreferences.setValue(appPreferences.downloadQuality, value.name)

    /** The quality to offer to somebody who wants a smaller download. */
    val smallerQuality: DownloadQuality
        get() = preferredQuality.takeIf { it != DownloadQuality.ORIGINAL } ?: DownloadQuality.MEDIUM

    /** Who was asked about, and if the server converts videos for them. */
    @Volatile private var permission: Pair<UUID, Boolean>? = null

    /**
     * Asks the server once if it converts videos for this account. Until then it is assumed, the
     * download fails with an explanation if that is wrong.
     */
    suspend fun loadPermission() {
        val userId = jellyfinApi.userId ?: return
        if (permission?.first == userId) return
        try {
            val user = withContext(Dispatchers.IO) { jellyfinApi.userApi.getCurrentUser().content }
            user.policy?.let { permission = userId to it.enableVideoPlaybackTranscoding }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e)
        }
    }

    private val canConvert: Boolean
        get() = permission?.takeIf { it.first == jellyfinApi.userId }?.second ?: true

    /** Returns null if the item isn't on the server, for example in offline mode. */
    fun plan(item: FindroidItem, quality: DownloadQuality = preferredQuality): DownloadPlan? {
        val sources = item.sources.filter { it.type == FindroidSourceType.REMOTE }
        // A download has the same id as its source, other versions are not mixed with it
        val original = sources.firstOrNull() ?: return null
        if (quality == DownloadQuality.ORIGINAL) return original.asPlan()

        // Converting it takes time and quality, and it would hardly be smaller
        val smallEnough =
            sources
                .filter { it.isSameVideo(original, item) }
                .filter { it.bitrate(item) in 1..quality.bitrate * 3L / 2 }
                .maxByOrNull { it.bitrate(item) }
        return when {
            smallEnough != null -> smallEnough.asPlan()
            canConvert &&
                !original.isHdr &&
                original.runtime(item) >= DownloadQuality.TICKS_PER_SECOND ->
                DownloadPlan(original.id, quality, quality.maxBytes(original.runtime(item)))
            else -> original.asPlan()
        }
    }

    /**
     * What the user can have instead of [current] with one tap. Null if there is nothing else, or
     * if too much is downloaded already to start over.
     */
    fun findAlternative(
        item: FindroidItem,
        current: DownloadPlan,
        downloadedBytes: Long = 0,
        isFailed: Boolean = false,
    ): DownloadPlan? {
        val original = plan(item, DownloadQuality.ORIGINAL) ?: return null
        if (current.sourceId == original.sourceId && !current.isConverted) {
            val smaller = plan(item, smallerQuality) ?: return null
            val remainingBytes = current.bytes - downloadedBytes
            return smaller.takeIf { it != original && it.bytes * 3 < remainingBytes * 2 }
        }
        return original.takeIf { isFailed || downloadedBytes * 10 <= current.bytes }
    }

    /** Is used for the next downloads as well. */
    fun remember(item: FindroidItem, plan: DownloadPlan) {
        preferredQuality =
            if (plan == plan(item, DownloadQuality.ORIGINAL)) DownloadQuality.ORIGINAL
            else smallerQuality
    }

    private fun FindroidSource.asPlan() = DownloadPlan(id, DownloadQuality.ORIGINAL, size)

    private fun FindroidSource.runtime(item: FindroidItem): Long =
        runtimeTicks.takeIf { it > 0 } ?: item.runtimeTicks

    /** 0 when unknown. */
    private fun FindroidSource.bitrate(item: FindroidItem): Long {
        val seconds = runtime(item) / DownloadQuality.TICKS_PER_SECOND
        return if (seconds > 0) size * 8 / seconds else 0
    }

    /** Another version can be a longer cut of a film, which the user hasn't asked for. */
    private fun FindroidSource.isSameVideo(other: FindroidSource, item: FindroidItem): Boolean =
        id == other.id || abs(runtime(item) - other.runtime(item)) * 100 < other.runtime(item)

    /** Most servers don't correct the colors, the video would look pale. */
    private val FindroidSource.isHdr: Boolean
        get() =
            mediaStreams
                .firstOrNull { it.type == MediaStreamType.VIDEO }
                ?.videoRangeType
                .let { it != null && it != VideoRangeType.SDR && it != VideoRangeType.UNKNOWN }
}
