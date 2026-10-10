package com.alicious.streambox

import androidx.compose.ui.window.ComposeUIViewController
import com.alicious.streambox.carplay.CarPlayBridge
import com.alicious.streambox.player.registerIosPipBackgroundObserver
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    CarPlayBridge.ensureStarted()
    registerIosPipBackgroundObserver()
    return ComposeUIViewController { App() }
}
