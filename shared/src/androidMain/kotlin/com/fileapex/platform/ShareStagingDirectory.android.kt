package com.fileapex.platform

import android.content.Context
import com.fileapex.data.settings.androidAppContextOrNull
import java.io.File

internal fun shareStagingDirectory(context: Context): File = File(context.filesDir, "share-staging")

actual fun shareStagingDirectory(): String? = androidAppContextOrNull()?.let { shareStagingDirectory(it).absolutePath }
