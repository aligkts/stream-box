package com.alicious.streambox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.alicious.streambox.platform.BrowserControl
import com.alicious.streambox.platform.CastReceiverControl
import com.alicious.streambox.platform.LocalVideoFiles
import com.alicious.streambox.presentation.screens.videos.VideosScreen
import com.alicious.streambox.presentation.components.BottomNavBar
import com.alicious.streambox.presentation.components.MainTab
import com.alicious.streambox.presentation.components.NowPlayingBar
import com.alicious.streambox.presentation.screens.about.AboutScreen
import com.alicious.streambox.presentation.screens.addsource.AddSourceScreen
import com.alicious.streambox.presentation.screens.addsource.AddSourceTab
import com.alicious.streambox.presentation.screens.cast.CastScreen
import com.alicious.streambox.presentation.screens.channels.ChannelsScreen
import com.alicious.streambox.presentation.screens.favorites.FavoritesScreen
import com.alicious.streambox.presentation.screens.home.HomeScreen
import com.alicious.streambox.presentation.screens.library.MediaLibraryScreen
import com.alicious.streambox.presentation.screens.main.MainViewModel
import com.alicious.streambox.presentation.screens.onboarding.OnboardingScreen
import com.alicious.streambox.presentation.screens.carsetup.CarSetupScreen
import com.alicious.streambox.platform.CarSetupControl
import com.alicious.streambox.presentation.screens.paywall.PaywallScreen
import com.alicious.streambox.presentation.screens.player.PlayerScreen
import com.alicious.streambox.presentation.screens.privacy.PrivacyScreen
import com.alicious.streambox.presentation.screens.search.SearchScreen
import com.alicious.streambox.presentation.screens.settings.SettingsScreen
import com.alicious.streambox.presentation.theme.StreamBoxColors
import com.alicious.streambox.presentation.theme.StreamBoxTheme
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import com.alicious.streambox.resources.Res
import com.alicious.streambox.resources.nav_cast
import com.alicious.streambox.resources.nav_favorites
import com.alicious.streambox.resources.nav_home
import com.alicious.streambox.resources.nav_settings

@Serializable
data object MainDestination

@Serializable
data object OnboardingDestination

@Serializable
data object PrivacyDestination

@Serializable
data object CarSetupDestination

@Serializable
data object AboutDestination

@Serializable
data object PaywallDestination

@Serializable
data class AddSourceDestination(val tab: String = "m3u")

@Serializable
data object VideosDestination

@Serializable
data object SearchDestination

@Serializable
data class ChannelsDestination(val playlistId: String)

@Serializable
data class MediaLibraryDestination(val playlistId: String)

/** [resumeSession]: adopt what the session already plays (a media-server item) and start nothing. */
@Serializable
data class PlayerDestination(
    val channelId: String = "",
    val localVideoId: String? = null,
    val resumeSession: Boolean = false,
)

@Composable
fun App() {
    StreamBoxTheme {
        val mainViewModel: MainViewModel = koinViewModel()
        val onboardingCompleted by mainViewModel.onboardingCompleted.collectAsStateWithLifecycle()
        var startDestination by remember { mutableStateOf<Any?>(null) }

        LaunchedEffect(onboardingCompleted) {
            if (onboardingCompleted != null && startDestination == null) {
                startDestination = if (onboardingCompleted == true) {
                    MainDestination
                } else {
                    OnboardingDestination
                }
            }
        }

        if (startDestination == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StreamBoxColors.Bg),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = StreamBoxColors.Teal)
            }
            return@StreamBoxTheme
        }

        val navController = rememberNavController()
        NavHost(
            navController = navController,
            startDestination = startDestination!!,
        ) {
            composable<OnboardingDestination> {
                OnboardingScreen(
                    onAddPlaylist = {
                        mainViewModel.completeOnboarding()
                        navController.navigate(AddSourceDestination("m3u")) {
                            popUpTo(OnboardingDestination) { inclusive = true }
                        }
                    },
                    onAddXtream = {
                        mainViewModel.completeOnboarding()
                        navController.navigate(AddSourceDestination("xtream")) {
                            popUpTo(OnboardingDestination) { inclusive = true }
                        }
                    },
                )
            }
            composable<MainDestination> {
                val tab by mainViewModel.tab.collectAsStateWithLifecycle()
                val showCarSetup by mainViewModel.showCarSetup.collectAsStateWithLifecycle()
                LaunchedEffect(showCarSetup) {
                    if (showCarSetup) {
                        mainViewModel.onCarSetupAutoOpened()
                        navController.navigate(CarSetupDestination)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(StreamBoxColors.Bg)
                        .statusBarsPadding(),
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        when (tab) {
                            MainTab.Home -> HomeScreen(
                                onAddPlaylist = {
                                    navController.navigate(AddSourceDestination("m3u"))
                                },
                                onOpenPlaylist = { id ->
                                    navController.navigate(ChannelsDestination(id))
                                },
                                onOpenLibrary = { id ->
                                    navController.navigate(MediaLibraryDestination(id))
                                },
                                onOpenVideos = if (LocalVideoFiles.isSupported) {
                                    { navController.navigate(VideosDestination) }
                                } else {
                                    null
                                },
                                onOpenSearch = { navController.navigate(SearchDestination) },
                                onOpenBrowser = if (BrowserControl.isSupported) {
                                    { BrowserControl.open?.invoke { navController.navigate(PlayerDestination(resumeSession = true)) } }
                                } else null,
                            )
                            MainTab.Favorites -> FavoritesScreen(
                                onPlayChannel = { id ->
                                    navController.navigate(PlayerDestination(id))
                                },
                            )
                            MainTab.Cast -> CastScreen()
                            MainTab.Settings -> SettingsScreen(
                                onOpenPrivacy = {
                                    navController.navigate(PrivacyDestination)
                                },
                                onOpenAbout = {
                                    navController.navigate(AboutDestination)
                                },
                                onOpenCarSetup = if (CarSetupControl.isSupported) {
                                    { navController.navigate(CarSetupDestination) }
                                } else null,
                            )
                        }
                    }
                    NowPlayingBar(
                        onOpenChannel = { id -> navController.navigate(PlayerDestination(id)) },
                        onOpenLocalVideo = { id -> navController.navigate(PlayerDestination(localVideoId = id)) },
                        onOpenServerItem = { navController.navigate(PlayerDestination(resumeSession = true)) },
                    )
                    BottomNavBar(
                        active = tab,
                        onHome = { mainViewModel.selectTab(MainTab.Home) },
                        onFavorites = { mainViewModel.selectTab(MainTab.Favorites) },
                        onSettings = { mainViewModel.selectTab(MainTab.Settings) },
                        homeLabel = stringResource(Res.string.nav_home),
                        favoritesLabel = stringResource(Res.string.nav_favorites),
                        settingsLabel = stringResource(Res.string.nav_settings),
                        onCast = if (CastReceiverControl.isSupported) {
                            { mainViewModel.selectTab(MainTab.Cast) }
                        } else {
                            null
                        },
                        castLabel = stringResource(Res.string.nav_cast),
                    )
                }
            }
            composable<AddSourceDestination> { entry ->
                val route = entry.toRoute<AddSourceDestination>()
                val initialTab = when (route.tab.lowercase()) {
                    "xtream" -> AddSourceTab.XTREAM
                    "media_server" -> AddSourceTab.MEDIA_SERVER
                    else -> AddSourceTab.M3U
                }
                AddSourceScreen(
                    initialTab = initialTab,
                    onBack = {
                        if (!navController.popBackStack()) {
                            navController.navigate(MainDestination)
                        }
                    },
                    onImported = { playlistId ->
                        mainViewModel.selectTab(MainTab.Home)
                        navController.navigate(MainDestination) {
                            launchSingleTop = true
                        }
                        navController.navigate(ChannelsDestination(playlistId)) {
                            launchSingleTop = true
                        }
                    },
                    onMediaServerAdded = { playlistId ->
                        mainViewModel.selectTab(MainTab.Home)
                        navController.navigate(MainDestination) {
                            launchSingleTop = true
                        }
                        navController.navigate(MediaLibraryDestination(playlistId)) {
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable<ChannelsDestination> { entry ->
                val route = entry.toRoute<ChannelsDestination>()
                ChannelsScreen(
                    playlistId = route.playlistId,
                    onOpenLocalVideo = { id -> navController.navigate(PlayerDestination(localVideoId = id)) },
                    onOpenServerItem = { navController.navigate(PlayerDestination(resumeSession = true)) },
                    onOpenMoviesAndSeries = {
                        navController.navigate(MediaLibraryDestination(route.playlistId)) { launchSingleTop = true }
                    },
                    onBack = { navController.popBackStack() },
                    onPlayChannel = { channelId ->
                        navController.navigate(PlayerDestination(channelId))
                    },
                )
            }
            composable<MediaLibraryDestination> { entry ->
                val route = entry.toRoute<MediaLibraryDestination>()
                MediaLibraryScreen(
                    playlistId = route.playlistId,
                    onBack = { navController.popBackStack() },
                    onPlay = { navController.navigate(PlayerDestination(resumeSession = true)) },
                    onOpenChannel = { id -> navController.navigate(PlayerDestination(id)) },
                    onOpenLocalVideo = { id -> navController.navigate(PlayerDestination(localVideoId = id)) },
                )
            }
            composable<PlayerDestination> { entry ->
                val route = entry.toRoute<PlayerDestination>()
                PlayerScreen(
                    channelId = route.channelId,
                    localVideoId = route.localVideoId,
                    resumeSession = route.resumeSession,
                    onBack = { navController.popBackStack() },
                )
            }
            composable<VideosDestination> {
                VideosScreen(
                    onBack = { navController.popBackStack() },
                    onOpenLocalVideo = { id -> navController.navigate(PlayerDestination(localVideoId = id)) },
                    onOpenChannel = { id -> navController.navigate(PlayerDestination(id)) },
                    onOpenServerItem = { navController.navigate(PlayerDestination(resumeSession = true)) },
                )
            }
            composable<SearchDestination> {
                SearchScreen(
                    onBack = { navController.popBackStack() },
                    // The search screen already started the channel with its own queue; the player must not restart it.
                    onPlayChannel = { id -> navController.navigate(PlayerDestination(id, resumeSession = true)) },
                    onOpenChannel = { id -> navController.navigate(PlayerDestination(id)) },
                    onOpenLocalVideo = { id -> navController.navigate(PlayerDestination(localVideoId = id)) },
                    onOpenServerItem = { navController.navigate(PlayerDestination(resumeSession = true)) },
                )
            }
            composable<CarSetupDestination> {
                CarSetupScreen(
                    onClose = { navController.popBackStack() },
                )
            }
            composable<PrivacyDestination> {
                PrivacyScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable<AboutDestination> {
                AboutScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable<PaywallDestination> {
                PaywallScreen(
                    onBack = { navController.popBackStack() },
                )
            }
        }
    }
}
