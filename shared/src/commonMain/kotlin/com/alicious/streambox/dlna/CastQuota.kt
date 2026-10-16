package com.alicious.streambox.dlna

import com.alicious.streambox.domain.repository.SettingsRepository

/**
 * Casts received from other apps are free up to [FREE_CASTS] successful plays, then need Premium.
 * The limit is checked before a cast starts, so the cast that reaches the limit is never cut off.
 */
class CastQuota(
    private val settings: SettingsRepository,
    private val isPremium: () -> Boolean,
) {
    suspend fun successCount(): Int =
        settings.getValue(KEY)?.toIntOrNull()?.coerceAtLeast(0) ?: 0

    suspend fun canStartCast(): Boolean = isPremium() || successCount() < FREE_CASTS

    /** Free casts still available, or null when Premium makes them unlimited. */
    suspend fun remainingFreeCasts(): Int? =
        if (isPremium()) null else (FREE_CASTS - successCount()).coerceAtLeast(0)

    suspend fun recordSuccess() {
        settings.setValue(KEY, (successCount() + 1).toString())
    }

    companion object {
        const val FREE_CASTS = 10
        const val KEY = "cast_success_count"
    }
}
