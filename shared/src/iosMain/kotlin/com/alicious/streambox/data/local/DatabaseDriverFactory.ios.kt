package com.alicious.streambox.data.local

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import com.alicious.streambox.db.StreamBoxDatabase

actual class DatabaseDriverFactory {
    actual fun createDriver(): SqlDriver =
        NativeSqliteDriver(
            schema = StreamBoxDatabase.Schema,
            name = "streambox.db",
        )
}
