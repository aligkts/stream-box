package com.alicious.streambox.presentation.screens.addsource

import com.alicious.streambox.analytics.AnalyticsEvents
import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.data.mediaserver.MediaServerError
import com.alicious.streambox.data.xtream.XtreamApi
import com.alicious.streambox.domain.m3u.ImportM3uPlaylistUseCase
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.xtream.ImportXtreamPlaylistUseCase
import com.alicious.streambox.fakes.FakePlaylistRepository
import com.alicious.streambox.fakes.FakeSettingsRepository
import com.alicious.streambox.fakes.RecordingAnalytics
import com.alicious.streambox.platform.InMemorySecretStore
import io.ktor.client.HttpClient
import com.alicious.streambox.fakes.mockEngineOn
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AddSourceMediaServerTest {
    private val testDispatcher = StandardTestDispatcher()
    private var networkCalls = 0
    private var signInStatus = HttpStatusCode.OK
    private val repository = FakePlaylistRepository()
    private val settings = FakeSettingsRepository()
    private val analytics = RecordingAnalytics()

    private val client = HttpClient(
        mockEngineOn(testDispatcher) { request ->
            networkCalls++
            val path = request.url.encodedPath
            val (status, body) = when {
                path.endsWith("/System/Info/Public") ->
                    HttpStatusCode.OK to """{"ProductName":"Jellyfin Server","ServerName":"Den"}"""
                path.endsWith("/Users/AuthenticateByName") ->
                    signInStatus to """{"User":{"Id":"u1","Name":"demo"},"AccessToken":"tok"}"""
                else -> HttpStatusCode.NotFound to ""
            }
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
    ) { expectSuccess = false }

    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.model(): AddSourceViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val api = MediaServerApi(client, appVersion = "1.0", deviceName = "Test")
        return AddSourceViewModel(
            importM3uPlaylist = ImportM3uPlaylistUseCase(client, repository, settings),
            importXtreamPlaylist = ImportXtreamPlaylistUseCase(XtreamApi(client), repository),
            settingsRepository = settings,
            analytics = analytics,
            mediaServerAccounts = MediaServerAccounts(api, repository, InMemorySecretStore(), settings, clock = { 0L }),
            initialTab = AddSourceTab.MEDIA_SERVER,
        )
    }

    @Test fun pastedM3uOnlyFillsFormAndInvalidPastePreservesTypedLink() = runTest(testDispatcher) {
        val model = model()
        model.onMediaServerPasswordChange("not-retained")
        model.onPasteM3u("https://media.test/list.m3u?token=example")
        advanceUntilIdle()
        assertEquals(AddSourceTab.M3U, model.state.value.tab)
        assertEquals("https://media.test/list.m3u?token=example", model.state.value.m3uUrl)
        assertEquals("", model.state.value.mediaServerPassword)
        assertEquals(0, networkCalls)
        assertFalse(model.state.value.toString().contains("token="))
        model.onPasteM3u("ordinary clipboard text")
        assertEquals("https://media.test/list.m3u?token=example", model.state.value.m3uUrl)
        assertNotNull(model.state.value.errorMessage)
    }

    private fun AddSourceViewModel.fill(password: String = "s3cret-pw") {
        onMediaServerUrlChange("http://192.168.1.5:8096")
        onMediaServerUsernameChange("demo")
        onMediaServerPasswordChange(password)
    }

    @Test fun mediaServerSubmitClearsPassword() = runTest(testDispatcher) {
        val model = model()
        model.fill()
        model.import()
        advanceUntilIdle()

        val added = model.state.value
        assertEquals("", added.mediaServerPassword)
        assertNotNull(added.mediaServerAddedId)
        assertNull(added.mediaServerError)
        assertEquals("Den", repository.playlists.value.single().name)

        signInStatus = HttpStatusCode.Unauthorized
        model.consumeSuccess()
        model.fill(password = "wrong-pw")
        model.import()
        advanceUntilIdle()

        val failed = model.state.value
        assertEquals("", failed.mediaServerPassword)
        assertEquals(MediaServerError.WRONG_CREDENTIALS, failed.mediaServerError)
        assertFalse(failed.isLoading)

        val types = analytics.events.map { it.second }
        assertTrue(types.isNotEmpty())
        types.forEach { params ->
            assertEquals(mapOf(AnalyticsEvents.PARAM_SOURCE_TYPE to "media_server"), params)
        }
    }

    @Test fun httpWarningShownForHttpUrl() = runTest(testDispatcher) {
        val model = model()
        model.onMediaServerUrlChange("http://192.168.1.5:8096")
        assertTrue(model.state.value.showHttpWarning)

        model.onMediaServerUrlChange("192.168.1.5:8096") // a bare host is sent over http too
        assertTrue(model.state.value.showHttpWarning)

        model.onMediaServerUrlChange("https://media.example.com")
        assertFalse(model.state.value.showHttpWarning)

        model.onMediaServerUrlChange("http://192.168.1.5:8096")
        model.onTabChange(AddSourceTab.XTREAM)
        assertFalse(model.state.value.showHttpWarning)
    }

    @Test fun submitDisabledUntilUrlUserPasswordFilled() = runTest(testDispatcher) {
        val model = model()
        assertFalse(model.state.value.canSubmit)
        model.onMediaServerUrlChange("http://h:8096")
        assertFalse(model.state.value.canSubmit)
        model.onMediaServerUsernameChange("demo")
        assertFalse(model.state.value.canSubmit)
        model.onMediaServerPasswordChange("pw")
        assertTrue(model.state.value.canSubmit)
        model.onMediaServerUsernameChange(" ")
        assertFalse(model.state.value.canSubmit)
    }

    @Test fun tabChangeClearsMediaServerPassword() = runTest(testDispatcher) {
        val model = model()
        model.fill()
        assertEquals("s3cret-pw", model.state.value.mediaServerPassword)
        model.onTabChange(AddSourceTab.M3U)
        assertEquals("", model.state.value.mediaServerPassword)
        model.onTabChange(AddSourceTab.MEDIA_SERVER)
        assertEquals("", model.state.value.mediaServerPassword)
        assertEquals("http://192.168.1.5:8096", model.state.value.mediaServerUrl) // only the password is dropped
    }
}
