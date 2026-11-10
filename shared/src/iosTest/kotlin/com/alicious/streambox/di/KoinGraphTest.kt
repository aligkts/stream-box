package com.alicious.streambox.di

import app.cash.sqldelight.driver.native.inMemoryDriver
import com.alicious.streambox.data.local.DatabaseDriverFactory
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.platform.InMemorySecretStore
import com.alicious.streambox.player.StreamPlayerFactory
import com.alicious.streambox.presentation.components.NowPlayingBarViewModel
import com.alicious.streambox.presentation.screens.addsource.AddSourceTab
import com.alicious.streambox.presentation.screens.addsource.AddSourceViewModel
import com.alicious.streambox.presentation.screens.cast.CastViewModel
import com.alicious.streambox.presentation.screens.channels.ChannelsViewModel
import com.alicious.streambox.presentation.screens.favorites.FavoritesViewModel
import com.alicious.streambox.presentation.screens.home.HomeViewModel
import com.alicious.streambox.presentation.screens.library.MediaLibraryViewModel
import com.alicious.streambox.presentation.screens.main.MainViewModel
import com.alicious.streambox.presentation.screens.paywall.PaywallViewModel
import com.alicious.streambox.presentation.screens.player.PlayerViewModel
import com.alicious.streambox.presentation.screens.search.SearchViewModel
import com.alicious.streambox.presentation.screens.carsetup.CarSetupViewModel
import com.alicious.streambox.presentation.screens.settings.SettingsViewModel
import com.alicious.streambox.presentation.screens.videos.VideosViewModel
import io.ktor.client.HttpClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.koin.core.annotation.KoinInternalApi
import org.koin.core.definition.Kind
import org.koin.core.parameter.ParametersDefinition
import org.koin.core.parameter.parametersOf
import org.koin.dsl.koinApplication
import org.koin.dsl.module
import kotlin.reflect.KClass
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Resolves every definition in [appModule], so a registration whose constructor needs something Koin cannot supply
 * (for example `viewModelOf(::X)` with a function parameter) fails here instead of at runtime on a device.
 * Only the database is swapped for an in-memory one; every other binding is the real iOS one.
 */
@OptIn(ExperimentalCoroutinesApi::class, KoinInternalApi::class)
class KoinGraphTest {
    @BeforeTest fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
    @AfterTest fun tearDown() = Dispatchers.resetMain()

    private val parameters: Map<KClass<*>, ParametersDefinition> = mapOf(
        AddSourceViewModel::class to { parametersOf(AddSourceTab.XTREAM) },
        ChannelsViewModel::class to { parametersOf("playlist-1") },
        PlayerViewModel::class to { parametersOf("channel-1", "video-1", true) },
        MediaLibraryViewModel::class to { parametersOf("playlist-1") },
    )

    private val expectedViewModels: Set<KClass<*>> = setOf(
        HomeViewModel::class, MainViewModel::class, FavoritesViewModel::class, PaywallViewModel::class,
        SettingsViewModel::class, NowPlayingBarViewModel::class, CastViewModel::class, VideosViewModel::class,
        AddSourceViewModel::class, ChannelsViewModel::class, PlayerViewModel::class, MediaLibraryViewModel::class,
        SearchViewModel::class, CarSetupViewModel::class,
    )

    @Test fun everyDefinitionResolves() {
        val testBindings = module {
            single { StreamBoxDatabase(inMemoryDriver(StreamBoxDatabase.Schema)) }
        }
        val app = koinApplication {
            allowOverride(true)
            modules(appModule(DatabaseDriverFactory(), StreamPlayerFactory(), InMemorySecretStore()), testBindings)
        }
        val koin = app.koin
        try {
            val definitions = koin.instanceRegistry.instances.values.map { it.beanDefinition }.distinct()
            val resolved = mutableSetOf<KClass<*>>()
            val failures = mutableListOf<String>()
            for (definition in definitions) {
                try {
                    koin.get<Any>(definition.primaryType, definition.qualifier, parameters[definition.primaryType])
                    resolved += definition.primaryType
                } catch (e: Throwable) {
                    failures += "${definition.kind} ${definition.primaryType.simpleName}: ${e::class.simpleName}: ${e.message}"
                }
            }
            // The two-parameter shape (no resumeSession) keeps the default path covered.
            try {
                koin.get<PlayerViewModel>(PlayerViewModel::class, null) { parametersOf("channel-1", null) }
            } catch (e: Throwable) {
                failures += "PlayerViewModel (2 parameters): ${e::class.simpleName}: ${e.message}"
            }
            if (failures.isNotEmpty()) fail("Unresolvable Koin definitions:\n" + failures.joinToString("\n"))
            val missing = expectedViewModels - resolved
            assertTrue(missing.isEmpty(), "View models not registered: ${missing.map { it.simpleName }}")
            // The phone Library screen and the car window both resolve their sources through this.
            assertTrue(LibrarySources::class in resolved, "LibrarySources not registered")
            assertTrue(definitions.any { it.kind == Kind.Singleton }, "No singles found")
        } finally {
            runCatching { koin.get<HttpClient>().close() }
            app.close()
        }
    }
}
