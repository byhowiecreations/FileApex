package com.fileapex.cloud

internal actual object RestoreCredentials {
    actual fun alreadyProbedThisInstall(): Boolean = false

    actual fun markProbedThisInstall() {}

    actual suspend fun createForSignedInUser(uid: String, email: String) {}

    actual suspend fun clear() {}

    actual suspend fun restoreGoogleIdToken(): Pair<String, String?>? = null
}
