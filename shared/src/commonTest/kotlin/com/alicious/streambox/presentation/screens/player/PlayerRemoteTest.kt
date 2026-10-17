package com.alicious.streambox.presentation.screens.player

import com.alicious.streambox.domain.model.Channel
import com.alicious.streambox.domain.model.Playlist
import com.alicious.streambox.domain.model.SourceType
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.FakeStreamPlayer
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.PlaybackState
import com.alicious.streambox.player.SwitchingStreamPlayer
import com.alicious.streambox.player.isPictureInPictureSupported
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** With a car connected, the phone player is a remote for the car rather than a second screen. */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayerRemoteTest {

    private val repository = FakePlaylistRepository(
        playlists = listOf(Playlist(id = "p1", name = "List", sourceType = SourceType.M3U, createdAt = 0, updatedAt = 0)),
        channels = listOf(
            Channel(id = "a", playlistId = "p1", name = "A", streamUrl = "https://example.test/a.m3u8"),
            Channel(id = "b", playlistId = "p1", name = "B", streamUrl = "https://example.test/b.m3u8"),
        ),
    )
    private val settings = FakeSettingsRepository()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.session() = PlaybackSession(
        createPlayer = { FakeStreamPlayer() },
        repository = repository,
        settingsRepository = settings,
        analytics = RecordingAnalytics(),
        scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
    )

    @Test
    fun mode_isLocalWithoutCar() {
        assertEquals(PlayerMode.Local, playerMode(carConnected = false, watchOnPhone = false))
        assertEquals(PlayerMode.Local, playerMode(carConnected = false, watchOnPhone = true))
    }

    @Test
    fun mode_isRemoteWithCar_unlessUserChoseThePhone() {
        assertEquals(PlayerMode.Remote, playerMode(carConnected = true, watchOnPhone = false))
        assertEquals(PlayerMode.Local, playerMode(carConnected = true, watchOnPhone = true))
    }

    @Test
    fun chrome_remoteNeverHidesControls() {
        assertEquals(
            PlayerChrome(topBar = true, transport = true),
            playerChrome(controlsVisible = false, playback = PlaybackState.Playing, mode = PlayerMode.Remote),
        )
    }

    @Test
    fun chrome_remoteHidesTransportOnError() {
        assertEquals(
            PlayerChrome(topBar = true, transport = false),
            playerChrome(controlsVisible = true, playback = PlaybackState.Error(null), mode = PlayerMode.Remote),
        )
    }

    @Test
    fun session_carConnectedIsObservable() = runTest {
        val session = session()
        assertFalse(session.carConnectedState.value)
        session.carConnected = true
        assertTrue(session.carConnectedState.value)
        assertTrue(session.carConnected)
    }

    @Test
    fun viewModel_followsCarConnection() = runTest {
        val session = session()
        val viewModel = PlayerViewModel("a", repository, settings, session)
        assertEquals(PlayerMode.Local, viewModel.ui.value.mode)
        session.carConnected = true
        assertEquals(PlayerMode.Remote, viewModel.ui.value.mode)
        session.carConnected = false
        assertEquals(PlayerMode.Local, viewModel.ui.value.mode)
    }

    @Test
    fun viewModel_watchOnPhone_switchesToLocal_andResetsWhenCarLeaves() = runTest {
        val session = session()
        session.carConnected = true
        val viewModel = PlayerViewModel("a", repository, settings, session)
        viewModel.setWatchOnPhone(true)
        assertEquals(PlayerMode.Local, viewModel.ui.value.mode)
        viewModel.setWatchOnPhone(false)
        assertEquals(PlayerMode.Remote, viewModel.ui.value.mode)

        viewModel.setWatchOnPhone(true)
        session.carConnected = false
        session.carConnected = true
        assertEquals(PlayerMode.Remote, viewModel.ui.value.mode)
    }

    @Test
    fun viewModel_remote_hideControlsIsIgnored() = runTest {
        val session = session()
        session.carConnected = true
        val viewModel = PlayerViewModel("a", repository, settings, session)
        viewModel.hideControls()
        viewModel.toggleControls()
        assertTrue(viewModel.ui.value.controlsVisible)
    }
    @Test
    fun carMode_keepsControlsVisibleAndCanBeExited() = runTest {
        val session = session()
        val viewModel = PlayerViewModel("a", repository, settings, session)
        viewModel.setCarMode(true)
        viewModel.hideControls()
        viewModel.toggleControls()
        assertTrue(viewModel.ui.value.carMode)
        assertTrue(viewModel.ui.value.controlsVisible)
        viewModel.setCarMode(false)
        assertFalse(viewModel.ui.value.carMode)
    }

    @kotlin.test.Test fun compatibilityVideoRemainsOwnedByCarEvenAfterWatchOnPhone() {
        kotlin.test.assertEquals(PlayerMode.Remote, PlayerUiState(carConnected = true, watchOnPhone = true, usingCompatibility = true).mode)
        kotlin.test.assertEquals(PlayerMode.Local, PlayerUiState(carConnected = false, usingCompatibility = true).mode)
    }

    @Test fun stoppingWithPhoneObserverDoesNotCreateAnUnusedReplacement() = runTest {
        var creations = 0
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val session = PlaybackSession({ creations++; FakeStreamPlayer() }, repository, settings, RecordingAnalytics(), scope)
        val model = PlayerViewModel("a", repository, settings, session)
        assertEquals(1, creations)
        session.stop()
        assertEquals(1, creations, "Observing renderer changes must not create a player after Stop")
        assertFalse(model.ui.value.compatibilityAvailable)
    }

    @Test fun compatibilityEngineHidesAirPlayAndPipUntilNativeReturns() = runTest {
        val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
        val wrapper = SwitchingStreamPlayer({ FakeStreamPlayer() }, { FakeStreamPlayer() }, scope)
        val session = PlaybackSession({ wrapper }, repository, settings, RecordingAnalytics(), scope)
        val viewModel = PlayerViewModel("a", repository, settings, session)
        assertTrue(viewModel.ui.value.airPlayVisible)
        assertEquals(isPictureInPictureSupported(), viewModel.ui.value.pipSupported)

        assertTrue(session.tryCompatibilityPlayback())
        assertTrue(viewModel.ui.value.usingCompatibility)
        assertFalse(viewModel.ui.value.airPlayVisible)
        assertFalse(viewModel.ui.value.pipSupported)

        viewModel.toggleCompatibilityEngine()
        assertFalse(viewModel.ui.value.usingCompatibility)
        assertTrue(viewModel.ui.value.airPlayVisible)
        assertEquals(isPictureInPictureSupported(), viewModel.ui.value.pipSupported)
    }

    @Test fun watchOnPhoneIsSharedWithTheSessionAndEndsWithTheCar() = runTest {
        val session = session()
        session.carConnected = true
        val viewModel = PlayerViewModel("a", repository, settings, session)
        viewModel.setWatchOnPhone(true)
        assertTrue(session.watchOnPhone)
        viewModel.setWatchOnPhone(false)
        assertFalse(session.watchOnPhone)
        viewModel.setWatchOnPhone(true)
        session.carConnected = false
        assertFalse(session.watchOnPhone)
        assertFalse(viewModel.ui.value.watchOnPhone)
    }

}
