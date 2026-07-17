package com.alicious.streambox.platform

import coil3.PlatformContext
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

actual suspend fun clearImageCache() {
    withContext(Dispatchers.IO) {
        val loader = SingletonImageLoader.get(PlatformContext.INSTANCE)
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }
}
