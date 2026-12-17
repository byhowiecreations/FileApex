package com.fileapex.platform

import com.fileapex.data.db.createFileApexDatabase
import com.fileapex.di.FileApexServices
import com.fileapex.network.ServerLifecycleManager
import com.fileapex.security.tls.DesktopTlsIdentity
import com.fileapex.security.tls.PeerTlsConnector
import com.fileapex.security.tls.TlsFrontFactory

/** The start every desktop process makes once it owns the app: keys, TLS front, share port hooks and the services. The window and the service share it. */
object DesktopBootstrap {
    /** [entry] runs after the TLS connector is configured and before the TLS front is installed; it is the mode's own JVM setup. */
    fun begin(entry: () -> Unit) {
        AppImageMounts.sweepAtStart()
        PeerTlsConnector.configure { DesktopTlsIdentity.store() }
        entry()
        TlsFrontFactory.install { DesktopTlsIdentity.store() }
        ServerLifecycleManager.beforeBind = DesktopSharePort::settle
        ServerLifecycleManager.afterBindFailure = DesktopSharePort::relocateNow
        ServerLifecycleManager.afterBind = SharePortFile::publish
        SharePortControl.handler = DesktopSharePort.handler
        if (DesktopServiceMode.supportedOn(DesktopPlatformPaths.desktopOs)) BackgroundServiceControl.handler = DesktopBackgroundService.forThisProcess()
        FileApexServices.beginBootstrap(
            createDatabase = { createFileApexDatabase() },
            legacyBulletinPath = DesktopPlatformPaths.bulletinBoardDatabaseFile().absolutePath
        )
    }
}
