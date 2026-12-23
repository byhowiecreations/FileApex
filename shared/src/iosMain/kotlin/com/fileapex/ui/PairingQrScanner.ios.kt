@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package com.fileapex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.interop.UIKitView
import androidx.compose.ui.unit.dp
import com.fileapex.i18n.stringRes
import com.fileapex.platform.openAppSettings
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCObjectVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.value
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureMetadataOutput
import platform.AVFoundation.AVCaptureMetadataOutputObjectsDelegateProtocol
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureVideoPreviewLayer
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.AVMetadataMachineReadableCodeObject
import platform.AVFoundation.AVMetadataObjectTypeQRCode
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSError
import platform.UIKit.UIView
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue

/** Accepts the first readable code, trimmed, and ignores everything after it until [reset]. */
internal class QrScanGate {
    var enabled = true
    private var used = false

    fun accept(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (!enabled || used || text.isEmpty()) return null
        used = true
        return text
    }

    fun reset() {
        used = false
    }
}

private class QrDelegate(private val onText: (String) -> Unit) : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
    override fun captureOutput(output: AVCaptureOutput, didOutputMetadataObjects: List<*>, fromConnection: AVCaptureConnection) {
        didOutputMetadataObjects.firstNotNullOfOrNull { (it as? AVMetadataMachineReadableCodeObject)?.stringValue }?.let(onText)
    }
}

private class PreviewView(private val preview: AVCaptureVideoPreviewLayer) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    init {
        layer.addSublayer(preview)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        preview.setFrame(bounds)
    }
}

/** One capture session reading QR codes from the back camera; null when the device has none, as on the simulator. */
private class QrCamera(onText: (String) -> Unit) {
    private val delegate = QrDelegate(onText)
    private val session: AVCaptureSession? = buildSession()

    val view: UIView? = session?.let { s ->
        PreviewView(AVCaptureVideoPreviewLayer(session = s).apply { videoGravity = AVLayerVideoGravityResizeAspectFill })
    }

    private fun buildSession(): AVCaptureSession? {
        val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) ?: return null
        val input = memScoped {
            val error = alloc<ObjCObjectVar<NSError?>>()
            AVCaptureDeviceInput.deviceInputWithDevice(device, error.ptr).also {
                if (it == null) println("PairingQrScanner: no camera input - ${error.value?.localizedDescription}")
            }
        } ?: return null
        val output = AVCaptureMetadataOutput()
        val session = AVCaptureSession()
        if (!session.canAddInput(input) || !session.canAddOutput(output)) return null
        session.addInput(input)
        session.addOutput(output)
        output.setMetadataObjectsDelegate(delegate, dispatch_get_main_queue())
        output.metadataObjectTypes = listOf(AVMetadataObjectTypeQRCode)
        return session
    }

    fun run(active: Boolean) {
        val s = session ?: return
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u)) {
            if (active && !s.running) s.startRunning() else if (!active && s.running) s.stopRunning()
        }
    }
}

@Composable
actual fun PairingQrScanner(onQrText: (String) -> Unit, modifier: Modifier, enabled: Boolean) {
    var authorized by remember { mutableStateOf(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) }
    val gate = remember { QrScanGate() }
    gate.enabled = enabled
    Box(modifier = modifier.clip(RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
        when (authorized) {
            AVAuthorizationStatusAuthorized -> {
                val camera = remember { QrCamera { raw -> gate.accept(raw)?.let(onQrText) } }
                val view = camera.view
                if (view == null) {
                    ScannerMessage(stringRes("camera_scan_reason"), null) {}
                } else {
                    DisposableEffect(enabled) {
                        camera.run(enabled)
                        onDispose { camera.run(false) }
                    }
                    UIKitView(factory = { view }, modifier = Modifier.fillMaxSize(), onRelease = { camera.run(false) })
                }
            }
            AVAuthorizationStatusNotDetermined -> ScannerMessage(stringRes("camera_scan_reason"), stringRes("allow_camera")) {
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    dispatch_async(dispatch_get_main_queue()) {
                        authorized = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)
                        if (!granted) println("PairingQrScanner: camera access declined")
                    }
                }
            }
            else -> ScannerMessage(stringRes("camera_denied_message"), stringRes("local_network_open_settings"), ::openAppSettings)
        }
    }
}

@Composable
private fun ScannerMessage(message: String, actionLabel: String?, onAction: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text = message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (actionLabel != null) Button(onClick = onAction) { Text(actionLabel) }
        }
    }
}
