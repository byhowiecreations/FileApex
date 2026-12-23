package com.fileapex.di

import android.content.Context
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.MembershipSchemaCallback
import java.io.File

internal actual fun newTestDatabase(): FileApexDatabase {
    val file = File.createTempFile("chain", ".db").also { it.deleteOnExit() }
    return Room.databaseBuilder<FileApexDatabase>(ApplicationProvider.getApplicationContext<Context>(), file.absolutePath)
        .setDriver(sealing(AndroidSQLiteDriver())).addCallback(MembershipSchemaCallback()).build()
}
