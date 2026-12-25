package dev.jdtech.jellyfin.seerr.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.api.JellyfinApi
import dev.jdtech.jellyfin.database.SeerrDao
import dev.jdtech.jellyfin.seerr.data.SeerrRepositoryImpl
import dev.jdtech.jellyfin.seerr.domain.SeerrRepository
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object SeerrModule {
    @Singleton
    @Provides
    fun provideSeerrRepository(
        jellyfinApi: JellyfinApi,
        database: SeerrDao,
        appPreferences: AppPreferences,
    ): SeerrRepository =
        SeerrRepositoryImpl(
            jellyfinApi = jellyfinApi,
            database = database,
            appPreferences = appPreferences,
            httpClient =
                OkHttpClient.Builder()
                    .connectTimeout(
                        appPreferences.getValue(appPreferences.connectTimeout),
                        TimeUnit.MILLISECONDS,
                    )
                    // Seerr asks other servers before it answers
                    .readTimeout(
                        appPreferences.getValue(appPreferences.requestTimeout),
                        TimeUnit.MILLISECONDS,
                    )
                    .build(),
        )
}
