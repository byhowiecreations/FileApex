package com.fileapex.cloud

import com.fileapex.cloud.diagnostics.DiagnosticsRelaySession

actual object CloudAuthBackend {
    actual fun isConfigured(): Boolean = false

    actual suspend fun signInWithGoogleIdToken(idToken: String): GoogleAuthSession = throw UnsupportedOperationException("signInWithGoogleIdToken is not available on iOS")

    actual suspend fun currentSession(): GoogleAuthSession? = null

    actual suspend fun firebaseIdToken(forceRefresh: Boolean): String? = null

    actual suspend fun adoptDeviceToken(customToken: String) {}

    actual suspend fun signOut() {}

    actual suspend fun registerDevice(uid: String, record: CloudDeviceRecord) {}

    actual suspend fun patchDevicePresence(uid: String, presence: CloudDevicePresence) {}

    actual suspend fun patchDeviceName(uid: String, deviceId: String, updatedAtEpochMs: Long, sealed: Map<String, String>) {}

    actual suspend fun deleteDevice(uid: String, deviceId: String) {}

    actual suspend fun patchDeviceFcmToken(uid: String, deviceId: String, fcmToken: String) {}

    actual suspend fun patchDeviceClipboardPublicKey(uid: String, deviceId: String, clipboardPublicKey: String) {}

    actual suspend fun patchDeviceDiagnosticsCloud(
        uid: String,
        deviceId: String,
        diagnosticsPublicKey: String,
        deviceDetailsCloudEnabled: Boolean
    ) {}

    actual suspend fun upsertDiagnosticsRelaySession(uid: String, session: DiagnosticsRelaySession) {}

    actual suspend fun fetchDiagnosticsRelaySession(uid: String, sessionId: String): DiagnosticsRelaySession? = null

    actual suspend fun completeDiagnosticsRelaySession(
        uid: String,
        sessionId: String,
        responseEncPayload: String
    ) {}

    actual suspend fun deleteDiagnosticsRelaySession(uid: String, sessionId: String) {}

    actual suspend fun failDiagnosticsRelaySession(uid: String, sessionId: String) {}

    actual suspend fun fetchCloudDeviceRecord(uid: String, deviceId: String): CloudDeviceRecord? = null

    actual suspend fun fetchAllUserDevices(uid: String): List<CloudDeviceRecord> = emptyList()

    actual fun observeDiagnosticsRelayInbox(
        uid: String,
        responderDeviceId: String,
        onSession: (DiagnosticsRelaySession) -> Unit,
        onError: (Throwable) -> Unit
    ): CloudRegistryHandle = throw UnsupportedOperationException("observeDiagnosticsRelayInbox is not available on iOS")

    actual fun observeUserDevices(
        uid: String,
        onDevices: (List<CloudDeviceRecord>) -> Unit,
        onError: (Throwable) -> Unit
    ): CloudRegistryHandle = throw UnsupportedOperationException("observeUserDevices is not available on iOS")
}

actual fun googleWebClientId(): String = ""

actual fun firebaseApiKey(): String = ""

actual fun firebaseProjectId(): String = ""
