package com.alicious.streambox.domain.repository

import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    fun observeOnboardingCompleted(): Flow<Boolean>
    suspend fun setOnboardingCompleted(completed: Boolean = true)

    fun observeDefaultUserAgent(): Flow<String>
    suspend fun getDefaultUserAgent(): String
    suspend fun setDefaultUserAgent(value: String)

    fun observeAutoPip(): Flow<Boolean>
    suspend fun getAutoPip(): Boolean
    suspend fun setAutoPip(enabled: Boolean)

    /** Hide channels that failed the background check. On by default. */
    fun observeHideUnavailable(): Flow<Boolean>
    suspend fun setHideUnavailable(enabled: Boolean)

    /** Raw access for small feature-owned values (e.g. cast quota, DLNA device id). */
    suspend fun getValue(key: String): String?
    suspend fun setValue(key: String, value: String)
}
