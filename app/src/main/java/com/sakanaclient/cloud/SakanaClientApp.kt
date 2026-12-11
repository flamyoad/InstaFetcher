package com.sakanaclient.cloud

import android.app.Application
import androidx.work.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.sakanaclient.cloud.data.remote.xiaohongshu.XiaohongshuLinks
import com.sakanaclient.cloud.di.appModule
import okhttp3.OkHttpClient
import okhttp3.Request
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

class SakanaClientApp : Application(), Configuration.Provider, ImageLoaderFactory {

    override fun onCreate() {
        super.onCreate()
        
        startKoin {
            androidLogger()
            androidContext(this@SakanaClientApp)
            workManagerFactory()
            modules(appModule)
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .build()

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient {
                OkHttpClient.Builder()
                    .addInterceptor { chain ->
                        val originalRequest = chain.request()
                        val referrer = XiaohongshuLinks.mediaReferrer(originalRequest.url.toString())
                        val newRequest: Request = originalRequest.newBuilder()
                            .header("User-Agent", referrer?.let { XiaohongshuLinks.MOBILE_USER_AGENT }
                                ?: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                            .header("Accept", "image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8")
                            .header("Referer", referrer ?: "https://www.instagram.com/")
                            .build()
                        chain.proceed(newRequest)
                    }
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
