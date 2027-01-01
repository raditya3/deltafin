package dev.jdtech.jellyfin.download

import android.system.ErrnoException
import android.system.OsConstants
import dev.jdtech.jellyfin.models.DownloadError
import java.io.IOException
import timber.log.Timber

/** After this many attempts something that could be temporary is considered to be permanent. */
internal const val MAX_DOWNLOAD_ATTEMPTS = 5

/** The result of processing one part of a download. */
sealed interface DownloadStep {
    data object Done : DownloadStep

    /** The server could not be reached. */
    data object ConnectionLost : DownloadStep

    /** The server had a problem with this part. */
    data object TryLater : DownloadStep

    /** The server is still preparing it, which must not hold up the video. */
    data object NotReady : DownloadStep

    data class Failed(val error: DownloadError) : DownloadStep
}

internal fun TransferResult.toStep(): DownloadStep =
    when (this) {
        is TransferResult.Completed -> DownloadStep.Done
        is TransferResult.ConnectionLost -> {
            Timber.w(cause, "Connection lost during download")
            DownloadStep.ConnectionLost
        }
        is TransferResult.ServerError -> DownloadStep.TryLater
        is TransferResult.Rejected -> DownloadStep.Failed(DownloadError.SERVER_REJECTED)
        is TransferResult.StorageError -> {
            Timber.e(cause)
            DownloadStep.Failed(cause.toStorageError())
        }
    }

internal fun IOException.toStorageError(): DownloadError {
    val causes = generateSequence<Throwable>(this) { it.cause }
    val errno = causes.firstNotNullOfOrNull { (it as? ErrnoException)?.errno }
    return if (
        errno == OsConstants.ENOSPC ||
            errno == OsConstants.EDQUOT ||
            causes.any { it is StorageFullException }
    ) {
        DownloadError.STORAGE_FULL
    } else {
        DownloadError.STORAGE_UNAVAILABLE
    }
}
