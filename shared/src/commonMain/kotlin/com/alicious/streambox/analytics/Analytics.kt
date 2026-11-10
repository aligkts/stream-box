package com.alicious.streambox.analytics

import com.alicious.streambox.crash.CrashReporter

/**
 * Minimal analytics facade. Soft launch uses [LoggingAnalytics] plus platform Firebase when configured.
 */
interface Analytics {
    fun track(event: String, params: Map<String, String> = emptyMap())
}

object AnalyticsEvents {
    const val ONBOARDING_COMPLETED = "onboarding_completed"
    const val PLAYLIST_ADD_STARTED = "playlist_add_started"
    const val PLAYLIST_ADD_SUCCEEDED = "playlist_add_succeeded"
    const val PLAYLIST_ADD_FAILED = "playlist_add_failed"
    const val CHANNEL_PLAY_STARTED = "channel_play_started"
    const val CHANNEL_PLAY_SUCCEEDED = "channel_play_succeeded"
    const val CHANNEL_PLAY_FAILED = "channel_play_failed"
    const val FAVORITE_TOGGLED = "favorite_toggled"
    const val SEARCH_USED = "search_used"
    /** Params: [PARAM_SURFACE] and [PARAM_RESULT_COUNT] (a [countBucket]). Never the query. */
    const val SEARCH_PERFORMED = "search_performed"
    const val CAR_SETUP_SHOWN = "car_setup_shown"
    const val CAR_SETUP_DONE = "car_setup_done"
    const val PRIVACY_OPENED = "privacy_opened"
    const val PAYWALL_SHOWN = "paywall_shown"
    const val PURCHASE_STARTED = "purchase_started"
    const val PURCHASE_SUCCEEDED = "purchase_succeeded"
    const val PURCHASE_FAILED = "purchase_failed"
    const val PURCHASE_RESTORED = "purchase_restored"
    const val CARPLAY_CONNECTED = "carplay_connected"
    const val CARPLAY_PLAY_STARTED = "carplay_play_started"
    const val CAST_RECEIVED = "cast_received"
    const val CAST_PLAY_SUCCEEDED = "cast_play_succeeded"
    const val CAST_PLAY_FAILED = "cast_play_failed"
    const val CAST_BLOCKED_QUOTA = "cast_blocked_quota"
    /** Params: [PARAM_ERROR] (error kind) and [PARAM_SURFACE]. Never the URL. */
    const val PLAYBACK_ENGINE_AUTO_SWITCHED = "playback_engine_auto_switched"

    const val PARAM_SOURCE_TYPE = "source_type"
    const val PARAM_ERROR = "error"
    const val PARAM_FAVORITE = "is_favorite"
    const val PARAM_PRODUCT_ID = "product_id"
    const val PARAM_SURFACE = "surface"
    const val PARAM_SOURCE = "source"
    const val PARAM_VIDEO_SUPPORTED = "video_supported"
    const val PARAM_RESULT_COUNT = "result_count"

    /** A coarse result count, so analytics never learns how specific a search was. */
    fun countBucket(count: Int): String = when {
        count <= 0 -> "0"
        count <= 10 -> "1-10"
        else -> ">10"
    }
}

class LoggingAnalytics : Analytics {
    override fun track(event: String, params: Map<String, String>) {
        val suffix = if (params.isEmpty()) "" else " $params"
        println("[StreamBox/Analytics] $event$suffix")
    }
}

class CompositeAnalytics(
    private val delegates: List<Analytics>,
) : Analytics {
    override fun track(event: String, params: Map<String, String>) {
        delegates.forEach { delegate ->
            runCatching { delegate.track(event, params) }
                .onFailure { CrashReporter.record(it) }
        }
    }
}

expect fun createPlatformAnalytics(): Analytics?
