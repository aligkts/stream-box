package com.alicious.streambox.presentation.screens.paywall

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.billing.BillingRepository
import com.alicious.streambox.billing.PremiumProduct
import com.alicious.streambox.billing.PurchaseResult
import com.alicious.streambox.config.AppConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PaywallUiState(
    val products: List<PremiumProduct> = emptyList(),
    val isPremium: Boolean = !AppConfig.PAYWALL_ENABLED,
    val isLoading: Boolean = false,
    val message: String? = null,
)

class PaywallViewModel(
    private val billing: BillingRepository,
    private val analytics: Analytics,
) : ViewModel() {

    private val products = MutableStateFlow<List<PremiumProduct>>(emptyList())
    private val loading = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    val state: StateFlow<PaywallUiState> = combine(
        products,
        billing.isPremium,
        loading,
        message,
    ) { list, premium, isLoading, msg ->
        PaywallUiState(
            products = list,
            isPremium = premium || !AppConfig.PAYWALL_ENABLED,
            isLoading = isLoading,
            message = msg,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        PaywallUiState(),
    )

    init {
        analytics.track(AnalyticsEvents.PAYWALL_SHOWN)
        viewModelScope.launch {
            billing.refresh()
            products.value = billing.offerings()
        }
    }

    fun purchase(productId: String) {
        if (loading.value) return
        viewModelScope.launch {
            loading.value = true
            message.value = null
            analytics.track(
                AnalyticsEvents.PURCHASE_STARTED,
                mapOf(AnalyticsEvents.PARAM_PRODUCT_ID to productId),
            )
            when (val result = billing.purchase(productId)) {
                PurchaseResult.Success -> {
                    analytics.track(
                        AnalyticsEvents.PURCHASE_SUCCEEDED,
                        mapOf(AnalyticsEvents.PARAM_PRODUCT_ID to productId),
                    )
                    message.value = null
                }
                PurchaseResult.Cancelled -> Unit
                is PurchaseResult.Error -> {
                    analytics.track(
                        AnalyticsEvents.PURCHASE_FAILED,
                        mapOf(AnalyticsEvents.PARAM_ERROR to result.message.take(80)),
                    )
                    message.value = result.message
                }
            }
            loading.value = false
        }
    }

    fun restore() {
        if (loading.value) return
        viewModelScope.launch {
            loading.value = true
            message.value = null
            when (val result = billing.restore()) {
                PurchaseResult.Success -> {
                    analytics.track(AnalyticsEvents.PURCHASE_RESTORED)
                    message.value = null
                }
                PurchaseResult.Cancelled -> Unit
                is PurchaseResult.Error -> message.value = result.message
            }
            loading.value = false
        }
    }
}
