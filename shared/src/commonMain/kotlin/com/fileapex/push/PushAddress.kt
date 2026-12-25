package com.fileapex.push

import kotlinx.serialization.Serializable

/**
 * Where Apple delivers a notification for one iPhone. [sandbox] marks a build signed for development, which Apple serves
 * from another host. An empty token says the iPhone takes no notifications (any more).
 */
@Serializable
data class PushAddress(val token: String = "", val sandbox: Boolean = false) {
    val isEmpty: Boolean get() = token.isEmpty()
    val isValid: Boolean get() = isEmpty || TOKEN.matches(token)
}

private val TOKEN = Regex("[0-9a-f]{64,200}")

/** Reads from a build's signing profile which of Apple's two push hosts its address belongs to; a store build has no profile. */
fun profileUsesPushSandbox(profile: String): Boolean = SANDBOX_ENTITLEMENT.containsMatchIn(profile)

private val SANDBOX_ENTITLEMENT = Regex("<key>aps-environment</key>\\s*<string>development</string>")
