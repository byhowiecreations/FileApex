package com.fileapex.cloud.diagnostics

import com.fileapex.domain.diagnostics.PeerDeviceDiagnostics

actual object DiagnosticsCloudRelay {
    actual suspend fun fetchPeerDiagnostics(peerDeviceId: String): PeerDeviceDiagnostics = throw UnsupportedOperationException("fetchPeerDiagnostics is not available on iOS")

    actual suspend fun syncCloudOptIn(uid: String, deviceId: String, enabled: Boolean) {}

    actual fun startInbox(uid: String, selfDeviceId: String) {}

    actual fun stopInbox() {}

    actual fun onDiagnosticsWake(sessionId: String) {}
}
