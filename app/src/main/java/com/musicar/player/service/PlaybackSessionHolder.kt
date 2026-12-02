package com.musicar.player.service

object PlaybackSessionHolder {
    @Volatile
    var audioSessionId: Int = 0
        set(value) {
            field = value
            onSessionIdChanged?.invoke(value)
        }

    @Volatile
    var onSessionIdChanged: ((Int) -> Unit)? = null
}
