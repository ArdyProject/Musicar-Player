package com.musicar.player

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.musicar.player.data.PreferencesManager
import com.musicar.player.util.AudioCoverFetcher

class MusicarApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        PreferencesManager.init(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(AudioCoverFetcher.Factory(applicationContext))
            }
            .crossfade(true)
            .build()
    }
}
