package com.fileapex.iroh

import com.fileapex.data.settings.androidAppContextOrNull
import computer.iroh.IrohAndroid

/** Iroh reads the DNS servers of the phone's network through the app context. Only the first call does anything. */
internal fun prepareIrohPlatform() {
    IrohAndroid.installAndroidContext(checkNotNull(androidAppContextOrNull()) { "Iroh started before the app settings" })
}
