package com.alicious.streambox.data.local

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.cash.sqldelight.driver.native.inMemoryDriver
import app.cash.sqldelight.driver.native.wrapConnection
import co.touchlab.sqliter.DatabaseConfiguration
import co.touchlab.sqliter.interop.Logger

/**
 * Same as [inMemoryDriver], but SQLiter does not print SQL errors to stdout.
 *
 * Use it in tests that deliberately trigger SQLite failures. The default SQLiter logger prints
 * the error and a long stack trace, which Gradle's test output parser for Kotlin/Native
 * sometimes fails on ("Index N out of bounds for length 2"), failing a green run.
 * The exception is still thrown; only the log line is dropped.
 */
fun quietInMemoryDriver(schema: SqlSchema<QueryResult.Value<Unit>>): NativeSqliteDriver = NativeSqliteDriver(
    DatabaseConfiguration(
        name = null,
        inMemory = true,
        version = schema.version.toInt(),
        create = { connection -> wrapConnection(connection) { schema.create(it) } },
        upgrade = { connection, oldVersion, newVersion ->
            wrapConnection(connection) { schema.migrate(it, oldVersion.toLong(), newVersion.toLong()) }
        },
        loggingConfig = DatabaseConfiguration.Logging(logger = SilentSqliterLogger),
    ),
)

private object SilentSqliterLogger : Logger {
    override fun trace(message: String) = Unit
    override val vActive: Boolean = false
    override fun vWrite(message: String) = Unit
    override val eActive: Boolean = false
    override fun eWrite(message: String, exception: Throwable?) = Unit
}
