package com.instaflow.hasyim56

import android.app.Application
import android.util.Log
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56ChaquopyRuntime
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.core.notification.DownloadNotificationHelper
import com.instaflow.hasyim56.ui.theme.ThemeSyncPrefs
import dagger.hilt.android.HiltAndroidApp
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class InstaFlowApp : Application(), Configuration.Provider, ImageLoaderFactory {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var notificationHelper: DownloadNotificationHelper

    override fun onCreate() {
        super.onCreate()
        runCatching {
            val savedTheme = ThemeSyncPrefs.getSavedTheme(this)
            ThemeSyncPrefs.applySystemNightMode(this, savedTheme)
        }.onFailure { InstaFlowLog.e("InstaFlowApp", "Failed applying initial theme mode", it) }
        runCatching { Hasyim56ChaquopyRuntime.ensureStarted(this) }
            .onFailure { InstaFlowLog.e("InstaFlowApp", "Failed to initialize Chaquopy runtime", it) }
        runCatching { notificationHelper.ensureChannels() }
            .onFailure { InstaFlowLog.e("InstaFlowApp", "Failed to create notification channels", it) }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .setMinimumLoggingLevel(if (BuildConfig.DEBUG) Log.DEBUG else Log.INFO)
            .build()

    override fun newImageLoader(): ImageLoader {
        val imageClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val req = chain.request().newBuilder()
                    .header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
                    )
                    .header("Referer", "https://www.instagram.com/")
                    .build()
                chain.proceed(req)
            }
            .build()

        return ImageLoader.Builder(this)
            .okHttpClient(imageClient)
            .crossfade(true)
            .build()
    }
}
