package com.alicious.streambox.di

import com.alicious.streambox.analytics.Analytics
import com.alicious.streambox.analytics.CompositeAnalytics
import com.alicious.streambox.analytics.LoggingAnalytics
import com.alicious.streambox.analytics.createPlatformAnalytics
import com.alicious.streambox.billing.BillingRepository
import com.alicious.streambox.billing.canUsePremium
import com.alicious.streambox.billing.createBillingRepository
import com.alicious.streambox.crash.CrashReporter
import com.alicious.streambox.crash.createPlatformCrashReporter
import com.alicious.streambox.data.local.DatabaseDriverFactory
import com.alicious.streambox.data.mediaserver.MediaServerApi
import com.alicious.streambox.domain.library.DefaultLibrarySources
import com.alicious.streambox.domain.library.LibrarySources
import com.alicious.streambox.domain.library.MediaServerLibrarySource
import com.alicious.streambox.domain.library.RoutingProgressReporter
import com.alicious.streambox.domain.library.XtreamLibrarySource
import com.alicious.streambox.domain.library.XtreamResumeReporter
import com.alicious.streambox.domain.library.xtreamAccount
import com.alicious.streambox.domain.mediaserver.MediaServerAccounts
import com.alicious.streambox.domain.mediaserver.MediaServerProgressReporter
import com.alicious.streambox.platform.platformAppVersion
import com.alicious.streambox.platform.platformDeviceModel
import com.alicious.streambox.data.m3u.M3uParser
import com.alicious.streambox.data.network.HttpStreamProbe
import com.alicious.streambox.data.network.StreamProbe
import com.alicious.streambox.data.network.createHttpClient
import com.alicious.streambox.data.repository.SqlDelightChannelHealthRepository
import com.alicious.streambox.data.repository.SqlDelightLocalVideoRepository
import com.alicious.streambox.data.repository.SqlDelightPlaylistRepository
import com.alicious.streambox.data.repository.SqlDelightSettingsRepository
import com.alicious.streambox.data.repository.SqlDelightXtreamResumeRepository
import com.alicious.streambox.data.xtream.XtreamApi
import com.alicious.streambox.data.xtream.XtreamVodApi
import com.alicious.streambox.db.StreamBoxDatabase
import com.alicious.streambox.dlna.CastQuota
import com.alicious.streambox.dlna.DlnaRenderer
import com.alicious.streambox.domain.m3u.ImportM3uPlaylistUseCase
import com.alicious.streambox.domain.playlist.ChannelHealthChecker
import com.alicious.streambox.domain.playlist.ChannelHealthMonitor
import com.alicious.streambox.domain.playlist.StartupPlaylistRefresh
import com.alicious.streambox.domain.playlist.RefreshAllPlaylistsUseCase
import com.alicious.streambox.domain.playlist.XtreamHealthOptIn
import com.alicious.streambox.domain.repository.ChannelHealthRepository
import com.alicious.streambox.domain.repository.LocalVideoRepository
import com.alicious.streambox.platform.LocalVideoFiles
import com.alicious.streambox.domain.repository.PlaylistRepository
import com.alicious.streambox.domain.repository.SettingsRepository
import com.alicious.streambox.domain.repository.XtreamResumeRepository
import com.alicious.streambox.domain.search.ChannelSearchBackfill
import com.alicious.streambox.domain.carsetup.CarSetupStore
import com.alicious.streambox.platform.CarSetupControl
import com.alicious.streambox.platform.CarSetupPlatform
import com.alicious.streambox.presentation.screens.carsetup.CarSetupViewModel
import com.alicious.streambox.domain.search.SearchCatalog
import com.alicious.streambox.presentation.screens.search.SearchViewModel
import com.alicious.streambox.domain.xtream.ImportXtreamPlaylistUseCase
import com.alicious.streambox.platform.SecretStore
import com.alicious.streambox.player.PlaybackSession
import com.alicious.streambox.player.StreamPlayerFactory
import com.alicious.streambox.presentation.components.NowPlayingBarViewModel
import com.alicious.streambox.presentation.screens.addsource.AddSourceTab
import com.alicious.streambox.presentation.screens.cast.CastViewModel
import com.alicious.streambox.presentation.screens.videos.VideosViewModel
import com.alicious.streambox.presentation.screens.addsource.AddSourceViewModel
import com.alicious.streambox.presentation.screens.channels.ChannelsViewModel
import com.alicious.streambox.presentation.screens.favorites.FavoritesViewModel
import com.alicious.streambox.presentation.screens.home.HomeViewModel
import com.alicious.streambox.presentation.screens.library.MediaLibraryViewModel
import com.alicious.streambox.presentation.screens.main.MainViewModel
import com.alicious.streambox.presentation.screens.paywall.PaywallViewModel
import com.alicious.streambox.presentation.screens.player.PlayerViewModel
import com.alicious.streambox.presentation.screens.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.context.startKoin
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

fun appModule(
    driverFactory: DatabaseDriverFactory,
    playerFactory: StreamPlayerFactory,
    secretStore: SecretStore,
) = module {
    single<SecretStore> { secretStore }
    single { createHttpClient() }

    single {
        val reporter = createPlatformCrashReporter()
        CrashReporter.install(reporter)
        reporter
    }
    single<Analytics> {
        val delegates = buildList {
            add(LoggingAnalytics())
            createPlatformAnalytics()?.let { add(it) }
        }
        CompositeAnalytics(delegates)
    }
    single<BillingRepository> { createBillingRepository() }
    single { StreamBoxDatabase(driverFactory.createDriver()) }
    single<PlaylistRepository> { SqlDelightPlaylistRepository(get()) }
    single<SettingsRepository> { SqlDelightSettingsRepository(get()) }
    single<ChannelHealthRepository> { SqlDelightChannelHealthRepository(get()) }
    single<LocalVideoRepository> { SqlDelightLocalVideoRepository(get()) }
    single<XtreamResumeRepository> { SqlDelightXtreamResumeRepository(get()) }
    single { ChannelSearchBackfill(database = get(), io = Dispatchers.IO) }
    single { CarSetupStore(settings = get()) }
    single<CarSetupPlatform> { CarSetupControl }
    single { com.alicious.streambox.domain.browser.BrowserFavorites(get()) }
    single { SearchCatalog(repository = get(), localVideos = get(), settings = get()) }
    single<StreamProbe> { HttpStreamProbe(get()) }
    single { XtreamHealthOptIn(get()) }
    single {
        ChannelHealthChecker(
            playlists = get(),
            health = get(),
            settings = get(),
            probe = get(),
            optIn = get(),
            playbackIdle = get<PlaybackSession>().playbackIdle,
        )
    }
    single {
        ChannelHealthMonitor(
            checker = get(),
            session = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }
    single { playerFactory }
    single {
        PlaybackSession(
            playerFactory = get(),
            repository = get(),
            settingsRepository = get(),
            analytics = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            localVideos = get(),
            localVideoUrl = LocalVideoFiles::url,
            localSubtitleText = LocalVideoFiles::readSubtitle,
            health = get(),
            serverProgress = get<RoutingProgressReporter>(),
        )
    }
    single { MediaServerApi(get(), appVersion = platformAppVersion(), deviceName = platformDeviceModel()) }
    single {
        MediaServerAccounts(api = get(), repository = get(), secrets = get(), settings = get())
    }
    single<LibrarySources> {
        val accounts = get<MediaServerAccounts>()
        val api = get<MediaServerApi>()
        val playlists = get<PlaylistRepository>()
        val vodApi = get<XtreamVodApi>()
        val resume = get<XtreamResumeRepository>()
        DefaultLibrarySources(
            playlists = playlists,
            mediaServer = { playlistId -> MediaServerLibrarySource(playlistId, accounts, api) },
            xtream = { playlistId ->
                XtreamLibrarySource(
                    playlistId = playlistId,
                    account = { playlists.getPlaylist(playlistId)?.xtreamAccount() },
                    api = vodApi,
                    resume = resume,
                )
            },
        )
    }
    single {
        MediaServerProgressReporter(
            accounts = get(),
            api = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }
    single { XtreamResumeReporter(repo = get(), scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    single {
        RoutingProgressReporter(
            playlists = get(),
            mediaServer = get<MediaServerProgressReporter>(),
            xtream = get<XtreamResumeReporter>(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
    }
    single { CastQuota(get()) { get<BillingRepository>().canUsePremium() } }
    single {
        DlnaRenderer(
            session = get(),
            quota = get(),
            analytics = get(),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
        )
    }
    single { M3uParser() }
    single { XtreamApi(get()) }
    single { XtreamVodApi(get()) }
    factoryOf(::ImportM3uPlaylistUseCase)
    factoryOf(::ImportXtreamPlaylistUseCase)
    single { RefreshAllPlaylistsUseCase(get(), get(), get()) }
    single {
        StartupPlaylistRefresh(settings = get(), playbackIdle = get<PlaybackSession>().playbackIdle,
            refresh = { get<RefreshAllPlaylistsUseCase>()() })
    }

    viewModelOf(::HomeViewModel)
    viewModel {
        MainViewModel(
            settingsRepository = get(),
            analytics = get(),
            healthMonitor = get(),
            startupRefresh = get(),
            carSetupStore = get(),
            carSetupPlatform = get(),
            playbackIdle = get<PlaybackSession>().playbackIdle,
        )
    }
    viewModelOf(::FavoritesViewModel)
    viewModelOf(::PaywallViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::NowPlayingBarViewModel)
    viewModelOf(::CastViewModel)
    // Explicit: viewModelOf would try to resolve the deleteFile function parameter from Koin and crash.
    viewModel { VideosViewModel(repository = get(), session = get()) }
    viewModel { SearchViewModel(catalog = get(), session = get(), analytics = get()) }
    viewModel { CarSetupViewModel(store = get(), platform = get(), analytics = get()) }
    viewModel { parameters ->
        val initialTab = runCatching { parameters.get<AddSourceTab>() }
            .getOrDefault(AddSourceTab.M3U)
        AddSourceViewModel(
            importM3uPlaylist = get(),
            importXtreamPlaylist = get(),
            settingsRepository = get(),
            analytics = get(),
            mediaServerAccounts = get(),
            initialTab = initialTab,
        )
    }
    viewModel { parameters ->
        ChannelsViewModel(
            playlistId = parameters.get(),
            repository = get(),
            analytics = get(),
            health = get(),
            settings = get(),
            xtreamHealth = get(),
            requestHealthCheck = get<ChannelHealthMonitor>()::requestCheck,
        )
    }
    viewModel { parameters ->
        PlayerViewModel(
            initialChannelId = parameters.get(),
            initialLocalVideoId = parameters.values.getOrNull(1) as? String,
            resumeSession = parameters.values.getOrNull(2) as? Boolean ?: false,
            repository = get(),
            settingsRepository = get(),
            session = get(),
            localVideos = get(),
        )
    }
    // Explicit: the playlist id is a parameter, and viewModelOf would try to resolve the id function from Koin.
    viewModel { (playlistId: String) ->
        MediaLibraryViewModel(
            playlistId = playlistId,
            sources = get(),
            session = get(),
            playlists = get(),
        )
    }
}

fun initKoin(
    driverFactory: DatabaseDriverFactory,
    playerFactory: StreamPlayerFactory,
    secretStore: SecretStore,
) {
    val koin = startKoin {
        modules(appModule(driverFactory, playerFactory, secretStore))
    }.koin
    // Once per app start, in the background: opening the database may migrate it, and the backfill may touch many
    // rows on an upgraded install. Nothing waits for it.
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        runCatching { koin.get<ChannelSearchBackfill>().run() }
    }
    CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
        runCatching { koin.get<CarSetupStore>().load() }
    }
}
