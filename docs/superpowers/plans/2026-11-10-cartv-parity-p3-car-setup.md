# P3.2 Car Setup Onboarding Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A one-time, re-openable iPhone "Car setup" screen explains the car features and asks for Location and Local Network in context; the car side never triggers either prompt.

**Architecture:** Shared policy/store/view model in `commonMain` with a `CarSetupPlatform` interface that iOS fills through the `CarSetupControl` hook object (same pattern as `CastReceiverControl`). iOS installs hooks (CLLocationManager holder, Settings URL, short `.setup` receiver run), `CarGate` stops requesting, and both car Cast tabs check the persisted "local network asked" flag before starting the receiver.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Koin, SQLDelight-backed `SettingsRepository`, SwiftUI/CarPlay, CoreLocation.

**Spec:** `docs/superpowers/specs/2026-11-10-car-setup-onboarding-design.md`

## Global Constraints

- Package `com.alicious.streambox`; work on `main`; commits end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- English only: new strings go to `shared/src/commonMain/composeResources/values/strings.xml` (and `iosApp/iosApp/en.lproj` if any Swift string table is used). Never add `values-tr` / `tr.lproj` entries.
- Build iOS only with Xcode 26.5: `DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`. Never Xcode 27.
- Koin: explicit `viewModel { ... }` for the new view model; `KoinGraphTest` must resolve it.
- Never log permission details beyond state names; analytics events carry no parameters.
- Settings keys (exact): `car_setup_shown` = `"true"`, `local_network_asked` = `"true"`, DLNA device id key `dlna_udn`.
- Car-window strings (exact): location — `Open StreamBox on your iPhone → Car setup to allow Location`; local network — `Open StreamBox on your iPhone → Car setup to allow Local Network`.
- New Swift files must be added to `iosApp/iosApp.xcodeproj/project.pbxproj` (no synchronized groups).
- No user-visible "VLC".

## Review Focus

1. Existing user whose receiver has run before (owner's phone, car test 2026-11-11): car Cast tab must keep starting without a new prompt — migration test in Task 1.
2. Setup screen closed by back gesture instead of Done: still marks shown, never auto-shows again — view model test in Task 2 (`dismissMarksShown`).
3. Playback active on launch (mini player / car playing): auto-show waits until idle, then shows once — policy test in Task 1 and wiring in Task 2.
4. Location granted on the phone while the car window is connected: video becomes available without reconnecting — Task 3 delegate path, simulator check in Task 4.
5. Local-network "Allow" pressed, screen closed within the run window: receiver still stops — Task 3 timer owned by the hook object, not the screen.

---

### Task 1: Shared policy, store and platform interface

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/domain/carsetup/CarSetupPolicy.kt`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/domain/carsetup/CarSetupStore.kt`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/CarSetupControl.kt`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/dlna/DlnaKeys.kt`
- Modify: `shared/src/iosMain/kotlin/com/alicious/streambox/dlna/DlnaBridge.kt` (use `DlnaKeys.UDN` instead of private `KEY_UDN`)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt` (single `CarSetupStore`; launch `load()` at startup next to the `ChannelSearchBackfill` run)
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/domain/carsetup/CarSetupPolicyTest.kt`, `CarSetupStoreTest.kt`

**Interfaces:**
- Produces:
  - `enum class LocationStatus { NOT_DETERMINED, GRANTED, DENIED }`
  - `enum class PermissionRow { ALLOW, GRANTED, OPEN_SETTINGS, ASKED }`
  - `object CarSetupPolicy { fun shouldAutoShow(supported: Boolean, onboardingCompleted: Boolean, alreadyShown: Boolean, playbackIdle: Boolean): Boolean; fun locationRow(status: LocationStatus): PermissionRow; fun localNetworkRow(asked: Boolean): PermissionRow }`
  - `class CarSetupStore(settings: SettingsRepository) { val shown: StateFlow<Boolean?>; val localNetworkAsked: StateFlow<Boolean>; suspend fun load(); suspend fun markShown(); suspend fun markLocalNetworkAsked() }` — `shown` is `null` until `load()` finishes.
  - `interface CarSetupPlatform { val isSupported: Boolean; val locationStatus: StateFlow<LocationStatus>; fun requestLocation(); fun openAppSettings(); fun askLocalNetwork() }`
  - `object CarSetupControl : CarSetupPlatform` with settable hooks `var requestLocationHook: (() -> Unit)?`, `var openAppSettingsHook: (() -> Unit)?`, `var askLocalNetworkHook: (() -> Unit)?`; `isSupported = requestLocationHook != null`; `fun reportLocationStatus(status: LocationStatus)`.
  - `object DlnaKeys { const val UDN = "dlna_udn" }`

- [ ] **Step 1: Write failing tests**

`CarSetupPolicyTest`:
- `showsForNewOrExistingUserOnceIdle`: `shouldAutoShow(true, true, false, true)` is true.
- `neverOnUnsupportedPlatform`: `shouldAutoShow(false, true, false, true)` false.
- `waitsForOnboarding`: `(true, false, false, true)` false.
- `notAgainAfterShown`: `(true, true, true, true)` false.
- `waitsWhilePlaying`: `(true, true, false, false)` false.
- `locationRows`: NOT_DETERMINED→ALLOW, GRANTED→GRANTED, DENIED→OPEN_SETTINGS.
- `localNetworkRows`: false→ALLOW, true→ASKED.

`CarSetupStoreTest` (with `FakeSettingsRepository`):
- `shownIsNullUntilLoaded`, then `false` after `load()` on empty settings.
- `markShownPersists`: after `markShown()`, `values["car_setup_shown"] == "true"`, and a new store's `load()` gives `shown == true`.
- `markLocalNetworkAskedPersists`: `values["local_network_asked"] == "true"`, flow `true`.
- `migrationSetsAskedWhenReceiverRanBefore`: settings with `dlna_udn` present → after `load()`, `localNetworkAsked.value == true` and `values["local_network_asked"] == "true"`.
- `noMigrationWithoutDeviceId`: empty settings → `false`.

- [ ] **Step 2: Run, expect FAIL (unresolved references)**

Run: `./gradlew :shared:iosSimulatorArm64Test --tests '*CarSetup*'`

- [ ] **Step 3: Implement the four files, the `DlnaBridge` key change and Koin wiring**

- [ ] **Step 4: Run the same command, expect PASS; then the full shared suite** `./gradlew :shared:iosSimulatorArm64Test` (0 failures)

- [ ] **Step 5: Commit** `feat(car-setup): policy, flags with local-network migration, platform hooks (P3.2)`

---

### Task 2: Car setup screen, auto-show and Settings entry

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/carsetup/CarSetupViewModel.kt`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/carsetup/CarSetupScreen.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/App.kt` (`@Serializable data object CarSetupDestination`; `composable<CarSetupDestination>`; inside `composable<MainDestination>` a `LaunchedEffect` that navigates once when `mainViewModel.showCarSetup` is true)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/main/MainViewModel.kt` (`val showCarSetup: StateFlow<Boolean>` from `CarSetupPolicy.shouldAutoShow` over `platform.isSupported`, onboarding flow, `store.shown` (null → false), `session.playbackIdle`)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/settings/SettingsScreen.kt` (new `onOpenCarSetup: (() -> Unit)?` parameter; `SettingsNavRow` "Car setup" only when non-null) and its call site in `App.kt` (pass non-null only when `CarSetupControl.isSupported`)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt` (`viewModel { CarSetupViewModel(store = get(), platform = CarSetupControl, analytics = get()) }`; `MainViewModel` gets `store`, `platform`, `session` if not already)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/analytics/Analytics.kt` (`CAR_SETUP_SHOWN = "car_setup_shown"`, `CAR_SETUP_DONE = "car_setup_done"`)
- Modify: `shared/src/commonMain/composeResources/values/strings.xml`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/carsetup/CarSetupViewModelTest.kt`, `MainViewModel` test (extend existing test file if one exists, otherwise create `MainViewModelCarSetupTest.kt`), `shared/src/iosTest/.../di/KoinGraphTest.kt`

**Interfaces:**
- Consumes: Task 1 `CarSetupStore`, `CarSetupPlatform`, `CarSetupPolicy`, `PermissionRow`, `LocationStatus`.
- Produces: `data class CarSetupUi(val location: PermissionRow, val localNetwork: PermissionRow)`; `class CarSetupViewModel(store, platform, analytics) { val ui: StateFlow<CarSetupUi>; fun allowLocation(); fun openSettings(); fun allowLocalNetwork(); fun dismiss() }`; `CarSetupScreen(onClose: () -> Unit, viewModel = koinViewModel())`.

Strings (exact English copy):
- `car_setup_title` "Car setup"
- `car_setup_watch_title` "Watch on the car screen" / `car_setup_watch_body` "Video plays on the car display only while parked. Audio keeps playing while you drive."
- `car_setup_cast_title` "Cast" / `car_setup_cast_body` "Send videos from other apps to StreamBox and play them in the car."
- `car_setup_mirror_title` "Mirror" / `car_setup_mirror_body` "Show your iPhone screen on the car display."
- `car_setup_videos_title` "My videos" / `car_setup_videos_body` "Add your own videos and watch them in the car."
- `car_setup_location_title` "Location" / `car_setup_location_body` "Used only to tell whether the car is parked."
- `car_setup_network_title` "Local network" / `car_setup_network_body` "Lets other apps find StreamBox to send videos."
- `car_setup_allow` "Allow", `car_setup_open_settings` "Open Settings", `car_setup_asked` "Asked", `car_setup_allowed` "Allowed", `car_setup_done` "Done"
- `settings_car_setup` "Car setup"

- [ ] **Step 1: Write failing tests** (fake `CarSetupPlatform` with a `MutableStateFlow<LocationStatus>` and call counters)
- `rowsFollowStatusAndFlag`: platform `DENIED`, flag false → `CarSetupUi(OPEN_SETTINGS, ALLOW)`; platform → `GRANTED` and `store.markLocalNetworkAsked()` → `CarSetupUi(GRANTED, ASKED)`.
- `allowLocationCallsPlatform`: one `requestLocation()` call.
- `openSettingsCallsPlatform`: one `openAppSettings()` call.
- `allowLocalNetworkAsksAndMarks`: one `askLocalNetwork()` call and `store.localNetworkAsked.value == true`.
- `dismissMarksShown`: `dismiss()` → `store.shown.value == true`, analytics recorded `car_setup_done` with empty params.
- `initTracksShown`: analytics recorded `car_setup_shown` with empty params.
- MainViewModel: `showCarSetupTrueWhenIdleAndNotShown`, `showCarSetupFalseWhilePlaying`, `showCarSetupFalseAfterShown`.
- `KoinGraphTest` resolves `CarSetupViewModel`.

- [ ] **Step 2: Run, expect FAIL** — `./gradlew :shared:iosSimulatorArm64Test --tests '*CarSetup*' --tests '*MainViewModel*' --tests '*KoinGraphTest*'`

- [ ] **Step 3: Implement view model, screen, navigation, Settings row, strings, Koin, analytics.** Screen: scrollable column with the four feature sections, two permission rows (trailing button or label per `PermissionRow`: ALLOW → "Allow" button, GRANTED → "Allowed" with check, OPEN_SETTINGS → "Open Settings" button, ASKED → "Asked" label), "Done" primary button. Both "Done" and back call `viewModel.dismiss()` then `onClose()`. Use existing `StreamBoxColors`, `StreamBoxPrimaryButton`, `SettingsNavRow` style.

- [ ] **Step 4: Run, expect PASS; then full shared suite and `./gradlew :androidApp:assembleDebug`**

- [ ] **Step 5: Commit** `feat(car-setup): one-time car setup screen with Settings entry (P3.2)`

---

### Task 3: iOS hooks, car-side prompts removed, Cast tab gate

**Files:**
- Create: `iosApp/iosApp/CarSetup/CarSetupHooks.swift` (add to `project.pbxproj`)
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/carsetup/CarSetupBridge.kt`
- Modify: `iosApp/iosApp/iOSApp.swift` (install hooks; phone Cast start hook also calls `CarSetupBridge.shared.markLocalNetworkAsked()`)
- Modify: `iosApp/iosApp/Dlna/DlnaReceiverDemand.swift` (`Owner` gains `setup`)
- Modify: `iosApp/iosApp/CarWindow/CarGate.swift` (no `requestWhenInUseAuthorization`; start updates only when authorized; on authorization change to authorized, start updates)
- Modify: `iosApp/iosApp/CarWindow/CarWindowViews.swift` (`.noPermission` message → the exact location string; Cast view shows the exact local-network string for status `"needs-local-network"`)
- Modify: `iosApp/iosApp/CarWindow/CarWindowModel.swift` (`tabChanged`: start `.carTab` only if `CarSetupBridge.shared.localNetworkAsked`, else set `castStatus = "needs-local-network"`)
- Modify: `iosApp/iosApp/CarPlay/CarPlayBrowser.swift` (`didSelect` same rule; `renderCast` maps `"needs-local-network"` to title `cast.failed.title`-style row with the exact local-network string)
- Test: `iosApp` has no XCTest target; verification is build + Task 4. Swift-side logic stays thin; the decision itself is `CarSetupBridge.localNetworkAsked` (backed by Task 1's tested store).

**Interfaces:**
- Consumes: `CarSetupControl` hooks and `reportLocationStatus`, `CarSetupStore` (via Koin), `LocationStatus`.
- Produces: `object CarSetupBridge : KoinComponent { val localNetworkAsked: Boolean; fun markLocalNetworkAsked() }` (non-suspending; launches on a background scope).
- `CarSetupHooks` (Swift, singleton): owns a `CLLocationManager`; maps `.notDetermined`→`NOT_DETERMINED`, `.authorizedWhenInUse/.authorizedAlways`→`GRANTED`, else `DENIED`; reports on install, on delegate change and on `UIApplication.willEnterForegroundNotification`. `askLocalNetwork`: `DlnaReceiver.shared.start(for: .setup)`, cancel any pending stop, schedule `stop(for: .setup)` after 5 s on the main queue. `openAppSettings`: `UIApplication.openSettingsURLString`.

- [ ] **Step 1: Implement `CarSetupBridge` and Swift changes**
- [ ] **Step 2: Build** iOS Debug simulator (Xcode 26.5, `ARCHS=arm64`), expect `BUILD SUCCEEDED` with no new warnings in touched files
- [ ] **Step 3: Grep** `grep -rn "requestWhenInUseAuthorization" iosApp/iosApp` → only `CarSetup/CarSetupHooks.swift`
- [ ] **Step 4: Commit** `feat(car-setup): iOS hooks; car side points to the phone instead of prompting (P3.2)`

---

### Task 4: Verification and docs

**Files:**
- Modify: `docs/ROADMAP.md` (P3.2 entry under "8d — Phase 3: release preparation" with Verified / Not verified)
- Modify: `docs/superpowers/plans/2026-10-17-cartv-parity.md` (P3.2 row status)

- [ ] **Step 1: Gates** — full shared suite (0 failures), `:androidApp:assembleDebug`, iOS Debug and Release simulator builds (Xcode 26.5), `test_vlc_packaging`, `test_mirror_packaging`, `inspect_release_app`.
- [ ] **Step 2: Simulator** (reset with `xcrun simctl privacy <udid> reset location com.alicious.streambox`; clear flags by reinstall):
  - fresh install: onboarding → add playlist (local fixture only) → Home → Car setup appears once; Allow location → prompt → "Allowed"; Done; relaunch → not shown.
  - deny path → "Open Settings".
  - existing-user path: install over a build with onboarding done → appears on next open.
  - Settings → Car setup reopens.
  - Android emulator: no Settings row, no auto-show.
  - Car window if available on the simulator: no location prompt; local-network message on Cast tab with flag cleared.
- [ ] **Step 3: Write ROADMAP/master-plan entries** with exact results and what was not verified (physical prompt timing, real car).
- [ ] **Step 4: Commit** `docs: record P3.2 verification (P3.2)`
