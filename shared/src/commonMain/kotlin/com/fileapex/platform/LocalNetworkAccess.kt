package com.fileapex.platform

import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Whether the owner refused FileApex the iPhone's Local Network permission. The system has no way to ask; it only answers a Bonjour call. */
object LocalNetworkAccess {
    private const val NO_ERROR = 0
    private const val POLICY_DENIED = -65570

    private val refused = MutableStateFlow(false)
    val denied: StateFlow<Boolean> = refused.asStateFlow()

    /** Opens the app's page in the system settings; only the iPhone sets it. */
    @Volatile
    var openSettings: (() -> Unit)? = null

    /** The result of a Bonjour call; an error about anything but the permission leaves the last answer standing. */
    fun report(bonjourError: Int) {
        when (bonjourError) {
            POLICY_DENIED -> refused.value = true
            NO_ERROR -> refused.value = false
        }
    }
}
