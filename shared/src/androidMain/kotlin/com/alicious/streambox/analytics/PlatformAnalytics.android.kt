package com.alicious.streambox.analytics

import com.alicious.streambox.analytics.firebase.FirebaseAnalyticsBridge

actual fun createPlatformAnalytics(): Analytics? =
    FirebaseAnalyticsBridge.createOrNull()
