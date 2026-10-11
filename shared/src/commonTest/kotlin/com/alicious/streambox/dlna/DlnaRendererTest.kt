package com.alicious.streambox.dlna

import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DlnaRendererTest {

    private val players = mutableListOf<FakeStreamPlayer>()
    private val settings = FakeSettingsRepository()
    private val analytics = RecordingAnalytics()
    private var premium = false
    private val quota = CastQuota(settings) { premium }
    private val url = "http://cast.test/movie.m3u8"

    private class Fixture(val renderer: DlnaRenderer, val session: PlaybackSession)

    private fun TestScope.fixture(): Fixture {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val session = PlaybackSession(
            createPlayer = { FakeStreamPlayer().also { players += it } },
            repository = FakePlaylistRepository(),
            settingsRepository = settings,
            analytics = analytics,
            scope = scope,
        )
        return Fixture(DlnaRenderer(session, quota, analytics, scope), session)
    }

    private val player get() = players.last()

    private fun av(action: String, vararg args: Pair<String, String>) =
        SoapRequest("avtransport", action, mapOf("InstanceID" to "0") + args)

    private fun setUri(uri: String = url, metadata: String = "") =
        av("SetAVTransportURI", "CurrentURI" to uri, "CurrentURIMetaData" to metadata)

    private fun code(result: SoapResult): Int? =
        Regex("<errorCode>(\\d+)</errorCode>").find(result.body)?.groupValues?.get(1)?.toInt()

    private fun value(result: SoapResult, name: String): String? =
        Regex("<$name>(.*?)</$name>").find(result.body)?.groupValues?.get(1)

    private suspend fun DlnaRenderer.transportState() =
        value(handle(av("GetTransportInfo")), "CurrentTransportState")

    @Test
    fun setUri_thenPlay_startsExternalPlayback() = runTest {
        val f = fixture()
        assertEquals(200, f.renderer.handle(setUri()).httpStatus)
        assertTrue(players.isEmpty() || player.mediaCalls.isEmpty())
        assertEquals(200, f.renderer.handle(av("Play", "Speed" to "1")).httpStatus)
        assertEquals(url, player.mediaCalls.single().first)
    }

    @Test
    fun play_withoutUri_returnsFault701_andPlaysNothing() = runTest {
        val f = fixture()
        assertEquals(701, code(f.renderer.handle(av("Play", "Speed" to "1"))))
        assertTrue(players.isEmpty())
    }

    @Test
    fun setUri_nonHttpScheme_returnsFault714() = runTest {
        val f = fixture()
        listOf("rtsp://cast.test/x", "file:///etc/passwd", "", "javascript:alert(1)", "httpx://a").forEach {
            assertEquals(714, code(f.renderer.handle(setUri(it))), it)
        }
        assertEquals(701, code(f.renderer.handle(av("Play"))))
    }

    @Test
    fun setUri_acceptsHttpsAndUppercaseScheme() = runTest {
        val f = fixture()
        assertEquals(200, f.renderer.handle(setUri("https://cast.test/a.mp4")).httpStatus)
        assertEquals(200, f.renderer.handle(setUri("HTTP://cast.test/a.mp4")).httpStatus)
    }

    @Test
    fun setUri_quotaExhausted_returnsFault801_andStatusQuotaExceeded() = runTest {
        val f = fixture()
        repeat(10) { quota.recordSuccess() }
        assertEquals(801, code(f.renderer.handle(setUri())))
        assertEquals(DlnaStatus.QuotaExceeded, f.renderer.status.value)
        assertEquals(1, analytics.events.count { it.first == AnalyticsEvents.CAST_BLOCKED_QUOTA })
    }

    @Test
    fun reachingPlaying_recordsOneQuotaSuccessPerSetUri() = runTest {
        val f = fixture()
        f.renderer.handle(setUri())
        f.renderer.handle(av("Play"))
        player.mutableState.value = PlaybackState.Playing
        f.renderer.handle(av("Pause"))
        f.renderer.handle(av("Play"))
        assertEquals(1, quota.successCount())
        assertEquals(1, player.mediaCalls.size)

        f.renderer.handle(setUri("http://cast.test/second.m3u8"))
        f.renderer.handle(av("Play"))
        player.mutableState.value = PlaybackState.Playing
        assertEquals(2, quota.successCount())
        assertEquals("http://cast.test/second.m3u8", player.mediaCalls.last().first)
    }

    @Test
    fun failedStream_isNotCounted() = runTest {
        val f = fixture()
        f.renderer.handle(setUri())
        f.renderer.handle(av("Play"))
        player.mutableState.value = PlaybackState.Error("nope")
        assertEquals(0, quota.successCount())
    }

    @Test
    fun tenthCastIsAccepted_eleventhIsRefused() = runTest {
        val f = fixture()
        repeat(9) { quota.recordSuccess() }
        assertEquals(200, f.renderer.handle(setUri()).httpStatus)
        f.renderer.handle(av("Play"))
        player.mutableState.value = PlaybackState.Playing
        assertEquals(10, quota.successCount())
        assertEquals("PLAYING", f.renderer.transportState())
        assertEquals(801, code(f.renderer.handle(setUri("http://cast.test/eleventh.m3u8"))))
        assertEquals("PLAYING", f.renderer.transportState())
    }

    @Test
    fun premium_isNeverRefused() = runTest {
        val f = fixture()
        repeat(30) { quota.recordSuccess() }
        premium = true
        assertEquals(200, f.renderer.handle(setUri()).httpStatus)
    }

    @Test
    fun transportInfo_mapsEveryPlaybackState() = runTest {
        val f = fixture()
        assertEquals("NO_MEDIA_PRESENT", f.renderer.transportState())
        f.renderer.handle(setUri())
        assertEquals("STOPPED", f.renderer.transportState())
        f.renderer.handle(av("Play"))
        assertEquals("TRANSITIONING", f.renderer.transportState())
        player.mutableState.value = PlaybackState.Playing
        assertEquals("PLAYING", f.renderer.transportState())
        player.mutableState.value = PlaybackState.Paused
        assertEquals("PAUSED_PLAYBACK", f.renderer.transportState())
        player.mutableState.value = PlaybackState.Error("x")
        assertEquals("STOPPED", f.renderer.transportState())
    }

    @Test
    fun pause_and_stop_driveTheSession() = runTest {
        val f = fixture()
        f.renderer.handle(setUri())
        f.renderer.handle(av("Play"))
        player.mutableState.value = PlaybackState.Playing
        f.renderer.handle(av("Pause"))
        assertEquals(PlaybackState.Paused, f.session.state.value)
        val active = player
        f.renderer.handle(av("Stop"))
        assertTrue(active.released)
        assertEquals("STOPPED", f.renderer.transportState())
    }

    @Test
    fun stop_withoutMedia_isOkAndDoesNotTouchChannelPlayback() = runTest {
        val f = fixture()
        assertEquals(200, f.renderer.handle(av("Stop")).httpStatus)
        assertEquals("NO_MEDIA_PRESENT", f.renderer.transportState())
    }

    @Test
    fun seek_returnsFault710() = runTest {
        val f = fixture()
        assertEquals(710, code(f.renderer.handle(av("Seek", "Unit" to "REL_TIME", "Target" to "00:01:00"))))
    }

    @Test
    fun renderingControl_muteAndVolume() = runTest {
        val f = fixture()
        f.renderer.handle(setUri())
        f.renderer.handle(av("Play"))
        fun rc(action: String, vararg args: Pair<String, String>) =
            SoapRequest("rendering", action, mapOf("InstanceID" to "0", "Channel" to "Master") + args)
        assertEquals(200, f.renderer.handle(rc("SetMute", "DesiredMute" to "1")).httpStatus)
        assertTrue(player.isMuted())
        assertEquals("1", value(f.renderer.handle(rc("GetMute")), "CurrentMute"))
        f.renderer.handle(rc("SetMute", "DesiredMute" to "false"))
        assertFalse(player.isMuted())
        assertEquals("100", value(f.renderer.handle(rc("GetVolume")), "CurrentVolume"))
        assertEquals(200, f.renderer.handle(rc("SetVolume", "DesiredVolume" to "20")).httpStatus)
        assertEquals("100", value(f.renderer.handle(rc("GetVolume")), "CurrentVolume"))
    }

    @Test
    fun getProtocolInfo_listsHlsMp4AndMpegTs() = runTest {
        val f = fixture()
        val sink = value(f.renderer.handle(SoapRequest("connection", "GetProtocolInfo", emptyMap())), "Sink").orEmpty()
        listOf("application/vnd.apple.mpegurl", "video/mp4", "video/mp2t").forEach { assertTrue(it in sink, it) }
    }

    @Test
    fun unknownAction_returnsFault401() = runTest {
        val f = fixture()
        assertEquals(401, code(f.renderer.handle(av("Record"))))
        assertEquals(401, code(f.renderer.handle(SoapRequest("connection", "PrepareForConnection", emptyMap()))))
    }

    @Test
    fun titleFromDidlMetadata_isExposedInStatus() = runTest {
        val f = fixture()
        val didl = """<DIDL-Lite><item><dc:title>Tom &amp; Jerry</dc:title><res>x</res></item></DIDL-Lite>"""
        f.renderer.handle(setUri(metadata = didl))
        f.renderer.handle(av("Play"))
        assertEquals(DlnaStatus.Receiving("Tom & Jerry"), f.renderer.status.value)
        assertEquals("Tom & Jerry", f.session.external.value?.title)
    }

    @Test
    fun missingMetadata_givesNullTitle() = runTest {
        val f = fixture()
        f.renderer.handle(setUri())
        f.renderer.handle(av("Play"))
        assertEquals(DlnaStatus.Receiving(null), f.renderer.status.value)
    }

    @Test
    fun mediaInfo_returnsCurrentUriEscaped() = runTest {
        val f = fixture()
        f.renderer.handle(setUri("http://cast.test/a?x=1&y=2"))
        val result = f.renderer.handle(av("GetMediaInfo"))
        assertTrue("<CurrentURI>http://cast.test/a?x=1&amp;y=2</CurrentURI>" in result.body)
    }

    @Test
    fun reset_forgetsMediaAndReturnsToWaiting() = runTest {
        val f = fixture()
        f.renderer.handle(setUri())
        f.renderer.handle(av("Play"))
        f.renderer.reset()
        assertEquals(DlnaStatus.Waiting, f.renderer.status.value)
        assertEquals(701, code(f.renderer.handle(av("Play"))))
    }

    @Test
    fun noAnalyticsEventContainsUrlOrTitle() = runTest {
        val f = fixture()
        f.renderer.handle(setUri(metadata = "<dc:title>Secret</dc:title>"))
        f.renderer.handle(av("Play"))
        player.mutableState.value = PlaybackState.Playing
        assertTrue(analytics.events.any { it.first == AnalyticsEvents.CAST_RECEIVED })
        assertTrue(
            analytics.events.none { (_, params) -> params.values.any { "cast.test" in it || "Secret" in it } },
        )
    }
}
