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
}
