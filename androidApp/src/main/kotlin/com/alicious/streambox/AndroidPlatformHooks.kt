package com.alicious.streambox

import androidx.activity.ComponentActivity
import com.alicious.streambox.platform.LocalSubtitleImport
import com.alicious.streambox.platform.LocalVideoImport
import com.alicious.streambox.platform.QrCodeScanner
import com.alicious.streambox.platform.QrScanRelay
import java.lang.ref.WeakReference

/** Process-scoped so a scan result delivered to a recreated Activity still reaches the field. */
internal val qrScanRelay = QrScanRelay()

internal object AndroidPlatformHooks {
    private var ownerRef: WeakReference<ComponentActivity>? = null

    /** Points the shared hooks at [owner]'s launchers. Call in onCreate before setContent. */
    fun install(
        owner: ComponentActivity,
        pickFromFiles: () -> Unit,
        pickFromPhotos: () -> Unit,
        scan: ((onResult: (String) -> Unit) -> Unit)?,
        pickSubtitle: (String) -> Unit,
    ) {
        ownerRef = WeakReference(owner)
        LocalVideoImport.pickFromFiles = pickFromFiles
        LocalVideoImport.pickFromPhotos = pickFromPhotos
        QrCodeScanner.scan = scan
        LocalSubtitleImport.pick = pickSubtitle
    }

    /** Clears the hooks only if [owner] installed the current ones (a newer Activity may already own them). */
    fun clear(owner: ComponentActivity) {
        if (ownerRef?.get() !== owner) return
        ownerRef = null
        LocalVideoImport.pickFromFiles = null
        LocalVideoImport.pickFromPhotos = null
        QrCodeScanner.scan = null
        LocalSubtitleImport.pick = null
    }
}
