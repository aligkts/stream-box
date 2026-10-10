# CarPlay Video (Phase 8a: car display) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let users browse Channels, Favorites, and Recent on the CarPlay display and play a channel there, without touching the phone.

**Architecture:** A thin Swift CarPlay layer in `iosApp` builds templates and reads data through a callback facade (`CarCatalog`) over the existing shared Kotlin repository. Playback moves to a process-wide `PlaybackSession` singleton so the phone UI and the car UI drive one player.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, SQLDelight 2.3.2, Koin, Swift, CarPlay framework (iOS 26.4+ APIs), AVFoundation, MediaPlayer.

**Spec:** `docs/superpowers/specs/2026-10-11-carplay-video-design.md`

## Global Constraints

- iOS only; Android behaviour must not change beyond the `PlaybackSession` refactor.
- Deployment target stays iOS 15.3. Every CarPlay type and call is gated on `iOS 26.4` availability.
- The car display must work without any interaction on the iPhone.
- Never present video when the session disallows it; no copy anywhere promises playback while driving.
- Never log XTREAM passwords or stream URLs.
- Every new user-facing string exists in EN and TR.
- Nothing is paywalled in this phase.
- Single branch `main`. Package `com.alicious.streambox`.
- The Xcode project does not use synchronized folders: every new Swift or resource file must be added to `iosApp/iosApp.xcodeproj/project.pbxproj` (file reference, group, build phase).
- Run all Kotlin tests with `./gradlew :shared:iosSimulatorArm64Test`.
- Build iOS with `xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator -destination 'generic/platform=iOS Simulator' build`.

## Review Focus

1. **App launched from the car with the phone UI never opened:** Koin and the database must be ready; the car lists load. (Task 4)
2. **Existing user upgrades from schema 1:** playlists, channels, and favorites survive; Recent starts empty. (Task 2)
3. **A category with more channels than `CPListTemplate.maximumItemCount`:** the list is truncated with a "Showing first N of M" header, not dropped or crashed. (Task 5)
4. **Phone player screen closed while the car is playing:** playback continues on the car. (Task 3)
5. **Playlist refreshed or deleted on the phone while the car shows its channels:** the car list updates or pops to root; a stale channel id never crashes `play`. (Tasks 3, 5)

## File Structure

| File | Responsibility |
|------|----------------|
| `shared/src/commonMain/sqldelight/com/alicious/streambox/db/RecentChannel.sq` | Recent table queries |
| `shared/src/commonMain/sqldelight/com/alicious/streambox/db/migrations/1.sqm` | Schema 1 → 2 |
| `shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackSession.kt` | Single shared player, queue, current channel |
| `shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarCatalog.kt` | Callback facade over the repository for Swift |
| `shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarPlayBridge.kt` | Koin bootstrap and accessors for Swift |
| `shared/src/commonMain/kotlin/com/alicious/streambox/player/AirPlayButton.kt` (+ `.ios.kt`, `.android.kt`) | AirPlay route picker |
| `iosApp/iosApp/CarPlay/CarPlaySceneDelegate.swift` | Scene lifecycle |
| `iosApp/iosApp/CarPlay/CarPlayBrowser.swift` | Tabs and list templates |
| `iosApp/iosApp/CarPlay/CarPlayNowPlaying.swift` | Now Playing info, remote commands, audio fallback, error alert |
| `iosApp/iosApp/CarPlay/CarPlayLogoLoader.swift` | Async logo loading with in-memory cache |
| `iosApp/iosApp/CarPlay/CarPlay.xcstrings` | Car-side strings, EN + TR |
| `iosApp/iosApp/iosApp.entitlements` | `com.apple.developer.carplay-video` |

---

### Task 1: CarPlay scene scaffold and video-path verification

This task answers the spec's §9 question. **It ends with a hard stop for review.**

**Files:**
- Create: `iosApp/iosApp/iosApp.entitlements`, `iosApp/iosApp/CarPlay/CarPlaySceneDelegate.swift`
- Modify: `iosApp/iosApp/Info.plist`, `iosApp/iosApp.xcodeproj/project.pbxproj`, `docs/ROADMAP.md`

**Interfaces:**
- Produces: `@available(iOS 26.4, *) final class CarPlaySceneDelegate: UIResponder, CPTemplateApplicationSceneDelegate` with `var interfaceController: CPInterfaceController?`.

- [ ] **Step 1:** In `docs/ROADMAP.md`, add "Phase 8 — CarPlay video" with unchecked items 8a (car display), 8b (phone as remote), 8c (DLNA receiver + paywall), list this plan's eight tasks under 8a, and set "Current focus" to 8a.
- [ ] **Step 2:** Create `iosApp.entitlements` with `com.apple.developer.carplay-video = true`; set `CODE_SIGN_ENTITLEMENTS = iosApp/iosApp.entitlements` in both build configurations.
- [ ] **Step 3:** In `Info.plist`, set `UIApplicationSupportsMultipleScenes` to `true` and add a `CPTemplateApplicationSceneSessionRoleApplication` configuration named `CarPlay` with delegate class `$(PRODUCT_MODULE_NAME).CarPlaySceneDelegate`.
- [ ] **Step 4:** Implement `CarPlaySceneDelegate` with a throwaway root: one `CPListTemplate` containing a single `CPListItem` titled "Test stream" whose `playbackConfiguration` is `CPPlaybackConfiguration(preferredPresentation: .video, playbackAction: .play, elapsedTime: .zero, duration: .zero)`. Its handler plays the first URL in `docs/samples/screenshot-demo.m3u` with a plain `AVPlayer` held by the delegate.
- [ ] **Step 5:** Build, run in the iOS Simulator, open I/O → External Displays → CarPlay, launch StreamBox on the car display, select the item.
- [ ] **Step 6:** Record in the plan file, under this task, the observed answers to: (a) does the scene launch in the simulator without an approved profile? (b) does `interfaceController.carTraitCollection` / session report `supportsVideoPlayback`? (c) does the video appear on the car display with no extra code? (d) does the phone scene still launch normally via SwiftUI `WindowGroup`?
- [ ] **Step 7: STOP.** Report the four answers. If (c) is "no" or (d) is "no", the spec's §5.2 / §5.6 / §5.8 must be revised and re-approved before Task 2.
- [ ] **Step 8:** Commit: `feat(carplay): scene scaffold and entitlement`.

---

### Task 2: Recently watched storage

**Files:**
- Create: `shared/src/commonMain/sqldelight/com/alicious/streambox/db/RecentChannel.sq`, `.../db/migrations/1.sqm`
- Modify: `.../db/StreamBoxSchema.sq`, `domain/repository/PlaylistRepository.kt`, `data/repository/SqlDelightPlaylistRepository.kt`, `shared/build.gradle.kts`, `gradle/libs.versions.toml`, `docs/MIGRATIONS.md`
- Test: `shared/src/iosTest/kotlin/com/alicious/streambox/data/repository/RecentChannelsTest.kt`, `.../data/local/MigrationTest.kt`

**Interfaces:**
- Produces on `PlaylistRepository`: `fun observeRecents(): Flow<List<Channel>>` (newest first) and `suspend fun markWatched(channelId: String)`.
- Constant: `const val MAX_RECENTS = 50` in `SqlDelightPlaylistRepository`'s companion.

- [ ] **Step 1:** Add `kotlinx-coroutines-test` (version ref `coroutines`) to the catalog and to `commonTest`. Tests use `NativeSqliteDriver` via `inMemoryDriver(StreamBoxDatabase.Schema)` in `iosTest`.
- [ ] **Step 2: Write failing tests** in `RecentChannelsTest`:
  - `markWatched_listsNewestFirst`: mark A then B → `observeRecents().first()` ids are `[B, A]`.
  - `markWatched_sameChannelTwice_keepsOneRow`: mark A, B, A → `[A, B]`.
  - `markWatched_capsAtFifty`: mark 51 distinct channels → size is 50 and the first-marked id is absent.
  - `deletePlaylist_removesItsRecents`: mark a channel, delete its playlist → empty.
  - `replacePlaylistContent_dropsRecentsForRemovedChannels`: mark A, replace content without A → `observeRecents()` is empty.
  - `markWatched_unknownChannel_isIgnored`: mark an id not in `channel` → empty, no throw.
- [ ] **Step 3:** Write failing `MigrationTest.migrate1to2_keepsDataAndAddsRecentTable`: execute the four schema-1 `CREATE TABLE` statements on a raw in-memory driver, insert one playlist and one channel with `is_favorite = 1`, run `StreamBoxDatabase.Schema.migrate(driver, 1, 2)`, then assert the favorite channel is still returned by `selectFavorites` and `recent_channel` exists and is empty.
- [ ] **Step 4:** Run `./gradlew :shared:iosSimulatorArm64Test`. Expected: compilation fails on `observeRecents` / `markWatched`.
- [ ] **Step 5:** Add to `StreamBoxSchema.sq` and as `1.sqm`:

```sql
CREATE TABLE recent_channel (
  channel_id TEXT NOT NULL PRIMARY KEY,
  last_watched_at INTEGER NOT NULL
);
```

- [ ] **Step 6:** In `RecentChannel.sq` define `upsert` (insert-or-replace), `selectRecentChannels` (inner join to `channel`, ordered by `last_watched_at DESC`), `pruneBeyond` (delete all but the newest N), `deleteOrphans` (rows with no matching channel), and `deleteByPlaylist`.
- [ ] **Step 7:** Implement `observeRecents` and `markWatched` (one transaction: skip if the channel does not exist, upsert, `deleteOrphans`, `pruneBeyond(MAX_RECENTS)`); call `deleteByPlaylist` inside the existing `deletePlaylist` transaction.
- [ ] **Step 8:** Run the tests. Expected: all pass.
- [ ] **Step 9:** Run `./gradlew :androidApp:assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 10:** Update `docs/MIGRATIONS.md` to schema version 2. Commit: `feat(db): recently watched channels (schema v2)`.

---

### Task 3: PlaybackSession and PlayerViewModel refactor

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackSession.kt`
- Modify: `di/Koin.kt`, `presentation/screens/player/PlayerViewModel.kt`, `analytics/Analytics.kt`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackSessionTest.kt`

**Interfaces:**
- Produces:

```kotlin
enum class PlaybackSurface { PHONE, CAR }

class PlaybackSession(
    playerFactory: StreamPlayerFactory,
    private val repository: PlaylistRepository,
    private val settingsRepository: SettingsRepository,
    private val analytics: Analytics,
    private val scope: CoroutineScope,
) {
    val player: StreamPlayer
    val state: StateFlow<PlaybackState>
    val current: StateFlow<Channel?>
    val hasPrevious: StateFlow<Boolean>
    val hasNext: StateFlow<Boolean>
    var carConnected: Boolean
    fun play(channelId: String, queue: List<String>, surface: PlaybackSurface)
    fun next()
    fun previous()
    fun togglePlayPause()
    fun retry()
    fun stop()
    fun onPhonePlayerClosed()   // stops only when carConnected is false
}
```

- Koin: `single { PlaybackSession(get(), get(), get(), get(), CoroutineScope(SupervisorJob() + Dispatchers.Main)) }`.
- Analytics: `AnalyticsEvents.PARAM_SURFACE = "surface"` with values `"phone"` / `"car"`.

For tests, `PlaybackSession` takes a `(…) -> StreamPlayer` creator internally so a `FakeStreamPlayer` can be injected; add an `internal` secondary constructor for that.

- [ ] **Step 1: Write failing tests** with a `FakeStreamPlayer` (records `setMedia` calls, exposes a mutable state) and a fake repository holding channels `a`, `b`, `c`:
  - `play_setsCurrentAndStartsMedia`: `play("b", ["a","b","c"], CAR)` → `current.value?.id == "b"`, fake received `b`'s URL.
  - `next_atEnd_doesNothing`: playing `c` → `next()` leaves `current` at `c`; `hasNext.value == false`.
  - `previous_atStart_doesNothing`: playing `a` → `previous()` leaves `a`; `hasPrevious.value == false`.
  - `next_movesThroughQueue`: playing `a` → `next()` → `b`.
  - `play_unknownChannelId_keepsCurrentAndDoesNotThrow`.
  - `play_usesPlaylistUserAgentBeforeSettingsDefault`.
  - `reachingPlaying_marksWatchedOnce`: fake state → `Playing` twice for one channel → repository `markWatched` called once with that id.
  - `mutedStateSurvivesChannelChange`.
  - `onPhonePlayerClosed_withCarConnected_keepsPlaying` and `..._withoutCar_stops` (fake `release` called).
- [ ] **Step 2:** Run tests. Expected: FAIL, `PlaybackSession` unresolved.
- [ ] **Step 3:** Implement `PlaybackSession`. It owns the play-success / play-failure analytics currently in `PlayerViewModel`, adding `PARAM_SURFACE`.
- [ ] **Step 4:** Run tests. Expected: PASS.
- [ ] **Step 5:** Refactor `PlayerViewModel` to take `PlaybackSession` instead of `StreamPlayerFactory`: `player` becomes `session.player`; `playChannelAt`, `playNext`, `playPrevious`, `togglePlayPause`, `retry` delegate to the session with the playlist's channel ids as the queue and `PlaybackSurface.PHONE`; `ui.channel`, `hasPrevious`, `hasNext` are collected from the session; `onCleared` calls `session.onPhonePlayerClosed()` instead of `player.release()`. Sleep timer, mute, PiP, and landscape lock stay in the view model. Update the Koin `viewModel` block.
- [ ] **Step 6:** Run `./gradlew :shared:iosSimulatorArm64Test :androidApp:assembleDebug`. Expected: tests pass, build succeeds.
- [ ] **Step 7:** Manual regression on the iOS Simulator and an Android emulator: play a channel, next/previous, mute, PiP, sleep timer, back out and reopen another channel.
- [ ] **Step 8:** Commit: `refactor(player): shared PlaybackSession`.

---

### Task 4: CarCatalog and Swift bridge

**Files:**
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarCatalog.kt`, `.../carplay/CarPlayBridge.kt`
- Modify: `shared/src/iosMain/kotlin/com/alicious/streambox/MainViewController.kt`
- Test: `shared/src/iosTest/kotlin/com/alicious/streambox/carplay/CarCatalogTest.kt`

**Interfaces:**
- Produces:

```kotlin
fun interface Cancellable { fun cancel() }

data class CarCategory(val id: String?, val name: String, val channelCount: Int)  // id == null → uncategorized

class CarCatalog(private val repository: PlaylistRepository, private val scope: CoroutineScope) {
    fun observePlaylists(onChange: (List<Playlist>) -> Unit): Cancellable
    fun observeCategories(playlistId: String, otherLabel: String, onChange: (List<CarCategory>) -> Unit): Cancellable
    fun observeChannels(playlistId: String, categoryId: String?, onChange: (List<Channel>) -> Unit): Cancellable
    fun observeFavorites(onChange: (List<Channel>) -> Unit): Cancellable
    fun observeRecents(onChange: (List<Channel>) -> Unit): Cancellable
}

object CarPlayBridge {
    fun ensureStarted()          // idempotent Koin start; safe from any scene
    val catalog: CarCatalog
    val session: PlaybackSession
    val analytics: Analytics
}
```

  `observeChannels(playlistId, null)` returns only uncategorized channels. Callbacks are delivered on the main thread.

- [ ] **Step 1: Write failing tests:**
  - `categories_includeOtherOnlyWhenUncategorizedChannelsExist`: two categories plus one channel with `categoryId = null` → three entries, last is `CarCategory(null, "Other", 1)`; without that channel → two entries.
  - `categories_reportChannelCounts`.
  - `observeChannels_nullCategory_returnsOnlyUncategorized`.
  - `cancel_stopsFurtherCallbacks`: cancel, then toggle a favorite → callback count unchanged.
- [ ] **Step 2:** Run tests. Expected: FAIL.
- [ ] **Step 3:** Implement `CarCatalog`.
- [ ] **Step 4:** Move the `IosKoin` initialisation out of `MainViewController.kt` into `CarPlayBridge.ensureStarted()`; `MainViewController()` calls it. This is what makes a car-first launch work.
- [ ] **Step 5:** Run tests and the iOS build. Expected: PASS, BUILD SUCCEEDED.
- [ ] **Step 6:** Commit: `feat(carplay): catalog facade and bridge`.

---

### Task 5: Car browser

**Files:**
- Create: `iosApp/iosApp/CarPlay/CarPlayBrowser.swift`, `CarPlayLogoLoader.swift`, `CarPlay.xcstrings`
- Modify: `CarPlaySceneDelegate.swift` (remove the Task 1 throwaway root), `project.pbxproj`

**Interfaces:**
- Consumes: `CarPlayBridge`, `CarCatalog`, `PlaybackSession.play(channelId:queue:surface:)`.
- Produces: `final class CarPlayBrowser { init(interfaceController: CPInterfaceController); func start(); func stop() }` and `static func truncate<T>(_ items: [T], limit: Int) -> (shown: [T], total: Int)`.

Strings (EN / TR):

| Key | EN | TR |
|-----|----|----|
| `tab.channels` | Channels | Kanallar |
| `tab.favorites` | Favorites | Favoriler |
| `tab.recent` | Recent | Son izlenenler |
| `category.other` | Other | Diğer |
| `empty.playlists` | Add a playlist on your iPhone | iPhone'unuzdan bir oynatma listesi ekleyin |
| `empty.favorites` | Channels you favorite appear here | Favorilediğiniz kanallar burada görünür |
| `empty.recent` | Channels you watch appear here | İzlediğiniz kanallar burada görünür |
| `list.truncated` | Showing first %1$d of %2$d | %2$d kanaldan ilk %1$d tanesi gösteriliyor |

- [ ] **Step 1:** Add an `iosAppTests` unit-test target if none exists and write failing `CarPlayBrowserTests`: `truncate` with 5 items and limit 3 → `shown.count == 3`, `total == 5`; with limit 10 → all 5; with empty input → empty and `total == 0`.
- [ ] **Step 2:** Run `xcodebuild test` for the test target. Expected: FAIL.
- [ ] **Step 3:** Implement `truncate` and `CarPlayLogoLoader` (`func image(for url: String?, completion: @escaping (UIImage?) -> Void)`, `NSCache`, `URLSession`, placeholder on nil or failure).
- [ ] **Step 4:** Implement `CarPlayBrowser`: `CPTabBarTemplate` with three `CPListTemplate`s; Channels drills playlists → categories → channels and skips the playlist level when there is exactly one playlist; each channel item carries the `.video` / `.play` `CPPlaybackConfiguration` and calls `session.play` with the visible ids as queue and `.car`; lists use `truncate(_, limit: CPListTemplate.maximumItemCount)` and set the section header to `list.truncated` when cut; `emptyViewTitleVariants` carry the empty strings; when a pushed playlist disappears from `observePlaylists`, pop to root.
- [ ] **Step 5:** Wire `CarPlaySceneDelegate`: on connect call `CarPlayBridge.shared.ensureStarted()`, set `session.carConnected = true`, track `carplay_connected` with `video_supported`, start the browser; on disconnect stop it and set `carConnected = false`.
- [ ] **Step 6:** Run the unit tests. Expected: PASS.
- [ ] **Step 7:** CarPlay Simulator checks, each must hold: three tabs appear; a single-playlist install opens on categories; a two-playlist install opens on playlists; toggling a favorite on the phone updates the car's Favorites without reconnecting; a playlist with more channels in one category than the limit shows the truncation header; deleting the playlist on the phone while its channels are shown pops the car to root; force-quitting the app and launching it from the car display shows the lists.
- [ ] **Step 8:** Commit: `feat(carplay): channel browser`.

---

### Task 6: Now Playing, audio fallback, and errors

**Files:**
- Create: `iosApp/iosApp/CarPlay/CarPlayNowPlaying.swift`
- Modify: `CarPlaySceneDelegate.swift`, `CarPlay.xcstrings`, `analytics/Analytics.kt`, `project.pbxproj`

**Interfaces:**
- Consumes: `PlaybackSession.state`, `.current`, `.next()`, `.previous()`, `.togglePlayPause()`, `.retry()`.
- Produces: `final class CarPlayNowPlaying { init(interfaceController: CPInterfaceController, sessionConfiguration: CPSessionConfiguration); func start(); func stop() }`.
- Analytics: `CARPLAY_CONNECTED = "carplay_connected"`, `CARPLAY_PLAY_STARTED = "carplay_play_started"`, `PARAM_VIDEO_SUPPORTED = "video_supported"`, `PARAM_SOURCE = "source"` (`channels` | `favorites` | `recent`).

Strings: `error.title` "Can't play this channel" / "Bu kanal oynatılamıyor"; `error.retry` "Retry" / "Tekrar dene"; `error.close` "Close" / "Kapat".

- [ ] **Step 1:** Implement Now Playing info (title = channel name, artist = playlist name, artwork = logo via `CarPlayLogoLoader`, `MPNowPlayingInfoPropertyIsLiveStream = true`) updated whenever `session.current` changes.
- [ ] **Step 2:** Register `MPRemoteCommandCenter` play, pause, togglePlayPause, nextTrack, previousTrack against the session; enable next/previous from `hasNext` / `hasPrevious`.
- [ ] **Step 3:** When `sessionConfiguration.supportsVideoPlayback` is false, build channel items with `.audio` presentation instead of `.video` and push `CPNowPlayingTemplate.shared` after `play`. Expose this as a `preferredPresentation` value the browser reads.
- [ ] **Step 4:** On `PlaybackState.Error`, present a `CPAlertTemplate` with `error.title` and two actions: Retry → `session.retry()`, Close → dismiss. Present at most one alert at a time.
- [ ] **Step 5:** Track `carplay_play_started` with the originating tab as `source`.
- [ ] **Step 6:** CarPlay Simulator checks: Now Playing shows the channel name and logo; steering-wheel style next/previous (simulator hardware keys) change channel; a channel with an invalid URL shows the alert and Retry re-attempts; with the simulator's video capability off, a channel plays as audio and Now Playing is shown; no stream URL appears in the Xcode console.
- [ ] **Step 7:** Commit: `feat(carplay): now playing, audio fallback, error alert`.

---

### Task 7: AirPlay button on the phone player

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/player/AirPlayButton.kt`, `iosMain/.../player/AirPlayButton.ios.kt`, `androidMain/.../player/AirPlayButton.android.kt`
- Modify: `presentation/screens/player/PlayerScreen.kt`, `iosMain/.../player/StreamPlayer.ios.kt`

**Interfaces:**
- Produces: `@Composable expect fun AirPlayButton(modifier: Modifier = Modifier)` — iOS renders an `AVRoutePickerView` in a 48dp box tinted white; Android renders nothing.

- [ ] **Step 1:** Set `allowsExternalPlayback = true` on the `AVPlayer` in `IosStreamPlayer`.
- [ ] **Step 2:** Implement the three files; place `AirPlayButton()` in the player top bar immediately before the PiP `IconButton` (`PlayerScreen.kt`, near line 215).
- [ ] **Step 3:** Build both platforms. Expected: BUILD SUCCESSFUL on each.
- [ ] **Step 4:** On the iOS Simulator the button appears and opens the route picker; on Android the top bar is unchanged.
- [ ] **Step 5:** Commit: `feat(player): AirPlay route picker`.

---

### Task 8: Documentation and full regression

**Files:**
- Modify: `docs/PRD.md`, `docs/ARCHITECTURE.md`, `docs/ROADMAP.md`, `docs/STORE.md`

- [ ] **Step 1:** `PRD.md`: add "CarPlay video (car display)" to the feature matrix as free; record the paywall model (own channels free and unlimited; casts free for 10, then Pro; one-time purchase); remove CarPlay from any non-goal wording.
- [ ] **Step 2:** `ARCHITECTURE.md`: add `PlaybackSession`, `CarCatalog`, `CarPlayBridge`, and the `iosApp/CarPlay` layer; add the `recent_channel` table.
- [ ] **Step 3:** `STORE.md`: add a CarPlay note — describe as "watch on the car display in supported vehicles when parked"; never mention watching while driving.
- [ ] **Step 4:** Run `./gradlew :shared:iosSimulatorArm64Test :androidApp:assembleDebug` and the iOS build. Expected: all green.
- [ ] **Step 5:** Full manual pass of spec §10 (phone, Android, CarPlay Simulator).
- [ ] **Step 6:** Check off 8a in `docs/ROADMAP.md`, leaving "Real-vehicle test (after entitlement approval)" unchecked. Commit: `docs: CarPlay video phase 8a`.
