package com.alicious.streambox.domain.playlist

import com.alicious.streambox.domain.repository.SettingsRepository

/**
 * Per-playlist switch for checking Xtream channels in the background. Off unless turned on:
 * every probe uses one of the account's connections.
 */
class XtreamHealthOptIn(private val settings: SettingsRepository) {
    suspend fun isEnabled(playlistId: String): Boolean = settings.getValue(key(playlistId)) == "true"

    suspend fun setEnabled(playlistId: String, enabled: Boolean) {
        settings.setValue(key(playlistId), enabled.toString())
    }

    private fun key(playlistId: String) = "xtream_health_opt_in:$playlistId"
}
