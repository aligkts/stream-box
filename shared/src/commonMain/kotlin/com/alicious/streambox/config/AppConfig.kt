package com.alicious.streambox.config

object AppConfig {
    /** Hosted privacy policy (GitHub raw). */
    const val PRIVACY_POLICY_URL =
        "https://raw.githubusercontent.com/aligkts/PrivacyPolicies/refs/heads/master/stream-box-privacy-policy"

    const val SUPPORT_EMAIL = "alicious.apps@gmail.com"

    /** Fallback when platform version cannot be read. Keep in sync with store versionName. */
    const val APP_VERSION = "1.0.0"

    /**
     * Soft launch (v1.0): keep **false** so the app is fully free.
     * Flip to true after 1–2 weeks of analytics to enable RevenueCat gating.
     */
    const val PAYWALL_ENABLED = false

    /** RevenueCat public SDK keys — replace before enabling [PAYWALL_ENABLED]. */
    const val REVENUECAT_ANDROID_API_KEY = "goog_REPLACE_ME"
    const val REVENUECAT_IOS_API_KEY = "appl_REPLACE_ME"

    const val ENTITLEMENT_PREMIUM = "premium"
    const val OFFERING_DEFAULT = "default"
}
