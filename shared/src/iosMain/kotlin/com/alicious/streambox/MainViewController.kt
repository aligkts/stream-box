package com.alicious.streambox

import androidx.compose.ui.window.ComposeUIViewController
import com.alicious.streambox.data.local.DatabaseDriverFactory
import com.alicious.streambox.di.initKoin
import com.alicious.streambox.player.StreamPlayerFactory
import com.alicious.streambox.player.registerIosPipBackgroundObserver
import platform.UIKit.UIViewController

private object IosKoin {
    val ready: Boolean = run {
        initKoin(
            driverFactory = DatabaseDriverFactory(),
            playerFactory = StreamPlayerFactory(),
        )
        true
    }
}

fun MainViewController(): UIViewController {
    check(IosKoin.ready)
    registerIosPipBackgroundObserver()
    return ComposeUIViewController { App() }
}
