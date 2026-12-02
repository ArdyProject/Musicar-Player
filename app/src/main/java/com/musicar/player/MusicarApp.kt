package com.musicar.player

import android.app.Application
import com.musicar.player.data.PreferencesManager

class MusicarApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PreferencesManager.init(this)
    }
}
