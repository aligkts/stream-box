package com.alicious.streambox.billing

import kotlinx.coroutines.flow.StateFlow

data class PremiumProduct(
    val id: String,
    val title: String,
    val priceLabel: String,
    val kind: Kind,
) {
    enum class Kind { MONTHLY, LIFETIME }
}

sealed interface PurchaseResult {
    data object Success : PurchaseResult
    data object Cancelled : PurchaseResult
    data class Error(val message: String) : PurchaseResult
}

/**
 * Soft-launch: when [com.alicious.streambox.config.AppConfig.PAYWALL_ENABLED] is false,
 * [isPremium] is always true and purchases are no-ops.
 */
interface BillingRepository {
    val isPremium: StateFlow<Boolean>
    suspend fun refresh()
    suspend fun offerings(): List<PremiumProduct>
    suspend fun purchase(productId: String): PurchaseResult
    suspend fun restore(): PurchaseResult
}
