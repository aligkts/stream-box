package com.alicious.streambox.billing

import com.alicious.streambox.config.AppConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Soft launch (v1): always unlocks Premium — app stays fully free.
 * When [AppConfig.PAYWALL_ENABLED] is flipped true, this repo starts locked
 * until a purchase/restore succeeds (local unlock for QA) or RevenueCat is wired.
 *
 * Store products for RevenueCat dashboard:
 * - `streambox_premium_monthly` → $1.49/mo
 * - `streambox_premium_lifetime` → $7.99 once
 * Entitlement id: [AppConfig.ENTITLEMENT_PREMIUM]
 */
class SoftLaunchBillingRepository : BillingRepository {

    private val _isPremium = MutableStateFlow(!AppConfig.PAYWALL_ENABLED)
    override val isPremium: StateFlow<Boolean> = _isPremium.asStateFlow()

    override suspend fun refresh() {
        if (!AppConfig.PAYWALL_ENABLED) {
            _isPremium.value = true
        }
    }

    override suspend fun offerings(): List<PremiumProduct> = listOf(
        PremiumProduct(
            id = "streambox_premium_monthly",
            title = "Premium Monthly",
            priceLabel = "$1.49 / mo",
            kind = PremiumProduct.Kind.MONTHLY,
        ),
        PremiumProduct(
            id = "streambox_premium_lifetime",
            title = "Premium Lifetime",
            priceLabel = "$7.99 once",
            kind = PremiumProduct.Kind.LIFETIME,
        ),
    )

    override suspend fun purchase(productId: String): PurchaseResult {
        if (!AppConfig.PAYWALL_ENABLED) {
            _isPremium.value = true
            return PurchaseResult.Success
        }
        // Local unlock until RevenueCat API keys are configured.
        _isPremium.value = true
        return PurchaseResult.Success
    }

    override suspend fun restore(): PurchaseResult {
        if (!AppConfig.PAYWALL_ENABLED) {
            _isPremium.value = true
            return PurchaseResult.Success
        }
        return if (_isPremium.value) {
            PurchaseResult.Success
        } else {
            PurchaseResult.Error("No purchase to restore. Connect RevenueCat to restore store purchases.")
        }
    }
}

fun createBillingRepository(): BillingRepository = SoftLaunchBillingRepository()
