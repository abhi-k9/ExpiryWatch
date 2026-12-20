package io.github.abhik9.expirywatch

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import okhttp3.OkHttpClient

/**
 * Android creates this object once per process, including starts triggered by background work.
 * [AppStartup] starts the process-wide observers. WorkManager asks this provider for the Hilt
 * worker factory so it can construct workers with injected repositories when no activity is open.
 */
@HiltAndroidApp
class ExpiryWatchApplication :
    Application(),
    Configuration.Provider,
    SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var okHttpClient: OkHttpClient

    @Inject lateinit var appStartup: AppStartup

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        appStartup.start()
    }

    /** Product images load through the app's OkHttp client, sharing its connection pool. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components {
            // A catalog redirect must not bypass the image host check in ProductImage.
            val images = okHttpClient.newBuilder().followRedirects(false).build()
            add(OkHttpNetworkFetcherFactory(callFactory = { images }))
        }
        .crossfade(true)
        .build()
}
