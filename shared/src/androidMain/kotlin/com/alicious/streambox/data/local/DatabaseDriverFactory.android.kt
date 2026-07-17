package com.alicious.streambox.data.local

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.alicious.streambox.db.StreamBoxDatabase

actual class DatabaseDriverFactory(
    private val context: Context,
) {
    actual fun createDriver(): SqlDriver =
        AndroidSqliteDriver(
            schema = StreamBoxDatabase.Schema,
            context = context.applicationContext,
            name = "streambox.db",
        )
}
