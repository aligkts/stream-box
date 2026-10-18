package com.alicious.streambox

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Opens [QrScanActivity]; the result is the first QR code's text, or null when the user closes it. */
class ScanQrCode : ActivityResultContract<Unit, String?>() {
    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(context, QrScanActivity::class.java)

    override fun parseResult(resultCode: Int, intent: Intent?): String? =
        if (resultCode == Activity.RESULT_OK) intent?.getStringExtra(QrScanActivity.EXTRA_TEXT) else null
}

/**
 * Full-screen camera preview that returns the first QR code it reads (bundled ML Kit, no Play services).
 * The scanned text often carries Xtream credentials, so it is never logged or shown.
 */
class QrScanActivity : ComponentActivity() {
    /** Unavailable: permission is granted but no camera could be opened (no camera, in use, or bind failed). */
    private enum class CameraAccess { Pending, Granted, Denied, Unavailable }

    private var access by mutableStateOf(CameraAccess.Pending)
    private val delivered = AtomicBoolean(false)
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
    )
    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        access = if (granted) CameraAccess.Granted else CameraAccess.Denied
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val hasPermission = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        val restored = savedInstanceState?.getString(KEY_ACCESS)?.let(CameraAccess::valueOf)
        access = when {
            hasPermission -> CameraAccess.Granted // also retries a camera that was unavailable before
            restored == CameraAccess.Denied || restored == CameraAccess.Pending -> restored
            else -> CameraAccess.Pending
        }
        // A request still pending across recreation is redelivered to the new registry, so ask only once
        // (and again only if access was revoked after it had been granted).
        if (access == CameraAccess.Pending && restored != CameraAccess.Pending) {
            requestCamera.launch(Manifest.permission.CAMERA)
        }
        // The screen is always dark, so keep light system bar icons whatever the app theme is.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent { ScanScreen() }
    }

    override fun onResume() {
        super.onResume()
        // The user may have allowed the camera in Settings while this screen was in the background.
        if (access == CameraAccess.Denied &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ) {
            access = CameraAccess.Granted
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_ACCESS, access.name)
    }

    @Composable
    private fun ScanScreen() {
        val textStyle = TextStyle(color = Color.White, fontSize = 16.sp, textAlign = TextAlign.Center)
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (access == CameraAccess.Granted) {
                AndroidView(
                    factory = { context -> PreviewView(context).also(::bindCamera) },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (access) {
                    CameraAccess.Granted -> BasicText(stringResource(R.string.qr_scan_hint), style = textStyle)
                    CameraAccess.Denied -> BasicText(stringResource(R.string.qr_camera_denied), style = textStyle)
                    CameraAccess.Unavailable -> BasicText(stringResource(R.string.qr_camera_unavailable), style = textStyle)
                    CameraAccess.Pending -> Unit
                }
                Spacer(Modifier.height(16.dp))
                BasicText(
                    text = stringResource(R.string.qr_close),
                    style = textStyle,
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.White.copy(alpha = 0.2f))
                        .clickable(role = Role.Button) { finish() }
                        .padding(horizontal = 28.dp, vertical = 12.dp),
                )
            }
        }
    }

    private fun bindCamera(previewView: PreviewView) {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (isFinishing || isDestroyed) return@addListener
            val provider = runCatching { providerFuture.get() }.getOrNull()
            if (provider == null) {
                cameraUnavailable()
                return@addListener
            }
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also { it.setAnalyzer(analysisExecutor, ::analyze) }
            // Some devices (tablets, Chromebooks) only have a front camera.
            val hasBack = runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)
            val hasFront = runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
            if (!hasBack && !hasFront) {
                cameraUnavailable()
                return@addListener
            }
            val selector = if (hasBack) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            val bound = runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, analysis)
            }
            if (bound.isFailure) cameraUnavailable()
        }, ContextCompat.getMainExecutor(this))
    }

    /** Replaces the black preview with a "Camera unavailable" message; Close stays. */
    private fun cameraUnavailable() {
        if (access == CameraAccess.Granted) access = CameraAccess.Unavailable
    }

    @OptIn(ExperimentalGetImage::class)
    private fun analyze(proxy: ImageProxy) {
        val image = proxy.image
        if (image == null || delivered.get()) {
            proxy.close()
            return
        }
        scanner.process(InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees))
            .addOnSuccessListener { codes ->
                codes.firstNotNullOfOrNull { code -> code.rawValue?.takeIf { it.isNotBlank() } }?.let(::deliver)
            }
            .addOnCompleteListener { proxy.close() }
    }

    /** Runs on the main thread (ML Kit task listeners). */
    private fun deliver(text: String) {
        if (!delivered.compareAndSet(false, true)) return
        setResult(RESULT_OK, Intent().putExtra(EXTRA_TEXT, text))
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        analysisExecutor.shutdown()
        scanner.close()
    }

    companion object {
        const val EXTRA_TEXT = "qr_text"
        private const val KEY_ACCESS = "camera_access"
    }
}
