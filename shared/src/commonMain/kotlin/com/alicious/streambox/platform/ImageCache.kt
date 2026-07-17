package com.alicious.streambox.platform

/** Clears Coil memory + disk image caches (logos). Does not touch playlists. */
expect suspend fun clearImageCache()
