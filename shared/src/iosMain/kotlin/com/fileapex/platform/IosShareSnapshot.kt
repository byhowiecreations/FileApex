package com.fileapex.platform

import com.fileapex.data.identity.loadLocalIdentity
import com.fileapex.di.FileApexServices
import com.fileapex.domain.share.ShareSnapshots
import com.fileapex.util.cancellableCatching
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import platform.Foundation.NSFileManager

/** Keeps the share sheet's view of the paired devices current: the sheet runs in its own process and reads this file to send. */
@OptIn(ExperimentalForeignApi::class)
object IosShareSnapshot {
    const val APP_GROUP = "group.com.fileapex.ios"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    fun start() {
        if (started) return
        val folder = NSFileManager.defaultManager.containerURLForSecurityApplicationGroupIdentifier(APP_GROUP)?.path ?: return
        started = true
        scope.launch {
            FileApexServices.deviceRepository.observeDevices()
                .map { devices -> ShareSnapshots.of(loadLocalIdentity().deviceId, devices) }
                .distinctUntilChanged()
                .collect { snapshot ->
                    cancellableCatching("IosShareSnapshot: writing the snapshot for the share sheet") { ShareSnapshots.write(folder, snapshot) }
                }
        }
    }
}
