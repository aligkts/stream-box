package com.alicious.streambox.player

import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.LocalVideo
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakeLocalVideoRepository
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LocalVideoPlaybackTest {

    private val players = mutableListOf<FakeStreamPlayer>()
    private val videos = FakeLocalVideoRepository(
        listOf(LocalVideo("v1", "Film", "f.mov", durationMillis = 600_000, positionMillis = 120_000, sizeBytes = 1, addedAt = 0)),
    )
    private val channels = FakePlaylistRepository(
        playlists = listOf(Playlist(id = "p", name = "P", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0)),
        channels = listOf(Channel(id = "c", playlistId = "p", name = "C", streamUrl = "https://example.test/c.m3u8")),
    )
    private val analytics = RecordingAnalytics()

    private fun TestScope.session() = PlaybackSession(
        createPlayer = { FakeStreamPlayer().also { players += it } },
        repository = channels,
        settingsRepository = FakeSettingsRepository(),
        analytics = analytics,
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
        localVideos = videos,
        localVideoUrl = { "file:///videos/$it" },
        positionSaveIntervalMillis = 1_000,
    )

    private val player get() = players.last()
    private fun saved() = videos.videos.value.single().positionMillis

    @Test
    fun resumesWhereItWasLeftOnceReady() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.CAR)
        assertEquals("file:///videos/f.mov", player.mediaCalls.single().first)
        assertEquals("v1", session.external.value?.localVideoId)
        assertTrue(player.seeks.isEmpty()) // not before the item is ready
        player.play()
        assertEquals(listOf(120_000L), player.seeks)
    }

    @Test
    fun savesPositionWhilePlayingAndOnStop() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.CAR)
        player.play()
        player.position = 130_000
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(130_000, saved())
        player.position = 135_000
        session.stop()
        runCurrent()
        assertEquals(135_000, saved())
    }

    @Test
    fun switchingToAChannelSavesPosition() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.CAR)
        player.play()
        player.position = 200_000
        session.play("c", listOf("c"), PlaybackSurface.CAR)
        runCurrent()
        assertEquals(200_000, saved())
    }

    @Test
    fun ownVideosAreNotCasts() = runTest {
        val session = session()
        session.playLocalVideo("v1", PlaybackSurface.CAR)
        player.play()
        assertTrue(analytics.events.none { it.first == AnalyticsEvents.CAST_PLAY_SUCCEEDED })
    }

    @Test
    fun resumeRule() {
        assertEquals(0, resumeFrom(positionMillis = 3_000, durationMillis = 600_000))
        assertEquals(120_000, resumeFrom(positionMillis = 120_000, durationMillis = 600_000))
        assertEquals(0, resumeFrom(positionMillis = 590_000, durationMillis = 600_000))
    }
}
