package com.alicious.streambox.data.local

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlSchema
import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.db.StreamBoxDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MigrationTest {

    /** Schema as shipped in v1.0 (version 1). */
    private val schemaV1 = listOf(
        """
        CREATE TABLE playlist (
          id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, source_type TEXT NOT NULL,
          m3u_url TEXT, user_agent TEXT, xtream_server_url TEXT, xtream_username TEXT,
          xtream_password TEXT, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL
        )
        """,
        """
        CREATE TABLE category (
          id TEXT NOT NULL PRIMARY KEY, playlist_id TEXT NOT NULL, name TEXT NOT NULL,
          sort_order INTEGER NOT NULL DEFAULT 0
        )
        """,
        """
        CREATE TABLE channel (
          id TEXT NOT NULL PRIMARY KEY, playlist_id TEXT NOT NULL, category_id TEXT,
          name TEXT NOT NULL, stream_url TEXT NOT NULL, logo_url TEXT,
          is_favorite INTEGER NOT NULL DEFAULT 0, sort_order INTEGER NOT NULL DEFAULT 0
        )
        """,
        "CREATE TABLE app_setting (key TEXT NOT NULL PRIMARY KEY, value TEXT NOT NULL)",
        "INSERT INTO playlist(id, name, source_type, created_at, updated_at) VALUES ('p1', 'List', 'M3U', 1, 1)",
        "INSERT INTO channel(id, playlist_id, name, stream_url, is_favorite) VALUES ('a', 'p1', 'A', 'https://example.test/a.m3u8', 1)",
    )

    private object EmptySchema : SqlSchema<QueryResult.Value<Unit>> {
        override val version: Long = 1
        override fun create(driver: app.cash.sqldelight.db.SqlDriver) = QueryResult.Unit
        override fun migrate(
            driver: app.cash.sqldelight.db.SqlDriver,
            oldVersion: Long,
            newVersion: Long,
            vararg callbacks: app.cash.sqldelight.db.AfterVersion,
        ) = QueryResult.Unit
    }

    @Test
    fun schemaVersionIsEight() {
        assertEquals(8, StreamBoxDatabase.Schema.version)
    }

    @Test
    fun migrate1to2_keepsDataAndAddsRecentTable() {
        val driver = inMemoryDriver(EmptySchema)
        schemaV1.forEach { driver.execute(null, it, 0) }

        StreamBoxDatabase.Schema.migrate(driver, 1, 2)
        // The current queries read columns added later (media-server columns in v6, channel.search_name in v8).
        StreamBoxDatabase.Schema.migrate(driver, 2, 8)

        val database = StreamBoxDatabase(driver)
        assertEquals(listOf("a"), database.channelQueries.selectFavorites().executeAsList().map { it.id })
        assertEquals(listOf("p1"), database.playlistQueries.selectAllWithChannelCount().executeAsList().map { it.id })
        assertTrue(database.recentChannelQueries.selectRecentChannels().executeAsList().isEmpty())
    }

    @Test
    fun migrate1to3_addsChannelHealthTable() {
        val driver = inMemoryDriver(EmptySchema)
        schemaV1.forEach { driver.execute(null, it, 0) }

        StreamBoxDatabase.Schema.migrate(driver, 1, 3)

        val database = StreamBoxDatabase(driver)
        database.channelHealthQueries.upsert("a", 0, 5)
        assertEquals(listOf("a"), database.channelHealthQueries.selectUnavailableIds().executeAsList())
        // Channel queries read channel.search_name, added in v8.
        StreamBoxDatabase.Schema.migrate(driver, 3, 8)
        assertEquals(listOf("a"), database.channelQueries.selectFavorites().executeAsList().map { it.id })
    }

    @Test
    fun migrate1to5_addsLocalVideoTable() {
        val driver = inMemoryDriver(EmptySchema)
        schemaV1.forEach { driver.execute(null, it, 0) }

        StreamBoxDatabase.Schema.migrate(driver, 1, 5)

        val database = StreamBoxDatabase(driver)
        database.localVideoQueries.insert("v", "Clip", "v.mov", 60_000, 1_000, 9)
        assertEquals(listOf("Clip"), database.localVideoQueries.selectAll().executeAsList().map { it.title })
    }

    @Test
    fun migrate4to5_keepsVideosAndAddsSubtitleColumn() {
        val driver = inMemoryDriver(EmptySchema)
        schemaV1.forEach { driver.execute(null, it, 0) }
        StreamBoxDatabase.Schema.migrate(driver, 1, 4)
        val database = StreamBoxDatabase(driver)
        database.localVideoQueries.insert("v", "Clip", "v.mov", 60_000, 1_000, 9)

        StreamBoxDatabase.Schema.migrate(driver, 4, 5)

        assertNull(database.localVideoQueries.selectById("v").executeAsOne().subtitle_file_name)
        database.localVideoQueries.updateSubtitle("v.srt", "v")
        val row = database.localVideoQueries.selectById("v").executeAsOne()
        assertEquals("v.srt", row.subtitle_file_name)
        assertEquals("Clip", row.title)
    }

    @Test
    fun migrate5to6_keepsPlaylistsAndAddsMediaServerColumns() {
        val driver = inMemoryDriver(EmptySchema)
        schemaV1.forEach { driver.execute(null, it, 0) }
        StreamBoxDatabase.Schema.migrate(driver, 1, 5)
        val database = StreamBoxDatabase(driver)

        StreamBoxDatabase.Schema.migrate(driver, 5, 6)

        val row = database.playlistQueries.selectById("p1").executeAsOne()
        assertEquals("List", row.name)
        assertEquals("M3U", row.source_type)
        assertNull(row.media_server_kind)
        assertNull(row.media_server_url)
        assertNull(row.media_server_user_id)
        assertNull(row.media_server_user_name)
    }

    @Test
    fun migrate6to7_addsResumeTable() {
        val driver = inMemoryDriver(EmptySchema)
        schemaV1.forEach { driver.execute(null, it, 0) }
        StreamBoxDatabase.Schema.migrate(driver, 1, 6)
        val database = StreamBoxDatabase(driver)

        StreamBoxDatabase.Schema.migrate(driver, 6, 7)

        val row = database.playlistQueries.selectById("p1").executeAsOne()
        assertEquals("List", row.name)
        assertEquals("M3U", row.source_type)
        assertTrue(database.xtreamResumeQueries.selectByPlaylist("p1").executeAsList().isEmpty())
        database.xtreamResumeQueries.upsert("p1", "vod:1", "Movie", 60_000, 7_200_000, 5)
        assertEquals(listOf("vod:1"), database.xtreamResumeQueries.selectByPlaylist("p1").executeAsList().map { it.item_id })
        // Channel queries read channel.search_name, added in v8.
        StreamBoxDatabase.Schema.migrate(driver, 7, 8)
        assertEquals(listOf("a"), database.channelQueries.selectFavorites().executeAsList().map { it.id })
    }

    @Test
    fun migrate7to8_addsSearchName() {
        val driver = inMemoryDriver(EmptySchema)
        schemaV1.forEach { driver.execute(null, it, 0) }
        StreamBoxDatabase.Schema.migrate(driver, 1, 7)
        val database = StreamBoxDatabase(driver)

        StreamBoxDatabase.Schema.migrate(driver, 7, 8)

        val row = database.channelQueries.selectById("a").executeAsOne()
        assertEquals("A", row.name)
        assertEquals(1L, row.is_favorite)
        // Filled by ChannelSearchBackfill at app start, not by the migration.
        assertNull(row.search_name)
        assertEquals(listOf("a"), database.channelQueries.selectMissingSearchName(-1, 10).executeAsList().map { it.id })
    }
}
