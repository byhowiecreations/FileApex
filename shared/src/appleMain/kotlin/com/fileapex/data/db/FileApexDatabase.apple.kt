package com.fileapex.data.db

import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.MembershipSchemaCallback
import com.fileapex.data.db.seal.DbFieldKeys
import com.fileapex.data.db.seal.SealingPassCallback
import com.fileapex.data.db.seal.SealingSqliteDriver
import com.fileapex.io.File
import com.fileapex.io.mkdirs
import com.fileapex.io.path
import com.fileapex.platform.appSupportDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

actual class RoomDbBuilder {
    actual fun builder(): RoomDatabase.Builder<FileApexDatabase> {
        val directory = File(appSupportDirectory())
        directory.mkdirs()
        return Room.databaseBuilder<FileApexDatabase>(name = File(directory, "fileapex.db").path)
            .setDriver(SealingSqliteDriver(BundledSQLiteDriver(), DbFieldKeys::sealer))
            .addCallback(SealingPassCallback(DbFieldKeys::sealer))
            .addCallback(MembershipSchemaCallback())
            .setQueryCoroutineContext(Dispatchers.IO)
            .addMigrations(*rosterSafeMigrations())
    }
}
