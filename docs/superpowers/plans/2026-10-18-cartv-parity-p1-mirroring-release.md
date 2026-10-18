# CarTV Parity P1.2 + P2.7 — Screen Mirroring in Release Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship the ReplayKit screen-mirroring path in Release: the user starts a broadcast from the phone Cast tab, the car window shows it only while `ParkGate` allows, stop/lock/disconnect are clean, latency and extension memory are measured content-free, protected content is explained, and the Cast tab carries per-app sender guides. Task 1 closes the parked Android HLS data-source follow-up.

**Architecture:** Keep the Debug prototype's transport (`MirrorWire` → loopback → `MirrorReceiver` → muted car `MirrorRenderer`) and promote it to Release unchanged in behaviour. Split production from lab: `MirrorReceiver`, `MirrorRenderer`, `MirrorWire`, a new `MirrorSession` controller, `MirrorLayerView` and `MirrorBroadcastButton` ship in every configuration; `MirrorLabView` and `MirrorFloatingPreview` (phone preview, PiP, captured-audio toggle, diagnostics) stay Debug-only. The Compose Cast tab reaches iOS through a new hook object `ScreenMirrorControl` (same pattern as `CastReceiverControl`) and an `expect` composable `ScreenBroadcastButton` (same pattern as `AirPlayButton`).

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Koin; Swift/SwiftUI, ReplayKit (`RPSystemBroadcastPickerView`, Broadcast Upload Extension), AVSampleBufferDisplayLayer, Network.framework loopback; Media3/ExoPlayer (Task 1).

**Spec:** `docs/superpowers/plans/2026-10-17-cartv-parity.md` rows **P1.2** (Mirroring to the car window) and **P2.7** (Sender-app guides, folded into P1.2), plus its P1.6 decision paragraph (stay on the iOS 26 SDK, ReplayKit) and "Order and gates". Background: `docs/superpowers/specs/2026-10-17-screen-mirroring-probe.md`, `docs/superpowers/plans/2026-10-17-mirroring-car-follow-up.md`, `docs/ARCHITECTURE.md` "Phone mirroring lab", `docs/STORE.md` (G1–G5, `DISTRIBUTION_APPROVED`).

## Global Constraints

Verbatim from the master plan:

- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video only while `ParkGate.videoAllowed` is true; every new car renderer (VLC, mirroring, browser) uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`) until P1.6 removes the SDK 27 focus crash.
- New strings English only; the language pass is P3.6.
- Store copy and App Review notes never promise viewing while driving and never claim Apple approved the car window.
- AGENTS.md: EPG, VOD/series, backend and cloud sync stay closed unless ROADMAP opens them. Phases P2.3 (Xtream VOD/series) and anything needing a server must open a ROADMAP item first.

Plan-specific:

- P1.6 decision holds: iOS 26 SDK, ReplayKit only; no ScreenCaptureKit, no private API, no programmatic tap on the picker's internal button.
- Captured samples are never stored, logged or sent anywhere but the loopback receiver. Instrumentation records only numbers (latencies, byte counts, frame counts, thermal state). Microphone stays off (`showsMicrophoneButton = false`, microphone samples ignored).
- Production never plays captured audio: the mirrored app plays its own sound through the normal (CarPlay) route; the receiver's phone renderer audio stays off and the car renderer stays permanently muted (`allowsAudio: false`).
- Mirroring must not weaken distribution gates: the `DISTRIBUTION_APPROVED` archive guard in `tools/embed_vlc.sh` and G1–G5 in `docs/STORE.md` stay as they are; agents never create `iosApp/ThirdParty/DISTRIBUTION_APPROVED`.
- The agent never signs in to the Apple Developer portal, App Store Connect or any account, and never enters credentials.

Commands:

- Shared tests: `./gradlew :shared:iosSimulatorArm64Test`
- Android: `./gradlew :androidApp:assembleDebug`
- iOS builds (simulator UDID `F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37`):
  - Debug: `DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug -sdk iphonesimulator -destination 'id=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37' -derivedDataPath build/p12-debug build`
  - Release: same with `-configuration Release -derivedDataPath build/p12-release`
- Release inspection: `python3 tools/inspect_release_app.py build/p12-release/Build/Products/Release-iphonesimulator/StreamBox.app`
- Packaging tests: `python3 tools/test_mirror_packaging.py` and `python3 tools/test_vlc_packaging.py`
- Swift standalone checks (pattern): `DEVELOPER_DIR=... xcrun swiftc -parse-as-library <sources> tools/<test>.swift -o "$TMPDIR/<test>" && "$TMPDIR/<test>"` for `test_mirror_wire.swift` (+ `iosApp/MirroringShared/MirrorWire.swift`), `test_dlna_receiver_demand.swift` (+ `iosApp/iosApp/Dlna/DlnaReceiverDemand.swift`), and the new `test_mirror_status.swift`, `test_mirror_latency.swift`.
- Probes: `SIMULATOR_UDID=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37 tools/run_mirroring_phone_probe.sh`; `SIMULATOR_UDID=... tools/run_mirroring_orientation_probe.sh` (and `PROBE_MODE=host-audit`, `PROBE_NEGATIVE_CONTROL=1` must FAIL at EXIF3).

## Owner Gates

- **OG1 — App Group on both App IDs (blocks signed Release device builds and distribution, not simulator work).** Owner enables `group.com.alicious.streambox.mirroring` on App IDs `com.alicious.streambox` and `com.alicious.streambox.Broadcast` in the developer portal and regenerates/refreshes Release (and later distribution) profiles. Debug automatic provisioning already worked on Ali iPhone, but the plan does not assume the Release/distribution profiles carry the group. The agent never logs in; if a signed Release device build fails on the group, record "pending OG1" and continue with simulator builds.
- **OG2 — App Review wording.** Owner approves the mirroring paragraph for App Review notes and the store description (drafted in Task 7 into `docs/STORE.md`; not submitted by the agent).
- **OG3 — Physical acceptance (P1.9).** Owner runs on Ali iPhone + Picanto: A/V offset with the generated sync clip, 30-min extension footprint, lock/stop/disconnect, gate transitions. Until then those items stay unchecked.
- Existing G1–G5 and the `DISTRIBUTION_APPROVED` guard are unchanged and still block TestFlight/App Store.

Decisions (one-line reason each):

- **App Group id:** keep `group.com.alicious.streambox.mirroring` for every configuration — the receiver and extension already agree on it and Debug installs keep working.
- **Entitlements:** add the App Group to `iosApp/iosApp/iosApp.entitlements`, `iosApp/iosApp/iosApp-simulator.entitlements` and `iosApp/StreamBoxBroadcast/Release.entitlements` (content identical to `Broadcast.entitlements`) — Release needs the shared descriptor directory; separate Debug files stay because they differ in nothing else that this plan touches but are referenced by build settings.
- **Embed phase:** rename "Embed Debug mirroring prototype" to "Embed screen mirroring extension" and embed `StreamBoxBroadcast.appex` in every configuration; a missing built extension fails the build in every configuration — Release must carry the extension and must not silently ship without it.
- **Source split:** `EXCLUDED_SOURCE_FILE_NAMES` (Release) shrinks to `MirrorLabView.swift`, `MirrorFloatingPreview.swift`; both keep `#if DEBUG` — the lab's phone preview, PiP and audio toggle are experiments, not product.
- **Start flow:** the phone Cast tab embeds `RPSystemBroadcastPickerView` wrapped in a Swift view whose `UITapGestureRecognizer` (`cancelsTouchesInView = false`, simultaneous recognition) calls `MirrorSession.prepareForCar()`; the broadcast countdown (3 s) leaves time to arm — one tap, public API only.
- **Arming timeout:** 30 s without an authenticated broadcast releases ownership (`MirrorReceiver.stop()`) — a cancelled system sheet must not leave DLNA suspended or the car stuck on "Waiting".
- **Car required:** production mirroring works only while a car window is connected; without a car the section explains how to connect — P1.2 is "mirroring to the car window"; phone-only preview stays a Debug lab.
- **A/V sync definition:** the source app's own audio is the reference; sync = how far mirrored video trails it, measured as capture→enqueue pipeline latency (simulator + device) plus a physical flash/beep test (device/car only) — StreamBox does not play captured audio.
- **Sender-app guides:** static list in shared code with an explicit `verifiedOnDevice` flag (all `false` until P1.9) — guides are instructions, and store copy lists no app until P1.9 verifies it.

## Review Focus

1. User taps the broadcast button, then cancels the system sheet → after 30 s StreamBox releases mirroring, DLNA resumes for open Cast screens, car leaves "Waiting" (pinned in Task 3: probe case `armingTimeoutReleases`).
2. Car disconnects or phone locks mid-broadcast → receiver stops, car image gone, DLNA demand reconciled, no automatic restart (pinned in Task 3: probe cases `disconnectStopsAndRestoresDlna`, existing `lockStops`).
3. Mirrored app starts its own sound / audio interruption ends → StreamBox never plays captured audio in production, no doubled sound (pinned in Task 3: probe case `productionNeverPlaysCapturedAudio`).
4. Protected/blocked app (Netflix, Apple TV+) → broadcast connects but no video arrives; phone shows "No picture yet" with the protected-video hint instead of a misleading "Mirroring" (pinned in Task 3 `MirrorStatus` check `connectedWithoutVideoIsNoPicture` and Task 4 test `noPictureCarriesProtectedHint`).
5. An extension or receiver from an older build sends headers without the new measurement fields (Debug install upgraded to Release) → packets still decode, measurement treats the sample as unmeasured (pinned in Task 6: wire check `legacyHeaderDecodesWithoutCaptureTime`).

---

### Task 1: Android — HTTP-only data source for streams

**Files:**
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackErrorClassifier.kt` (next to `streamSchemeErrorKind`, line ~99)
- Modify: `shared/src/androidMain/kotlin/com/alicious/streambox/player/StreamPlayer.android.kt:78-94`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackErrorClassifierTest.kt`

**Interfaces:**
- Produces: `enum class StreamDataSourceKind { HttpOnly, LocalFile }` and `fun streamDataSourceKind(isLocalVideo: Boolean): StreamDataSourceKind` (commonMain, so the policy is tested by the iOS-simulator suite; there is no androidUnitTest source set).

- [ ] **Step 1: Write the failing test** in `PlaybackErrorClassifierTest`:

```kotlin
@Test
fun streamsUseHttpOnlyDataSourceAndOnlyOwnVideosUseLocalFiles() {
    assertEquals(StreamDataSourceKind.HttpOnly, streamDataSourceKind(isLocalVideo = false))
    assertEquals(StreamDataSourceKind.LocalFile, streamDataSourceKind(isLocalVideo = true))
}
```

- [ ] **Step 2: Run** `./gradlew :shared:iosSimulatorArm64Test --tests '*PlaybackErrorClassifierTest*'` — Expected: compile FAIL, `Unresolved reference: streamDataSourceKind`.
- [ ] **Step 3: Implement** `streamDataSourceKind` and in `AndroidStreamPlayer.setMedia` compute `val isLocal = isLocalVideoFileUrl(url)` once; pass `httpFactory` directly to `HlsMediaSource.Factory` / `ProgressiveMediaSource.Factory` when the kind is `HttpOnly`, and `DefaultDataSource.Factory(appContext, httpFactory)` only for `LocalFile`. Replace the comment at line 64/86 with: http(s) playlists can no longer pull `file:`/`content:`/`asset:` segment or key URIs, because `DefaultHttpDataSource` refuses non-HTTP schemes.
- [ ] **Step 4: Run** `./gradlew :shared:iosSimulatorArm64Test` and `./gradlew :androidApp:assembleDebug` — Expected: PASS / BUILD SUCCESSFUL. (Manual check, not automated: an HLS playlist whose segment is `file:///…` fails with a playback error instead of opening the file — record as P1.9 Android item if no device/emulator is run.)
- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackErrorClassifier.kt shared/src/androidMain/kotlin/com/alicious/streambox/player/StreamPlayer.android.kt shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackErrorClassifierTest.kt
git commit -m "fix(android): use the HTTP data source for streams so HLS cannot open local URIs (P1.8 follow-up)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 2: Release packaging — extension, App Group, lab split

**Files:**
- Modify: `iosApp/iosApp/iosApp.entitlements`, `iosApp/iosApp/iosApp-simulator.entitlements`, `iosApp/StreamBoxBroadcast/Release.entitlements`
- Modify: `iosApp/iosApp.xcodeproj/project.pbxproj` (shell phase `5315EF68E7007BBE7995F802` lines ~505-524; Release `EXCLUDED_SOURCE_FILE_NAMES` lines ~886-893; add file refs/build file for `MirrorLayerView.swift`)
- Create: `iosApp/iosApp/Mirroring/MirrorLayerView.swift` (move `MirrorPreview` + `MirrorPreviewContainer` out of `MirrorLabView.swift`, no `#if DEBUG`)
- Modify: `iosApp/iosApp/Mirroring/MirrorLabView.swift` (remove the moved types)
- Modify: `tools/test_mirror_packaging.py`, `tools/inspect_release_app.py`

**Interfaces:**
- Produces: `struct MirrorPreview: UIViewRepresentable { let renderer: MirrorRenderer }` (Release, used by the car view in Task 5); Xcode phase name `"Embed screen mirroring extension"`; `inspect_release_app.py` constants `BROADCAST_APPEX = 'PlugIns/StreamBoxBroadcast.appex'`, `BROADCAST_ID = 'com.alicious.streambox.Broadcast'`, `MIRROR_GROUP = 'group.com.alicious.streambox.mirroring'`, `LAB_SYMBOLS = ('MirrorLabView', 'MirrorFloatingPreview')`, `REQUIRED_SYMBOLS = ('MirrorReceiver', 'MirrorRenderer')`.

- [ ] **Step 1: Write the failing tests.** In `test_mirror_packaging.py` change `PHASE` lookup to `"Embed screen mirroring extension"` and replace the Release test:

```python
def test_release_embeds_the_built_extension_and_keeps_widget(self):
    result, target, widget = self.run_phase('Release')
    self.assertEqual(0, result.returncode, result.stderr)
    self.assertEqual('broadcast test product', (target / 'marker').read_text())
    self.assertFalse((target / 'stale').exists())
    self.assertTrue((widget / 'marker').exists())

def test_missing_extension_fails_in_every_configuration(self):
    for config in ('Debug', 'Release'):
        result, _, _ = self.run_phase(config, missing=True)
        self.assertNotEqual(0, result.returncode, config)
```

  In `inspect_release_app.py` add (and a `--expect` free self-test is not needed) checks that FAIL unless: `BROADCAST_APPEX` exists with `CFBundleIdentifier == BROADCAST_ID` and `NSExtensionPointIdentifier == 'com.apple.broadcast-services-upload'`; `codesign -d --entitlements - --xml` of the app and of the appex both list `MIRROR_GROUP`; `REQUIRED_SYMBOLS` present; no `LAB_SYMBOLS`; the appex binary links neither `Shared.framework` nor `MobileVLCKit`. Remove the "links ReplayKit" failure (ReplayKit is now expected). Update the module docstring.
- [ ] **Step 2: Run** `python3 tools/test_mirror_packaging.py` — Expected: FAIL (phase not found / Release removes target). Run `inspect_release_app.py` on an existing Release simulator app if present — Expected: FAIL `missing PlugIns/StreamBoxBroadcast.appex`.
- [ ] **Step 3: Implement.** Entitlements: add `com.apple.security.application-groups = [group.com.alicious.streambox.mirroring]` to the three files. Phase: rename; script = `set -eu`, destination as today, `/bin/rm -rf` stale destination, `test -d "$BUILT_PRODUCTS_DIR/StreamBoxBroadcast.appex"` (fail otherwise), `ditto`; no configuration branch. Ensure the `StreamBoxBroadcast` target dependency builds for Release (it already exists at line ~612). Exclusions: Release list = `$(inherited)`, `MirrorLabView.swift`, `MirrorFloatingPreview.swift`. Create `MirrorLayerView.swift` and add it to the iosApp Sources phase.
- [ ] **Step 4: Run** packaging tests (PASS: 3 mirror tests + existing VLC tests including the `DISTRIBUTION_APPROVED` guard), Release simulator build, then `inspect_release_app.py` on it — Expected: `OK: … has the Release shape`. Run it on the Debug simulator app — Expected: FAIL naming `MirrorLabView`/`MirrorFloatingPreview` (proves the lab check bites).
- [ ] **Step 5: Commit** `git add` the files above; message `build(ios): ship the broadcast extension and mirroring App Group in Release, keep the lab Debug-only (P1.2)` + blank line + `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

### Task 3: Production mirroring session and status (Swift)

**Files:**
- Create: `iosApp/iosApp/Mirroring/MirrorStatus.swift` (pure, no UIKit; compiled by standalone check)
- Create: `iosApp/iosApp/Mirroring/MirrorSession.swift` (Release controller)
- Modify: `iosApp/iosApp/Mirroring/MirrorReceiver.swift` (expose `hasClient: Bool`, `hasVideo: Bool` published read-only; no behaviour change to gate/flush paths)
- Modify: `iosApp/iosApp/Mirroring/MirrorLabView.swift` (lab calls `MirrorSession.shared` for scene phase instead of its own `onChange` handling)
- Create: `tools/test_mirror_status.swift`
- Modify: `tools/mirroring_phone_probe.swift`, `tools/run_mirroring_phone_probe.sh` (add `MirrorStatus.swift`, `MirrorSession.swift`, `iosApp/iosApp/Dlna/DlnaReceiverDemand.swift` to the swiftc list)

**Interfaces:**
- Produces:
  - `enum MirrorStatus: String { case unavailable, idle, waiting, noPicture, mirroring, blocked, paused, failed }` with `static func derive(carConnected: Bool, running: Bool, failed: Bool, hasClient: Bool, paused: Bool, receivedVideo: Bool, carOutputAllowed: Bool) -> MirrorStatus`. Raw values are the strings sent to Kotlin.
  - `@MainActor final class MirrorSession: ObservableObject { static let shared; @Published private(set) var status: MirrorStatus; var onStatus: ((MirrorStatus) -> Void)?; func prepareForCar(); func stop(); func sceneDidBecomeActive(); func sceneDidEnterBackground(); static let armingTimeout: TimeInterval = 30 }`.
  - `prepareForCar()`: no-op unless a car is connected or already running; stops `CarPlayBridge.shared.session`, `MirrorReceiver.shared.selectCarOutput(true)`, `start()`, forces `setAudioEnabled(false)`; starts the arming timer. `stop()` → `MirrorReceiver.shared.stop()`. App lifecycle comes from `UIApplication.didBecomeActive/didEnterBackgroundNotification` observers → `resumeFromBackground()` / `clearForBackground()` (replaces the lab-only `scenePhase` wiring so Release gets it).

- [ ] **Step 1: Write the failing tests.** `tools/test_mirror_status.swift` (precondition style like `test_dlna_receiver_demand.swift`):

```swift
precondition(MirrorStatus.derive(carConnected: false, running: false, failed: false, hasClient: false, paused: false, receivedVideo: false, carOutputAllowed: false) == .unavailable)
precondition(MirrorStatus.derive(carConnected: true, running: false, failed: false, hasClient: false, paused: false, receivedVideo: false, carOutputAllowed: false) == .idle)
precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: false, paused: false, receivedVideo: false, carOutputAllowed: true) == .waiting)
// connectedWithoutVideoIsNoPicture
precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: false, receivedVideo: false, carOutputAllowed: true) == .noPicture)
precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: false, receivedVideo: true, carOutputAllowed: true) == .mirroring)
precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: false, receivedVideo: true, carOutputAllowed: false) == .blocked)
precondition(MirrorStatus.derive(carConnected: true, running: true, failed: false, hasClient: true, paused: true, receivedVideo: true, carOutputAllowed: true) == .paused)
precondition(MirrorStatus.derive(carConnected: true, running: false, failed: true, hasClient: false, paused: false, receivedVideo: false, carOutputAllowed: false) == .failed)
```

  `noPicture` = connected client, 5 s without a decoded video frame (receiver's existing stale/awaiting timing feeds `receivedVideo`). In `mirroring_phone_probe.swift` add cases (keep all existing 17 cases, including `carBlocked`, `carReblocked`, `carInactive`, `carPermanentlyMuted`, `lockStops`):
  - `armingTimeoutReleases`: with `MirrorSession.armingTimeout` overridden to 1 s via `MirrorSession.shared.setArmingTimeoutForProbe(_:)` (`#if DEBUG` only), call `prepareForCar()` with car connected and no client; after 1.5 s assert `!receiver.running && !receiver.carSelected && session.status == .idle`.
  - `disconnectStopsAndRestoresDlna`: `var demand = DlnaReceiverDemand(); demand.owners = [.phoneScreen]`, mirror selection sets `demand.suspended = receiver.carSelected`; after `setCarConnection(false)` assert `!receiver.running`, `!receiver.carRenderer.hasVideo`, `demand.shouldRun`.
  - `productionNeverPlaysCapturedAudio`: after `prepareForCar()` and an interruption began/ended pair, assert `!receiver.audioEnabled && !receiver.renderer.audioOutputEnabled && !receiver.carRenderer.audioOutputEnabled`.
- [ ] **Step 2: Run** the standalone status check (compile FAIL: `cannot find 'MirrorStatus'`) and `tools/run_mirroring_phone_probe.sh` (compile FAIL: `cannot find 'MirrorSession'`).
- [ ] **Step 3: Implement** `MirrorStatus.derive` (precedence: failed → unavailable(no car) → idle(!running) → paused → waiting(!hasClient) → noPicture → blocked → mirroring) and `MirrorSession` as specified; it recomputes `status` from receiver `@Published` values via Combine and calls `onStatus` on change. Timer cancelled when `hasClient` becomes true or on stop.
- [ ] **Step 4: Run** status check (PASS), phone probe (all existing + 3 new cases `allPassed: true`), orientation probe (10/10), wire and DLNA-demand checks (PASS).
- [ ] **Step 5: Commit** `feat(ios): production mirroring session with arming timeout and content-free status (P1.2)` + Co-Authored-By line.

### Task 4: Cast tab — Screen mirroring section and app guides (shared Kotlin)

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/ScreenMirrorControl.kt`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/cast/ScreenMirrorState.kt` (phase enum, mapper, guides list)
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/cast/ScreenBroadcastButton.kt` (`expect`)
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/presentation/screens/cast/ScreenBroadcastButton.ios.kt`, `shared/src/androidMain/kotlin/com/alicious/streambox/presentation/screens/cast/ScreenBroadcastButton.android.kt`
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/platform/IosScreenMirrorViews.kt`
- Modify: `CastViewModel.kt`, `CastScreen.kt` (same package), `shared/src/commonMain/composeResources/values/strings.xml`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/cast/ScreenMirrorStateTest.kt`

**Interfaces:**
- Produces:
  - `object ScreenMirrorControl { var stop: (() -> Unit)?; val isSupported: Boolean /* stop != null */; val status: StateFlow<String>; fun reportStatus(text: String) }` — raw values = `MirrorStatus` raw values from Task 3; default `"unavailable"`.
  - `enum class ScreenMirrorPhase { UNAVAILABLE, IDLE, WAITING, NO_PICTURE, MIRRORING, BLOCKED, PAUSED, FAILED }`; `internal fun screenMirrorPhase(carConnected: Boolean, raw: String): ScreenMirrorPhase` (unknown raw → `IDLE` when a car is connected).
  - `data class SenderAppGuide(val app: String, val method: GuideMethod, val verifiedOnDevice: Boolean)`, `enum class GuideMethod { MIRROR, DLNA_CAST, PROTECTED }`, `val senderAppGuides: List<SenderAppGuide>` = YouTube MIRROR, Twitch MIRROR, Instagram MIRROR, Safari MIRROR, Web Video Caster DLNA_CAST, Netflix PROTECTED, Disney+ PROTECTED, Apple TV PROTECTED; all `verifiedOnDevice = false`.
  - `@Composable expect fun ScreenBroadcastButton(modifier: Modifier = Modifier)`; iOS actual = `UIKitView(factory = { IosScreenMirrorViews.makeBroadcastButton?.invoke() ?: UIView() }, modifier.size(56.dp))`; Android actual renders nothing.
  - `object IosScreenMirrorViews { var makeBroadcastButton: (() -> UIView)? }` (assigned from Swift in Task 5).
  - `CastViewModel.mirrorPhase: StateFlow<ScreenMirrorPhase>`, `fun stopMirroring()`, `val mirrorSupported: Boolean`.

- [ ] **Step 1: Write the failing tests** in `ScreenMirrorStateTest`:

```kotlin
@Test fun noCarIsUnavailableWhateverTheStatus() =
    assertEquals(ScreenMirrorPhase.UNAVAILABLE, screenMirrorPhase(false, "mirroring"))
@Test fun mapsEveryRawStatus() {
    assertEquals(ScreenMirrorPhase.IDLE, screenMirrorPhase(true, "idle"))
    assertEquals(ScreenMirrorPhase.WAITING, screenMirrorPhase(true, "waiting"))
    assertEquals(ScreenMirrorPhase.NO_PICTURE, screenMirrorPhase(true, "noPicture"))
    assertEquals(ScreenMirrorPhase.MIRRORING, screenMirrorPhase(true, "mirroring"))
    assertEquals(ScreenMirrorPhase.BLOCKED, screenMirrorPhase(true, "blocked"))
    assertEquals(ScreenMirrorPhase.PAUSED, screenMirrorPhase(true, "paused"))
    assertEquals(ScreenMirrorPhase.FAILED, screenMirrorPhase(true, "failed"))
    assertEquals(ScreenMirrorPhase.IDLE, screenMirrorPhase(true, "somethingNew"))
}
@Test fun noPictureCarriesProtectedHint() =
    assertEquals(Res.string.mirror_no_picture_body, mirrorPhaseBody(ScreenMirrorPhase.NO_PICTURE))
@Test fun guidesSendYouTubeToMirroringAndMarkProtectedApps() {
    assertEquals(GuideMethod.MIRROR, senderAppGuides.single { it.app == "YouTube" }.method)
    assertEquals(GuideMethod.PROTECTED, senderAppGuides.single { it.app == "Netflix" }.method)
    assertTrue(senderAppGuides.none { it.verifiedOnDevice })  // flip only from P1.9 evidence
}
```

  (`internal fun mirrorPhaseBody(phase): StringResource?` lives in `ScreenMirrorState.kt` so copy selection is testable without UI.)
- [ ] **Step 2: Run** `./gradlew :shared:iosSimulatorArm64Test --tests '*ScreenMirrorStateTest*'` — Expected: compile FAIL, unresolved `screenMirrorPhase`.
- [ ] **Step 3: Implement.** Strings (EN only, `values/strings.xml`, exact copy):
  - `mirror_title` "Screen mirroring"
  - `mirror_unavailable_body` "Connect to CarPlay to mirror your iPhone screen to the car."
  - `mirror_idle_title` "Mirror your screen to the car" / `mirror_idle_body` "Tap the button, choose StreamBox, then Start Broadcast. Then open the app you want to show."
  - `mirror_waiting_title` "Waiting for the broadcast…" / `mirror_waiting_body` "Choose StreamBox and tap Start Broadcast."
  - `mirror_no_picture_title` "No picture yet" / `mirror_no_picture_body` "Some apps block screen recording. Protected video, such as from many subscription apps, stays black."
  - `mirror_active_title` "Mirroring to the car" / `mirror_active_body` "The car screen shows your iPhone only while parked. The app you mirror plays its own sound."
  - `mirror_blocked_title` "Video paused on the car screen" / `mirror_blocked_body` "Video shows on the car screen only when parked. Sound keeps playing."
  - `mirror_paused_title` "Broadcast paused"
  - `mirror_failed_title` "Couldn't start mirroring" / `mirror_failed_body` "Close StreamBox and open it again, then try once more."
  - `mirror_stop` "Stop mirroring"
  - `mirror_privacy_note` "Nothing you mirror is recorded or saved. The microphone is never used."
  - `mirror_protected_note` "Protected video can't be mirrored; it appears black."
  - `guides_title` "App guides" / `guide_mirror` "Use screen mirroring." / `guide_dlna` "Use Cast and choose “StreamBox (Car)”." / `guide_protected` "Not supported: protected video appears black."
  - Change `cast_apps_body` to "Apps that cast over DLNA / UPnP, such as Web Video Caster. For YouTube and similar apps, use screen mirroring below."
  
  `CastScreen`: after the DLNA "Which apps work" block add a `SectionTitle(mirror_title)`, a `StatusRow` for the phase, `ScreenBroadcastButton()` shown for IDLE/WAITING, a text button `mirror_stop` for WAITING/NO_PICTURE/MIRRORING/BLOCKED/PAUSED, the two notes, then `guides_title` and one row per guide (`app` bold + method text). Hide the whole section when `!mirrorSupported`.
- [ ] **Step 4: Run** `./gradlew :shared:iosSimulatorArm64Test` (PASS, incl. existing `CastUiStateTest`) and `./gradlew :androidApp:assembleDebug` (BUILD SUCCESSFUL).
- [ ] **Step 5: Commit** `feat(cast): Screen mirroring section and sender-app guides in the Cast tab (P1.2, P2.7)` + Co-Authored-By line.

### Task 5: iOS wiring — picker, car window and ownership in Release

**Files:**
- Create: `iosApp/iosApp/Mirroring/MirrorBroadcastButton.swift`
- Modify: `iosApp/iosApp/iOSApp.swift` (hook install next to `CastReceiverControl`)
- Modify: `iosApp/iosApp/CarWindow/CarWindowViews.swift` (lines 14-29, 53-57, 72-109: drop `#if DEBUG` around mirror paths; production strings)
- Modify: `iosApp/iosApp/CarWindow/CarWindowModel.swift` (lines 42-46, 82-90: `beginMirroring()` and "ordinary playback stops mirroring" in all configurations; `beginMirroring()` calls `MirrorSession.shared.prepareForCar()`)
- Modify: `iosApp/iosApp/CarWindow/CarWindowSceneDelegate.swift` (all `#if DEBUG` mirror hooks become unconditional)
- Modify: `iosApp/iosApp/ContentView.swift` (unchanged behaviour: "Mirror lab" button stays `#if DEBUG`)
- Test: `tools/mirroring_phone_probe.swift` (one new case), simulator UI check

**Interfaces:**
- Consumes: `MirrorSession` (Task 3), `ScreenMirrorControl`, `IosScreenMirrorViews` (Task 4), `MirrorPreview` (Task 2).
- Produces: `final class MirrorBroadcastButton: UIView` — hosts `RPSystemBroadcastPickerView` with `preferredExtension = "com.alicious.streambox.Broadcast"`, `showsMicrophoneButton = false`, tint teal; `UITapGestureRecognizer` with `cancelsTouchesInView = false` and `gestureRecognizer(_:shouldRecognizeSimultaneouslyWith:) -> true` calling `MirrorSession.shared.prepareForCar()`; accessibility label "Start screen mirroring".
- AppDelegate: `ScreenMirrorControl.shared.stop = { MirrorSession.shared.stop() }`, `MirrorSession.shared.onStatus = { ScreenMirrorControl.shared.reportStatus(text: $0.rawValue) }`, `IosScreenMirrorViews.shared.makeBroadcastButton = { MirrorBroadcastButton() }`.
- Car copy (EN): Cast entry button "Screen mirroring"; waiting text "On your iPhone, open Cast and tap the screen mirroring button."; no-picture text "No picture yet. Protected video can't be mirrored."; blocked text stays "Video is available when parked"; Back/Stop unchanged.

- [ ] **Step 1: Write the failing test.** Probe case `playbackStartStopsMirroring`: with mirroring selected and running, simulate the car model's playback observer path by calling the extracted `MirrorSession.shared.ordinaryPlaybackStarted()` and assert `!receiver.running && !receiver.carSelected && !receiver.carRenderer.hasVideo`. (The Combine hook in `CarWindowModel` calls this method.)
- [ ] **Step 2: Run** phone probe — Expected: compile FAIL, `ordinaryPlaybackStarted` missing.
- [ ] **Step 3: Implement** `MirrorSession.ordinaryPlaybackStarted()` (= `stop()` when `carSelected`), `MirrorBroadcastButton`, hook installation, and the un-gated car paths. `CarMirrorView` mounts `MirrorPreview(renderer: receiver.carRenderer)` only when `receiver.carOutputAllowed && receiver.running` (unchanged condition — the gate guarantee). Do not touch `CarGate`/`ParkGate`.
- [ ] **Step 4: Run** phone probe (all cases PASS, including existing `carBlocked`/`carReblocked`/`carInactive` gate cases), Debug and Release simulator builds (SUCCEEDED), `inspect_release_app.py` on Release (OK). Simulator UI check on the Release build: launch, open Cast tab without a car → section shows `mirror_unavailable_body`, guides list visible; screenshot saved to `build/p12-release/cast-mirroring.png`. Note: the system broadcast sheet and car window are not exercised on this simulator (Xcode 26.5 has no CarPlay window; see memory) — record as not verified.
- [ ] **Step 5: Commit** `feat(ios): start screen mirroring from the Cast tab and show it in the car window behind the park gate (P1.2)` + Co-Authored-By line.

### Task 6: Content-free latency and memory measurement

**Files:**
- Modify: `iosApp/MirroringShared/MirrorWire.swift` (`MirrorHeader`: add `captureUptimeMicros: Int64 = 0`, `footprintBytes: Int64 = 0`, both `decodeIfPresent ?? 0`)
- Modify: `iosApp/StreamBoxBroadcast/SampleHandler.swift` (stamp `captureUptimeMicros` = `ProcessInfo.processInfo.systemUptime` µs at `processSampleBuffer` entry for video; every 5 s a `.status` packet with `message: "metrics"` and `footprintBytes` from `task_vm_info.phys_footprint`)
- Create: `iosApp/iosApp/Mirroring/MirrorMetrics.swift` (pure)
- Modify: `iosApp/iosApp/Mirroring/MirrorReceiver.swift` (feed metrics; `@Published private(set) var metricsSummary: MirrorMetrics.Summary?`; one `logger.notice` at stop with numbers only)
- Modify: `iosApp/iosApp/Mirroring/MirrorLabView.swift` (Debug display of the summary)
- Create: `tools/test_mirror_latency.swift`, `tools/make_av_sync_clip.swift`
- Modify: `tools/test_mirror_wire.swift`, `tools/mirroring_phone_probe.swift`, `tools/run_mirroring_phone_probe.sh` (`PROBE_SOAK_SECONDS`, default 0)

**Interfaces:**
- Produces: `struct MirrorMetrics { struct Summary: Equatable { let samples: Int; let p50Millis: Double; let p95Millis: Double; let maxMillis: Double; let peakFootprintBytes: Int64 } ; static let capacity = 512; mutating func recordLatency(captureMicros: Int64, enqueueMicros: Int64); mutating func recordFootprint(_ bytes: Int64); func summary() -> Summary? }` — ring buffer of the last 512 latencies; samples with `captureMicros == 0` or negative/over-10 s deltas are ignored.
- Release-safety rule: no frame bytes, dimensions-per-frame, app names or titles in logs; the stop log line is `Mirror session metrics p50=… p95=… max=… peakFootprintMB=… samples=…`.

- [ ] **Step 1: Write the failing tests.**
  - `test_mirror_wire.swift` add `legacyHeaderDecodesWithoutCaptureTime`: decode JSON `{"kind":"video","ptsMicros":5}` → `captureUptimeMicros == 0 && footprintBytes == 0`; round-trip a header with `captureUptimeMicros = 123` keeps it.
  - `test_mirror_latency.swift`: record latencies 10…109 ms → `p50Millis == 59.5` (± 0.5), `p95Millis` ≈ 104, `maxMillis == 109`; `captureMicros: 0` ignored (`samples` unchanged); 600 records keep `samples == 512`; footprint 30 MB then 20 MB → `peakFootprintBytes == 30 MB`.
  - Phone probe case `pipelineLatencyMeasured`: after media phase, `receiver.metricsSummary!.samples > 0` and `p95Millis < 150` (generated samples on the simulator: pipeline latency only). With `PROBE_SOAK_SECONDS=600`, case `soakFootprintStable`: extension-side footprint (generated handler in-process) grows < 5 MB between minute 1 and the end and renderer queues stay within caps (≤ 3 video, ≤ 12 audio).
- [ ] **Step 2: Run** the wire and latency checks — Expected: compile FAIL (`captureUptimeMicros`, `MirrorMetrics` missing).
- [ ] **Step 3: Implement** fields, stamping, metrics ring (sort a copy for percentiles, linear interpolation), receiver integration at the point a video sample is enqueued to a renderer. `tools/make_av_sync_clip.swift`: AVAssetWriter, 60 s 1280×720 H.264/AAC MP4, black with a full-white frame plus a 1 kHz 50 ms beep exactly at each whole second (owned, generated content for the P1.9 physical test).
- [ ] **Step 4: Run** wire (34 + new checks PASS), latency PASS, phone probe PASS with `pipelineLatencyMeasured`, then `PROBE_SOAK_SECONDS=600` run PASS; record p50/p95/max and footprint numbers in the task notes for Task 7.
- [ ] **Step 5: Commit** `feat(mirroring): content-free latency and extension memory metrics plus A/V sync test clip (P1.2)` + Co-Authored-By line.

### Task 7: Verification and docs

**Files:**
- Modify: `docs/ROADMAP.md` (8d mirroring block, lines ~138-156), `docs/ARCHITECTURE.md` ("Phone mirroring lab" → "Screen mirroring (Release) and lab", lines ~249-296; line ~208 inspection description), `docs/STORE.md` (lines ~171-180 and ~193; new "Screen mirroring in Release (P1.2)" section with OG1–OG3 and App Review wording), `docs/superpowers/plans/2026-10-17-cartv-parity.md` (P1.2 and P2.7 "Now" cells), `docs/superpowers/specs/2026-10-17-screen-mirroring-probe.md` (status line)

- [ ] **Step 1: Run the full verification set** (Global Constraints commands): shared tests, Android assemble, Swift standalone checks (wire, demand, status, latency), packaging tests (mirror + VLC incl. archive guard), phone probe (+ soak), orientation probe (run, host-audit, negative control must FAIL), Debug + Release simulator builds, `inspect_release_app.py` on Release (OK) and on Debug (FAIL on lab symbols). If local automatic signing works without entering credentials, a Release device build; otherwise record "pending OG1". Expected: all green except the deliberate negative controls.
- [ ] **Step 2: Update docs** with exactly what was and was not verified:
  - ROADMAP 8d: check "Release screen mirroring packaging and Cast-tab entry (P1.2)" and "Sender-app guides in Cast tab (P2.7, unverified app list)"; keep unchecked and add to P1.9: physical A/V offset < 150 ms with `make_av_sync_clip` (240 fps filming, car screen vs. car speakers), 30-min extension footprint on Ali iPhone under the broadcast-extension memory limit, lock/stop/disconnect/gate transitions in the Picanto, per-app guide verification, Android local-URI HLS refusal on a device.
  - ARCHITECTURE: production vs lab split, `MirrorSession` arming timeout, status mapping, no captured audio in production, metrics definition (pipeline latency, not acoustic sync), packaging and inspection now require the extension.
  - STORE: Release contains `StreamBoxBroadcast.appex` + App Group; inspection flipped deliberately; G1–G5 and `DISTRIBUTION_APPROVED` unchanged; OG1–OG3; App Review draft (OG2):

    > "Screen mirroring: the user starts an iOS screen broadcast from StreamBox's Cast tab using Apple's broadcast picker. While a CarPlay car is connected, StreamBox shows the broadcast on the car display only when the vehicle is parked (location speed and the car's interface limits); video is hidden immediately otherwise and sound continues. It is meant for passengers and for use while parked. Apps that protect their content (DRM) cannot be mirrored and appear black; StreamBox does not bypass this. Nothing is recorded, stored or uploaded; the microphone is not used."
  - Master plan: P1.2 "Now" = "Release packaging, Cast-tab start, gated car view, metrics done (simulator); physical acceptance in P1.9"; P2.7 = "Guides shipped, all unverified until P1.9".
- [ ] **Step 3: Commit** `docs: record P1.2 mirroring in Release and P2.7 guides with what was and was not verified` + Co-Authored-By line.

## Self-review

- Coverage: Release packaging/App Group/embed/inspection (Task 2), Cast-tab start/status/stop (Tasks 3–5), car view behind `ParkGate` with synchronous clear (existing probe cases kept, Task 5), audio sync definition + measurement (Task 6, physical part P1.9), stop/lock/disconnect (Task 3), 30-min memory (Task 6 soak on simulator, device in P1.9), FairPlay/protected explanation (Task 4 strings, car copy Task 5), no double audio (Task 3), App Review wording (Task 7), P2.7 guides (Task 4), Android follow-up (Task 1).
- Names used across tasks: `MirrorSession.prepareForCar/stop/ordinaryPlaybackStarted`, `MirrorStatus` raw values = `screenMirrorPhase` inputs, `ScreenMirrorControl`, `IosScreenMirrorViews.makeBroadcastButton`, `MirrorPreview`, `MirrorMetrics.Summary`.
- Not verified by this plan by design: system broadcast sheet on the simulator, real car window, acoustic A/V offset, device memory limit, App Store validation.
