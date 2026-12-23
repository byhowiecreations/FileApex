package com.fileapex.platform

actual object Diagnostics {
    actual fun log(event: String) {}

    actual fun dumpLogs(): List<String> = emptyList()

    actual fun sendFeedbackEmail(): Boolean = false

    actual fun openAnonymousFeedbackForm() {}

    actual fun openGitHubIssuesTracker() {}
}
