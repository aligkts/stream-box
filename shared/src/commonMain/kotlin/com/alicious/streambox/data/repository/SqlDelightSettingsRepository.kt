package com.alicious.streambox.data.repository

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToOneOrNull
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.repository.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class SqlDelightSettingsRepository(
    private val database: StreamBoxDatabase,
) : SettingsRepository {

    private val io = Dispatchers.IO

    override fun observeOnboardingCompleted(): Flow<Boolean> =
        database.appSettingQueries
            .select(KEY_ONBOARDING)
            .asFlow()
            .mapToOneOrNull(io)
            .map { it == "1" }

    override suspend fun setOnboardingCompleted(completed: Boolean) = withContext(io) {
        upsert(KEY_ONBOARDING, if (completed) "1" else "0")
    }

    override fun observeDefaultUserAgent(): Flow<String> =
        database.appSettingQueries
            .select(KEY_DEFAULT_USER_AGENT)
            .asFlow()
            .mapToOneOrNull(io)
            .map { it.orEmpty() }

    override suspend fun getDefaultUserAgent(): String = withContext(io) {
        database.appSettingQueries.select(KEY_DEFAULT_USER_AGENT).executeAsOneOrNull().orEmpty()
    }

    override suspend fun setDefaultUserAgent(value: String) = withContext(io) {
        upsert(KEY_DEFAULT_USER_AGENT, value.trim())
    }

    override fun observeAutoPip(): Flow<Boolean> =
        database.appSettingQueries
            .select(KEY_AUTO_PIP)
            .asFlow()
            .mapToOneOrNull(io)
            .map { stored ->
                when (stored) {
                    null -> true
                    "0" -> false
                    else -> true
                }
            }

    override suspend fun getAutoPip(): Boolean = withContext(io) {
        when (database.appSettingQueries.select(KEY_AUTO_PIP).executeAsOneOrNull()) {
            null -> true
            "0" -> false
            else -> true
        }
    }

    override suspend fun setAutoPip(enabled: Boolean) = withContext(io) {
        upsert(KEY_AUTO_PIP, if (enabled) "1" else "0")
    }

    override fun observeHideUnavailable(): Flow<Boolean> =
        database.appSettingQueries
            .select(KEY_HIDE_UNAVAILABLE)
            .asFlow()
            .mapToOneOrNull(io)
            .map { it != "0" }

    override suspend fun setHideUnavailable(enabled: Boolean) = withContext(io) {
        upsert(KEY_HIDE_UNAVAILABLE, if (enabled) "1" else "0")
    }

    override fun observeRefreshOnOpen(): Flow<Boolean> = database.appSettingQueries
        .select(KEY_REFRESH_ON_OPEN).asFlow().mapToOneOrNull(io).map { it == "1" }
    override suspend fun getRefreshOnOpen(): Boolean = withContext(io) {
        database.appSettingQueries.select(KEY_REFRESH_ON_OPEN).executeAsOneOrNull() == "1"
    }
    override suspend fun setRefreshOnOpen(enabled: Boolean) = withContext(io) {
        upsert(KEY_REFRESH_ON_OPEN, if (enabled) "1" else "0")
    }

    override suspend fun getValue(key: String): String? = withContext(io) {
        database.appSettingQueries.select(key).executeAsOneOrNull()
    }

    override suspend fun setValue(key: String, value: String) = withContext(io) {
        upsert(key, value)
    }

    private fun upsert(key: String, value: String) {
        database.appSettingQueries.upsert(key = key, value_ = value)
    }

    private companion object {
        const val KEY_REFRESH_ON_OPEN = "refresh_playlists_on_open"
        const val KEY_ONBOARDING = "onboarding_completed"
        const val KEY_DEFAULT_USER_AGENT = "default_user_agent"
        const val KEY_AUTO_PIP = "auto_pip"
        const val KEY_HIDE_UNAVAILABLE = "hide_unavailable_channels"
    }
}
