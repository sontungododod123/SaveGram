package com.savegram.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.savegram.app.data.GalleryThumbs
import com.savegram.app.data.extractor.YtDlpFallbackExtractor
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.repository.SettingsRepository
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@HiltAndroidApp
class SaveGramApp : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var client: Lazy<OkHttpClient>
    @Inject lateinit var settings: SettingsRepository

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        AppLog.init(File(filesDir, "logs"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope.launch(Dispatchers.IO) { YtDlpFallbackExtractor.cleanupOrphanedCookieFiles(cacheDir) }
        scope.launch {
            settings.settings.collect {
                AppLog.enabled = it.debugLog
                if (!it.debugLog) AppLog.clear()
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            add(OkHttpNetworkFetcherFactory(callFactory = { client.get() }))
            add(GalleryThumbs(context))
            add(VideoFrameDecoder.Factory())
        }
        .crossfade(120)
        .build()
}
