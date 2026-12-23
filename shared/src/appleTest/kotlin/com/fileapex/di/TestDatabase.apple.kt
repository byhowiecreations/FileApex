package com.fileapex.di

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.MembershipSchemaCallback
import com.fileapex.util.randomUuidString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import platform.Foundation.NSTemporaryDirectory

internal actual fun newTestDatabase(): FileApexDatabase =
    Room.databaseBuilder<FileApexDatabase>(name = NSTemporaryDirectory() + "chain-" + randomUuidString() + ".db")
        .setDriver(sealing(BundledSQLiteDriver()))
        .addCallback(MembershipSchemaCallback())
        .setQueryCoroutineContext(Dispatchers.IO)
        .build()
