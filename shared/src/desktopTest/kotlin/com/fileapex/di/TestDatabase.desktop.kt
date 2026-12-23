package com.fileapex.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.MembershipSchemaCallback
import java.io.File

internal actual fun newTestDatabase(): FileApexDatabase {
    val file = File.createTempFile("chain", ".db").also { it.deleteOnExit() }
    return Room.databaseBuilder<FileApexDatabase>(file.absolutePath).setDriver(sealing(BundledSQLiteDriver())).addCallback(MembershipSchemaCallback()).build()
}
