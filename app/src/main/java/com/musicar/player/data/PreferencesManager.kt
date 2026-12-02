package com.musicar.player.data

import android.content.Context
import android.content.SharedPreferences

object PreferencesManager {
    private const val PREF_NAME = "musicar_player_prefs"
    private const val KEY_FAVORITES = "favorite_track_ids"
    private const val KEY_LAST_TRACK_ID = "last_track_id"
    private const val KEY_SKIP_WELCOME_POPUP = "skip_welcome_popup"

    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun isFavorite(trackId: Long): Boolean {
        val set = prefs.getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet()
        return set.contains(trackId.toString())
    }

    fun toggleFavorite(trackId: Long): Boolean {
        val current = prefs.getStringSet(KEY_FAVORITES, emptySet())?.toMutableSet() ?: mutableSetOf()
        val key = trackId.toString()
        val nowFav = if (current.contains(key)) {
            current.remove(key)
            false
        } else {
            current.add(key)
            true
        }
        prefs.edit().putStringSet(KEY_FAVORITES, current).apply()
        return nowFav
    }

    fun getFavoriteIds(): Set<Long> {
        val set = prefs.getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet()
        return set.mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun saveLastTrackId(trackId: Long) {
        prefs.edit().putLong(KEY_LAST_TRACK_ID, trackId).apply()
    }

    fun getLastTrackId(): Long {
        return prefs.getLong(KEY_LAST_TRACK_ID, -1L)
    }

    fun isWelcomePopupSkipped(): Boolean {
        return prefs.getBoolean(KEY_SKIP_WELCOME_POPUP, false)
    }

    fun setWelcomePopupSkippedForever(skip: Boolean) {
        prefs.edit().putBoolean(KEY_SKIP_WELCOME_POPUP, skip).apply()
    }
}
