package com.alicious.streambox.analytics.firebase

import android.os.Bundle
import com.alicious.streambox.analytics.Analytics
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics

internal object FirebaseAnalyticsBridge {
    fun createOrNull(): Analytics? {
        val app = runCatching { FirebaseApp.getInstance() }.getOrNull() ?: return null
        val analytics = FirebaseAnalytics.getInstance(app.applicationContext)
        return Analytics { event, params ->
            val bundle = Bundle()
            params.forEach { (key, value) -> bundle.putString(key, value.take(100)) }
            analytics.logEvent(event, bundle)
        }
    }
}

private fun Analytics(block: (String, Map<String, String>) -> Unit): Analytics =
    object : Analytics {
        override fun track(event: String, params: Map<String, String>) = block(event, params)
    }
