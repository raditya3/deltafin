package dev.jdtech.jellyfin.player.local.data

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Keeps trying to load a part that is not downloaded yet. After an error the player would not even
 * play what is available, for example when the user goes back a few seconds.
 */
@OptIn(UnstableApi::class)
class LocalFirstErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    @Volatile private var isPartMissing = false

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val exception = loadErrorInfo.exception
        isPartMissing = exception is NotDownloadedException
        // Without a server this only checks if the download has continued
        return when {
            !isPartMissing || exception.cause != null -> super.getRetryDelayMsFor(loadErrorInfo)
            loadErrorInfo.errorCount <= MAX_FAST_RETRIES -> LOCAL_RETRY_DELAY_MILLIS
            // The video is probably paused, that can take a long time
            else -> SLOW_LOCAL_RETRY_DELAY_MILLIS
        }
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        if (isPartMissing) Int.MAX_VALUE else super.getMinimumLoadableRetryCount(dataType)

    private companion object {
        const val MAX_FAST_RETRIES = 10
        const val LOCAL_RETRY_DELAY_MILLIS = 1_000L
        const val SLOW_LOCAL_RETRY_DELAY_MILLIS = 5_000L
    }
}
