package dev.jdtech.jellyfin.repository

import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import timber.log.Timber

/** Loads downloaded items from the device when the server can't be reached. */
class LocalFallback(
    private val repository: JellyfinRepository,
    private val offlineRepository: JellyfinRepositoryOfflineImpl,
) {
    /** Only what is on the device, for showing it while the server has not answered yet. */
    suspend fun <T> loadFromDevice(block: suspend (JellyfinRepository) -> T): T =
        block(offlineRepository)

    /** [block] can be called twice, the second time with the repository for offline mode. */
    suspend fun <T> load(block: suspend (JellyfinRepository) -> T): T {
        return try {
            block(repository)
        } catch (e: ApiClientException) {
            if (e is InvalidStatusException && e.status < 500) throw e
            Timber.w(e, "The server is not available, trying the downloads")
            // Not downloaded, so the original problem is the one to show
            runCatching { block(offlineRepository) }.getOrElse { throw e }
        }
    }
}
