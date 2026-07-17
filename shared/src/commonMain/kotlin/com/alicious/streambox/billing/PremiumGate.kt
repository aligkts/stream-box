package com.alicious.streambox.billing

import com.alicious.streambox.config.AppConfig

/**
 * Returns true when the user may use Premium features (favorites gating, etc.).
 * Soft launch: always true because [AppConfig.PAYWALL_ENABLED] is false.
 */
fun BillingRepository.canUsePremium(): Boolean =
    !AppConfig.PAYWALL_ENABLED || isPremium.value
