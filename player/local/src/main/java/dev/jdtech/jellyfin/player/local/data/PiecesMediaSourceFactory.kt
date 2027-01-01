package dev.jdtech.jellyfin.player.local.data

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/** Plays converted downloads with [PiecesDataSource], and everything else with [other]. */
@OptIn(UnstableApi::class)
class PiecesMediaSourceFactory(context: Context, private val other: MediaSource.Factory) :
    MediaSource.Factory {
    private val pieces =
        DefaultMediaSourceFactory(context)
            .setDataSourceFactory(PiecesDataSource.Factory(DefaultDataSource.Factory(context)))
            .setLoadErrorHandlingPolicy(PiecesErrorPolicy())

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val isPieces = PiecesDataSource.isPieces(mediaItem.localConfiguration?.uri)
        return (if (isPieces) pieces else other).createMediaSource(mediaItem)
    }

    override fun getSupportedTypes(): IntArray = other.supportedTypes

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider) = apply {
        other.setDrmSessionManagerProvider(provider)
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy) = apply {
        other.setLoadErrorHandlingPolicy(policy)
    }
}

/**
 * Keeps trying to load a piece that is not downloaded yet, see [LocalFirstErrorPolicy]. Streamed
 * videos ask for the number of retries before there is an error, so it can't depend on it.
 */
@OptIn(UnstableApi::class)
internal class PiecesErrorPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getMinimumLoadableRetryCount(dataType: Int): Int = Int.MAX_VALUE

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        when {
            loadErrorInfo.exception is NotDownloadedException ->
                if (loadErrorInfo.errorCount <= MAX_FAST_RETRIES) 1_000 else 5_000
            loadErrorInfo.errorCount > MAX_OTHER_RETRIES -> C.TIME_UNSET
            else -> super.getRetryDelayMsFor(loadErrorInfo)
        }

    private companion object {
        const val MAX_FAST_RETRIES = 10
        const val MAX_OTHER_RETRIES = 3
    }
}
