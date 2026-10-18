package com.alicious.streambox.presentation.screens.cast

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import com.alicious.streambox.platform.IosScreenMirrorViews
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIView

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun ScreenBroadcastButton(modifier: Modifier) {
    UIKitView(
        factory = { IosScreenMirrorViews.makeBroadcastButton?.invoke() ?: UIView() },
        modifier = modifier.size(56.dp),
    )
}
