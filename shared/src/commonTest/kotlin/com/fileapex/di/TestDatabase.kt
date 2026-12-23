package com.fileapex.di

import androidx.sqlite.SQLiteDriver
import com.fileapex.data.db.FileApexDatabase
import com.fileapex.data.db.seal.FieldSealer
import com.fileapex.data.db.seal.SealingSqliteDriver

/** A real Room database in a temp file, opened with the platform's own SQLite and the membership schema callback the app uses. */
internal expect fun newTestDatabase(): FileApexDatabase

private val testSealer = FieldSealer(ByteArray(FieldSealer.KEY_BYTES) { it.toByte() })

/** The driver as the app opens it: it refuses a statement that it cannot seal, which a plain driver would let through. */
internal fun sealing(driver: SQLiteDriver): SQLiteDriver = SealingSqliteDriver(driver, { testSealer })
