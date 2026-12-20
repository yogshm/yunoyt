package com.yuno

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.memory.MemoryCache
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor

class YunoApplication : Application(), ImageLoaderFactory {

    /** The Shorts feed, players and bank: one per process, outliving any window. */
    val shorts by lazy { ShortsState(this, kotlinx.coroutines.MainScope()) }

    override fun onCreate() {
        super.onCreate()
        // Before anything that could crash, so its stack trace is kept (Settings › About › Crash report).
        CrashLog.install(this)
        // First: everything below may already word something (str()).
        AppLanguage.init(this)
        NewPipe.init(NewPipeDownloader.instance)
        // The iOS client only adds HLS livestream formats; Yuno plays VOD, so skip that request.
        YoutubeStreamExtractor.setFetchIosClient(false)
        ThemeSettings.init(this)
        ChannelColorSetting.init(this)
        com.yuno.engine.PlaybackEnginePreference.init(this)
        com.yuno.engine.RouteMemory.init(this)
        com.yuno.engine.MediaCacheManager.init(this)
        com.yuno.engine.FastDns.init(this)
        com.yuno.engine.FastDns.warmUpOnStartup()
        VideoCodecPreference.init(this)
        Onboarding.init(this)
        QualityPreference.init(this)
        PlaybackSpeed.init(this)
        HighQualityAudio.init(this)
        OriginalAudioLock.init(this)
        StableVolume.init(this)
        AmbientMode.init(this)
        ShowDislikeCounts.init(this)
        com.yuno.music.AudioEffectsManager.init(this)
        com.yuno.music.MusicHistoryStore.init(this)
        MusicAudioSettings.init(this)
        AutoCaptionsOnMute.init(this)
        AutoplayEnabled.init(this)
        PlayerControls.init(this)
        FullscreenZoom.init(this)
        MiniPlayerSize.init(this)
        SeekStep.init(this)
        ChaptersStayOpen.init(this)
        AutoPip.init(this)
        CaptionSettings.init(this)
        CaptionTranslator.refresh()
        SearchHistory.init(this)
        ResumeStore.init(this)
        WatchHistorySettings.init(this)
        WatchHistory.init(this)
        SavedSession.init(this)
        Account.init(this)
        Bells.init(this)
        NewVideos.schedule(this)
        SponsorBlock.init(this)
        ShortsSetting.init(this)
        ShortsBank.init(this)
        com.yuno.update.AppUpdater.init(this)
        // Stream URLs are bound to the network they were fetched on: forget them on a switch.
        getSystemService(android.net.ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : android.net.ConnectivityManager.NetworkCallback() {
                private var last: android.net.Network? = null
                override fun onAvailable(network: android.net.Network) {
                    if (last != null && last != network) {
                        StreamCache.invalidateAll()
                        com.yuno.engine.SabrCache.invalidateAll()
                        com.yuno.engine.RouteMemory.clearCooldowns()
                    }
                    last = network
                }
            },
        )
    }

    // Shared Coil loader tuned for steady 120Hz scrolling: GPU hardware bitmaps, RGB_565 (half RAM),
    // skip redundant cache-header revalidation, 25% RAM cache, 100MB disk cache, crisp 120ms crossfade.
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(Net.client.newBuilder().dns(com.yuno.engine.FastDns).build())
        .crossfade(120)
        .allowHardware(true)
        .allowRgb565(true)
        .respectCacheHeaders(false)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache {
            coil.disk.DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache"))
                .maxSizeBytes(100L * 1024L * 1024L)
                .build()
        }
        .build()
}