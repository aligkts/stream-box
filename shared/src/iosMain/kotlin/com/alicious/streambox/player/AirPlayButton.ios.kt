package com.alicious.streambox.player

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVKit.AVRoutePickerView
import platform.UIKit.UIColor

@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun AirPlayButton(modifier: Modifier) {
    UIKitView(
        factory = {
            AVRoutePickerView().apply {
                tintColor = UIColor.whiteColor
                activeTintColor = UIColor.whiteColor
                prioritizesVideoDevices = true
                backgroundColor = UIColor.clearColor
            }
        },
        modifier = modifier.size(48.dp),
    )
}
