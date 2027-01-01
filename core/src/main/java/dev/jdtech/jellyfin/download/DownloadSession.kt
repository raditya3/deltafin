package dev.jdtech.jellyfin.download

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.ServerDatabaseDao
import dev.jdtech.jellyfin.repository.JellyfinRepository
import dev.jdtech.jellyfin.repository.JellyfinRepositoryImpl
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.util.UUID
import javax.inject.Inject

/**
 * The connection with one server, as one user.
 *
 * @property audioLanguage What the user prefers, a converted video has only one.
 */
class DownloadSession(
    val api: JellyfinApi,
    val repository: JellyfinRepository,
    val audioLanguage: String? = null,
) {
    val baseUrl = repository.getBaseUrl().trimEnd('/')
}

/**
 * The user can switch to another server or to offline mode while there are still downloads in the
 * queue, therefore the shared api can't be used for downloads.
 */
class DownloadSessionFactory
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val database: ServerDatabaseDao,
    private val appPreferences: AppPreferences,
) {
    /** Returns null when the server or user has been removed. */
    suspend fun create(serverId: String, userId: UUID): DownloadSession? {
        val address = database.getServerCurrentAddress(serverId) ?: return null
        val user = database.getUser(userId) ?: return null
        val api =
            JellyfinApi(
                androidContext = context,
                // Nobody is waiting for this, and a slow connection is not a lost connection
                requestTimeout =
                    maxOf(
                        appPreferences.getValue(appPreferences.requestTimeout),
                        MIN_REQUEST_TIMEOUT_MILLIS,
                    ),
                connectTimeout = appPreferences.getValue(appPreferences.connectTimeout),
                socketTimeout = appPreferences.getValue(appPreferences.socketTimeout),
            )
        api.api.update(baseUrl = address.address, accessToken = user.accessToken)
        api.userId = user.id
        return DownloadSession(
            api = api,
            repository = JellyfinRepositoryImpl(context, api, database, appPreferences),
            audioLanguage = appPreferences.getValue(appPreferences.preferredAudioLanguage),
        )
    }

    private companion object {
        const val MIN_REQUEST_TIMEOUT_MILLIS = 5 * 60 * 1000L
    }
}
