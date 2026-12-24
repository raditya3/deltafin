package dev.jdtech.jellyfin.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.download.AndroidBatteryMonitor
import dev.jdtech.jellyfin.download.AndroidNetworkMonitor
import dev.jdtech.jellyfin.download.BatteryMonitor
import dev.jdtech.jellyfin.download.DownloadPartProcessor
import dev.jdtech.jellyfin.download.JellyfinPartProcessor
import dev.jdtech.jellyfin.download.NetworkMonitor
import dev.jdtech.jellyfin.utils.Downloader
import dev.jdtech.jellyfin.utils.DownloaderImpl

@Module
@InstallIn(SingletonComponent::class)
interface DownloaderModule {
    @Binds fun bindDownloader(downloader: DownloaderImpl): Downloader

    @Binds fun bindPartProcessor(processor: JellyfinPartProcessor): DownloadPartProcessor

    @Binds fun bindBatteryMonitor(batteryMonitor: AndroidBatteryMonitor): BatteryMonitor

    @Binds fun bindNetworkMonitor(networkMonitor: AndroidNetworkMonitor): NetworkMonitor
}
