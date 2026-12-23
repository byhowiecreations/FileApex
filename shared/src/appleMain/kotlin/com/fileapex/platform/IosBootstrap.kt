package com.fileapex.platform

import com.fileapex.data.db.RoomDbBuilder
import com.fileapex.di.FileApexServices
import com.fileapex.io.File
import com.fileapex.io.path
import com.fileapex.network.IosShareServer
import com.fileapex.security.tls.IosTlsRegistration

/** The start the iOS app makes once per process: opens the database and starts the services in the background. */
object IosBootstrap {
    fun begin() {
        FileApexServices.isAppStoreBuild = true
        IosTlsRegistration.install()
        FileApexServices.beginBootstrap(
            createDatabase = { RoomDbBuilder().builder().build() },
            legacyBulletinPath = File(File(appSupportDirectory()), "bulletin_board.db").path
        )
        IosShareServer.shared.start()
    }
}
