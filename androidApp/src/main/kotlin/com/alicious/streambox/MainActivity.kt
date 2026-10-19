package com.alicious.streambox

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.alicious.streambox.platform.LocalVideoAndroidBridge
import com.alicious.streambox.player.AndroidActivityHolder
import com.alicious.streambox.player.PipSession
import java.lang.ref.WeakReference

class MainActivity : ComponentActivity() {
    // Registered as property initializers so they exist before STARTED; results go to the process-scoped bridge.
    private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        LocalVideoAndroidBridge.import(applicationContext, it)
    }
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) {
        LocalVideoAndroidBridge.import(applicationContext, it)
    }
    private val scanQr = registerForActivityResult(ScanQrCode()) { qrScanRelay.deliver(it) }
    private val pickSubtitle = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val videoId = LocalVideoAndroidBridge.pendingSubtitleVideoId ?: return@registerForActivityResult
        LocalVideoAndroidBridge.pendingSubtitleVideoId = null
        LocalVideoAndroidBridge.attachSubtitle(applicationContext, videoId, uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AndroidActivityHolder.activityRef = WeakReference(this)
        AndroidPlatformHooks.install(
            owner = this,
            pickFromFiles = { pickFiles.launch(arrayOf("video/*")) },
            pickFromPhotos = {
                pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
            },
            scan = if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                { onResult ->
                    qrScanRelay.begin(onResult)
                    scanQr.launch(Unit)
                }
            } else {
                null
            },
            pickSubtitle = { videoId ->
                LocalVideoAndroidBridge.pendingSubtitleVideoId = videoId
                pickSubtitle.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "application/octet-stream"))
            },
        )
        enableEdgeToEdge()
        setContent {
            App()
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        maybeEnterPip()
    }

    private fun maybeEnterPip() {
        if (!PipSession.active || !PipSession.autoEnabled) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
            return
        }
        if (isInPictureInPictureMode) return
        runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onDestroy() {
        if (AndroidActivityHolder.current() === this) {
            AndroidActivityHolder.activityRef = null
        }
        AndroidPlatformHooks.clear(this)
        super.onDestroy()
    }
}
