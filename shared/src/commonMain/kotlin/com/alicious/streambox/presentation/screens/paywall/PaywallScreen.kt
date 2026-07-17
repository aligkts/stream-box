package com.alicious.streambox.presentation.screens.paywall

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.alicious.streambox.billing.PremiumProduct
import com.alicious.streambox.config.AppConfig
import com.alicious.streambox.presentation.components.StreamBoxBackButton
import com.alicious.streambox.presentation.components.StreamBoxGhostButton
import com.alicious.streambox.presentation.components.StreamBoxPrimaryButton
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.paywall_body
import com.alicious.streambox.resources.paywall_free_soft_launch
import com.alicious.streambox.resources.paywall_restore
import com.alicious.streambox.resources.paywall_title
import com.alicious.streambox.resources.paywall_unlocked
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun PaywallScreen(
    onBack: () -> Unit,
    onUnlocked: () -> Unit = onBack,
    viewModel: PaywallViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.isPremium) {
        if (state.isPremium && AppConfig.PAYWALL_ENABLED) {
            onUnlocked()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StreamBoxColors.Bg)
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
    ) {
        StreamBoxBackButton(onClick = onBack)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(Res.string.paywall_title),
                style = MaterialTheme.typography.headlineMedium,
                color = StreamBoxColors.Text,
            )
            Text(
                text = stringResource(Res.string.paywall_body),
                style = MaterialTheme.typography.bodyMedium,
                color = StreamBoxColors.Sub,
            )
            if (!AppConfig.PAYWALL_ENABLED) {
                Text(
                    text = stringResource(Res.string.paywall_free_soft_launch),
                    style = MaterialTheme.typography.bodyMedium,
                    color = StreamBoxColors.Teal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StreamBoxColors.Surface, RoundedCornerShape(12.dp))
                        .padding(14.dp),
                )
            }
            if (state.isPremium) {
                Text(
                    text = stringResource(Res.string.paywall_unlocked),
                    style = MaterialTheme.typography.titleMedium,
                    color = StreamBoxColors.Teal,
                )
            }
            state.products.forEach { product ->
                ProductCard(
                    product = product,
                    enabled = !state.isLoading && AppConfig.PAYWALL_ENABLED && !state.isPremium,
                    onClick = { viewModel.purchase(product.id) },
                )
            }
            state.message?.let { message ->
                Text(message, color = StreamBoxColors.Sub, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(modifier = Modifier.height(8.dp))
            StreamBoxGhostButton(
                text = stringResource(Res.string.paywall_restore),
                onClick = viewModel::restore,
                enabled = AppConfig.PAYWALL_ENABLED && !state.isLoading,
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ProductCard(
    product: PremiumProduct,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(StreamBoxColors.Surface, RoundedCornerShape(14.dp))
            .padding(16.dp),
    ) {
        Text(product.title, style = MaterialTheme.typography.titleMedium, color = StreamBoxColors.Text)
        Spacer(modifier = Modifier.height(4.dp))
        Text(product.priceLabel, style = MaterialTheme.typography.bodyLarge, color = StreamBoxColors.Teal)
        Spacer(modifier = Modifier.height(12.dp))
        StreamBoxPrimaryButton(
            text = product.priceLabel,
            onClick = onClick,
            enabled = enabled,
        )
    }
}
