# P1.1 VLC Engine in Release Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ship the pinned MobileVLCKit 3.7.3 engine in Release iOS builds. AVPlayer stays the default, and the app switches to VLC on its own only for classified codec/container/transport failures. The plan also defines PiP and AirPlay behaviour, makes the LGPL notice and source offer reachable from About, and measures the app size.

**Architecture:** Classification and recovery are pure Kotlin in `commonMain`. `classifyNativeError` turns platform error facts (no URLs) into a `PlaybackErrorKind`. `nextRecoveryStep` combines engine switching with the existing backup-URL loop into one bounded policy, and `PlaybackSession.onPlayerState` acts on it. `SwitchingStreamPlayer`'s existing stop barrier still guarantees one audible engine. On iOS, `IosStreamPlayer` extracts `NativeErrorFacts` from the `AVPlayerItem` error chain and error log. The Debug `VLCProbeBackend` becomes the always-installed `VLCBackend`. The Xcode phase embeds the unmodified, arm64-thinned **dynamic** MobileVLCKit framework plus notice files in every configuration, and the Debug-only mirroring exclusions stay untouched. Android has no compatibility factory, so its behaviour is unchanged.

**Correction to the brief:** `PlaybackSession` does **not** auto-switch engines today. It only skips the backup-URL loop while the compatibility engine is active (`PlaybackSession.kt:351`). Task 4 adds auto-switching.

**Packaging fact (inspected 2026-10-17):** the pinned `iosApp/Vendor/MobileVLCKit-binary/MobileVLCKit.xcframework` holds **dynamic** frameworks (`Mach-O dynamically linked shared library`, install name `@rpath/MobileVLCKit.framework/MobileVLCKit`). Device slice: armv7/armv7s/arm64, 97.9 MB fat, 36.0 MB arm64-only. Simulator slice: i386/x86_64/arm64. `MinimumOSVersion` is 9.0, there is no bitcode, and the dSYMs add about 430 MB per slice and are not shipped. The embedded FFmpeg libraries report `LGPL version 2.1 or later`. A static→dynamic repackaging is therefore **not needed**. The work is thinning, embedding, notices and the owner's legal sign-off.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, kotlinx.coroutines; Swift/SwiftUI, AVFoundation/AVKit, MobileVLCKit 3.7.3 (pinned, checksum `0d04059906962ddc9a7bd1ebaa12e1f9ae85eb2466116a97a2f46886dd27a0a9`); Python 3 + Ruby `xcodeproj` for packaging tests; Xcode 26.5.

**Spec:** `docs/superpowers/plans/2026-10-17-cartv-parity.md` row P1.1. Also read `docs/superpowers/specs/2026-10-16-mirroring-decoder-feasibility.md` §2.

P1.1 row, verbatim: *Today:* "Debug-only, manual switch, MobileVLCKit 3.7.3 pinned, auto-switch on native error exists in `PlaybackSession`". *Done means:* "Release links VLC; Auto policy: native first, VLC on classified codec/container/transport errors only; PiP + AirPlay behaviour defined (VLC: no PiP, AirPlay audio route only, UI hides the buttons); LGPL notice + relink/source offer in About; app size measured".

## Global Constraints

- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video only while `ParkGate.videoAllowed` is true; every new car renderer (VLC, mirroring, browser) uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`) until P1.6 removes the SDK 27 focus crash.
- New strings English only; the language pass is P3.6.
- Store copy and App Review notes never promise viewing while driving and never claim Apple approved the car window.
- AGENTS.md: EPG, VOD/series, backend and cloud sync stay closed unless ROADMAP opens them. Phases P2.3 (Xtream VOD/series) and anything needing a server must open a ROADMAP item first.
- This plan only: never two engines producing audio at once; Debug-only mirroring (`MirrorWire.swift`, `MirrorReceiver.swift`, `MirrorRenderer.swift`, `MirrorLabView.swift`, `MirrorFloatingPreview.swift`, `StreamBoxBroadcast.appex`) stays out of Release; Android stays without VLC and behaves as before.
- Commands: shared tests `./gradlew :shared:iosSimulatorArm64Test`; Android `./gradlew :androidApp:assembleDebug`; simulator UDID `F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37`.

## Owner Gates (stop and ask; do not guess)

- **G1 — LGPL approach (legal sign-off).** The proposed approach:
  - Ship VLC as an unmodified, separately replaceable dynamic framework (LGPL 2.1 §6(b)).
  - Include the full LGPL text and a notice naming the exact upstream revisions.
  - Add a written 3-year source offer (§6(c)) plus upstream source links.

  Owner/counsel must confirm two points: that this suffices given App Store signing/FairPlay encryption (the LGPL §10 "no further restrictions" tension), and whether object files for relinking must also be offered. Task 1 builds the packaging. Release distribution (TestFlight/App Store) is blocked until G1 is recorded in `docs/STORE.md`.
- **G2 — Source offer commitment.** The owner approves the offer text and contact (`alicious.apps@gmail.com`) and decides whether to self-host a copy of the source archive (recommended: VideoLAN URLs can move).
- **G3 — Component list.** The owner confirms `iosApp/ThirdParty/MobileVLCKit-COMPONENTS.txt` (generated in Task 1 from the upstream revision) is complete, and that no GPL-only module is in the 3.7.3 binary.
- **G4 — App Store validation.** The owner runs Xcode Organizer "Validate App" with their account on a Release archive. This catches ITMS architecture, minimum-OS and privacy-manifest findings. The app has no `PrivacyInfo.xcprivacy` today. The agent never enters account credentials.
- **G5 — Naming.** UI says "compatibility mode" and About credits VideoLAN. The owner confirms not using the "VLC" name/cone in the UI (trademark).

## Review Focus

- Flaky network, wrong Xtream password or a dead URL while native plays: no VLC switch; the backup loop runs exactly as before. Pinned by `offlineAuthAndMissingNeverSwitchEngine` (Task 4).
- AVPlayer still stopping (slow release) when the auto switch fires: VLC must not load or produce audio until native has stopped. Pinned by `autoSwitchWaitsForNativeStopBeforeCompatibilityLoads` (Task 4).
- Every candidate fails with a codec error: recovery stays bounded and ends in a visible Error, with no switch loop. Pinned by `autoRecoveryIsBoundedAcrossBackups` (Task 4).
- User pauses, presses Stop or picks another channel while an auto switch is pending: no resurrected playback, pause intent kept. Pinned by `stopDuringAutoSwitchLeavesSessionIdle` and `pauseDuringAutoSwitchStaysPaused` (Task 4).
- Native fails while AirPlay video is active or PiP is open: no switch under AirPlay video (it would yank the picture off the TV). PiP closes, and the PiP and AirPlay buttons disappear while VLC plays. Pinned by `externalVideoRouteSuppressesAutoSwitch` (Task 4) and `compatibilityChromeHidesPipAndAirPlay` (Task 5).

---

### Task 1: LGPL-compliant Release packaging of the dynamic framework

**Files:**
- Rename: `tools/setup_vlc_probe.sh` → `tools/setup_vlc.sh` (same URL and checksum; final message `MobileVLCKit 3.7.3 verified and installed locally.`)
- Rename + rewrite: `tools/embed_vlc_probe.sh` → `tools/embed_vlc.sh`
- Create: `iosApp/ThirdParty/MobileVLCKit-NOTICE.txt`, `iosApp/ThirdParty/MobileVLCKit-COMPONENTS.txt`
- Modify: `iosApp/iosApp.xcodeproj/project.pbxproj`
  - Rename phase `Embed Debug VLC prototype` → `Embed VLC engine`, script `bash "$SRCROOT/../tools/embed_vlc.sh"`.
  - Release config `7555FFA7242A565B00829871`: add the vendor `FRAMEWORK_SEARCH_PATHS` entry, `-framework MobileVLCKit` in `OTHER_LDFLAGS`, and the slice settings.
  - Rename `VLC_PROBE_SLICE` → `VLC_SLICE` in both configs.
  - Leave `EXCLUDED_SOURCE_FILE_NAMES` and the mirroring phase untouched.
- Modify: `tools/run_vlc_format_probe.sh` (setup-script name in messages), `docs/STORE.md` (replace "Release has no VLC…" with the license section below)
- Test: `tools/test_vlc_packaging.py` (rewrite)

**Interfaces:**
- Produces: `embed_vlc.sh` contract, used by Task 7.
  - Inputs: `CONFIGURATION`, `PLATFORM_NAME`, `ARCHS`, `TARGET_BUILD_DIR`, `FRAMEWORKS_FOLDER_PATH`, `UNLOCALIZED_RESOURCES_FOLDER_PATH`, `SRCROOT`, optional `VLC_VENDOR_DIR` (default `$SRCROOT/Vendor/MobileVLCKit-binary`), optional `EXPANDED_CODE_SIGN_IDENTITY`.
  - Outputs: `<app>/Frameworks/MobileVLCKit.framework` (binary thinned to exactly `$ARCHS`, no `dSYMs`, `PrivateHeaders`, `Headers` or `Modules`), plus `<app>/ThirdParty/MobileVLCKit-COPYING.txt`, `MobileVLCKit-NOTICE.txt` and `MobileVLCKit-COMPONENTS.txt`.
  - On a missing vendor dir, it exits non-zero in **every** configuration with `error: Missing MobileVLCKit. Run bash tools/setup_vlc.sh from the repository root.`
- Produces: notice file format (parsed in Task 6). UTF-8 header lines `Title: …`, `Summary: …`, `Source: …` (one URL per `Source:` line), `Offer: …`, then a blank line, then free text.

- [ ] **Step 1: Write the failing packaging test** (`tools/test_vlc_packaging.py`, `unittest`).
  - Read the phase script from the project via Ruby `xcodeproj`, as `tools/test_mirror_packaging.py` does, and assert the phase is named `Embed VLC engine`.
  - Build disposable fake vendor frameworks in a temp dir:
    - device: `xcrun -sdk iphoneos clang -dynamiclib -arch arm64 -arch arm64e`;
    - simulator: `xcrun -sdk iphonesimulator clang -dynamiclib -arch arm64 -arch x86_64`;
    - each with `Headers/`, `PrivateHeaders/`, `Modules/` and a sibling `dSYMs/`, plus `COPYING.txt`.
  - Point `VLC_VENDOR_DIR` at them.
  - Tests and assertions:
    - `test_release_device_embeds_thinned_framework`:
      - `CONFIGURATION=Release PLATFORM_NAME=iphoneos ARCHS=arm64` → `lipo -archs` of the embedded binary == `"arm64"`;
      - `Headers`, `PrivateHeaders`, `Modules` and `dSYMs` absent;
      - COPYING, NOTICE and COMPONENTS present;
      - NOTICE contains `LGPL`, `Source: https://code.videolan.org/videolan/VLCKit` and `Offer:`, and does not contain `Debug`.
    - `test_release_simulator_thins_to_archs`: `ARCHS=arm64` → `"arm64"`.
    - `test_debug_matches_release_layout`: Debug output == Release output (same file list).
    - `test_missing_vendor_fails_in_release`: non-zero exit, stderr contains `tools/setup_vlc.sh`.
    - `test_stale_output_replaced_unrelated_preserved`: a pre-existing `Frameworks/Shared.framework/Shared` and `ThirdParty/other.txt` survive, and a stale `MobileVLCKit.framework/stale` is gone.

- [ ] **Step 2: Run and confirm it fails.** Run: `python3 tools/test_vlc_packaging.py`. Expected: FAIL (phase still named `Embed Debug VLC prototype`; Release branch deletes the framework).

- [ ] **Step 3: Implement.**
  - `tools/embed_vlc.sh`: `rsync -a --delete` the slice framework minus `Headers PrivateHeaders Modules`. Then, for each arch in the binary not in `$ARCHS`, `lipo -remove`. Then copy the three text files, then `codesign` when an identity is set.
  - Keep the `is_relative_to(app)` safety check for deletions.
  - The NOTICE content is fixed copy (`Title: MobileVLCKit 3.7.3 (VideoLAN)`):
    - Summary: `Compatibility playback uses MobileVLCKit and libVLC, licensed under the GNU Lesser General Public License version 2.1 or later. It is included unmodified as a separate dynamic library (Frameworks/MobileVLCKit.framework) that can be replaced with a compatible build.`
    - Sources: `https://code.videolan.org/videolan/VLCKit` (commit 319ed2c0) and `https://download.videolan.org/pub/cocoapods/prod/MobileVLCKit-3.7.3-319ed2c0-79128878.tar.xz` (libVLC 79128878).
    - Offer: `For at least three years after you receive this version, email alicious.apps@gmail.com to receive the complete corresponding source code of MobileVLCKit for no more than the cost of distribution.`
  - Generate `MobileVLCKit-COMPONENTS.txt` from the upstream VLCKit 3.7.3 tag / libVLC 79128878 contrib list (`vlc/contrib/src/*/` enabled for iOS in VLCKit's build script). Format: one line per library, `name — license — upstream URL`. Mark the header `Unverified until owner gate G3`.
  - In `docs/STORE.md`, add a "VLC in Release (P1.1)" section recording:
    - packaging facts (dynamic, @rpath, thinned to arm64, unmodified);
    - the §6(b)+§6(c) approach;
    - gates G1–G5 as open checkboxes.

- [ ] **Step 4: Run and confirm it passes.** Run: `python3 tools/test_vlc_packaging.py && python3 tools/test_mirror_packaging.py`. Expected: both OK (the mirroring packaging test proves the Debug-only phase is unchanged).

- [ ] **Step 5: Commit.**
```bash
git add -A tools/setup_vlc.sh tools/embed_vlc.sh tools/setup_vlc_probe.sh tools/embed_vlc_probe.sh tools/test_vlc_packaging.py tools/run_vlc_format_probe.sh iosApp/ThirdParty iosApp/iosApp.xcodeproj/project.pbxproj docs/STORE.md
git commit -m "build(ios): embed thinned dynamic MobileVLCKit with LGPL notices in all configurations"
```

### Task 2: Playback error kinds and the pure classifier

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackErrorClassifier.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/StreamPlayer.kt` (`PlaybackState.Error`)
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackErrorClassifierTest.kt`

**Interfaces:**
- Produces:
  - `enum class PlaybackErrorKind { Codec, Container, Transport, Protected, Auth, Network, Missing, Unknown }` with `val engineSwitchable: Boolean`, true only for `Codec`, `Container` and `Transport`.
  - `data class ErrorCode(val domain: String, val code: Long)`
  - `data class NativeErrorFacts(val codes: List<ErrorCode>, val httpStatus: Int? = null)`: the primary error first, then the `NSUnderlyingErrorKey` chain. Never holds a URL.
  - `fun classifyNativeError(facts: NativeErrorFacts): PlaybackErrorKind`
  - `fun preflightErrorKind(url: String): PlaybackErrorKind?`: `Missing` for a blank URL or one without a scheme; `Transport` for schemes other than `http`, `https` and `file` (e.g. `rtsp`, `rtmp`, `udp`, `rtp`, `mms`); null otherwise.
  - `PlaybackState.Error(val message: String?, val kind: PlaybackErrorKind = PlaybackErrorKind.Unknown)`. The default keeps every existing call site and Android unchanged.

Code tables (pinned; Task 3's probe may only **add** observed codes, each with a matching test row in the same commit):

| Kind | Codes |
|---|---|
| Auth | `httpStatus` 401, 403; `NSURLErrorDomain` -1012, -1013; `CoreMediaErrorDomain` -12660 |
| Missing | `httpStatus` 404, 410; `NSURLErrorDomain` -1000, -1100; `CoreMediaErrorDomain` -12938 |
| Network | `NSURLErrorDomain` -1001, -1003, -1004, -1005, -1009, -1018, -1020 |
| Protected | `AVFoundationErrorDomain` -11831, -11835, -11836 |
| Codec | `AVFoundationErrorDomain` -11821, -11833, -11839, -11855 |
| Container | `AVFoundationErrorDomain` -11822, -11828, -11829, -11853, -11864 |
| Transport | `AVFoundationErrorDomain` -11850; `NSURLErrorDomain` -1002 |

Precedence: if any code in the chain (or `httpStatus`) is Auth/Missing/Network/Protected, that kind wins, in that order. Otherwise the first switchable match in chain order wins. Otherwise `Unknown`.

- [ ] **Step 1: Write the failing test.**
```kotlin
@Test fun tableRowsClassify() { /* one assertEquals per table row above, e.g. */
    assertEquals(PlaybackErrorKind.Codec, classifyNativeError(NativeErrorFacts(listOf(ErrorCode("AVFoundationErrorDomain", -11833)))))
    assertEquals(PlaybackErrorKind.Auth, classifyNativeError(NativeErrorFacts(listOf(ErrorCode("CoreMediaErrorDomain", -12345)), httpStatus = 403)))
}
@Test fun blockingCauseAnywhereInChainWins() {
    assertEquals(PlaybackErrorKind.Network, classifyNativeError(NativeErrorFacts(listOf(
        ErrorCode("AVFoundationErrorDomain", -11828), ErrorCode("NSURLErrorDomain", -1009)))))
}
@Test fun unknownAndEmptyAreNotSwitchable() {
    assertEquals(PlaybackErrorKind.Unknown, classifyNativeError(NativeErrorFacts(emptyList())))
    assertEquals(PlaybackErrorKind.Unknown, classifyNativeError(NativeErrorFacts(listOf(ErrorCode("AVFoundationErrorDomain", -11800)))))
    assertFalse(PlaybackErrorKind.Unknown.engineSwitchable); assertFalse(PlaybackErrorKind.Auth.engineSwitchable)
    assertTrue(PlaybackErrorKind.Transport.engineSwitchable)
}
@Test fun preflightSchemes() {
    assertEquals(PlaybackErrorKind.Missing, preflightErrorKind("  "))
    assertEquals(PlaybackErrorKind.Transport, preflightErrorKind("rtsp://cam.test/live"))
    assertEquals(PlaybackErrorKind.Transport, preflightErrorKind("UDP://@239.0.0.1:1234"))
    assertNull(preflightErrorKind("https://media.test/a.m3u8")); assertNull(preflightErrorKind("file:///v.mkv"))
}
@Test fun errorDefaultsToUnknownKind() { assertEquals(PlaybackErrorKind.Unknown, PlaybackState.Error("x").kind) }
```

- [ ] **Step 2: Run and confirm it fails.** Run: `./gradlew :shared:iosSimulatorArm64Test --tests "com.alicious.streambox.player.PlaybackErrorClassifierTest"`. Expected: compile FAIL (`Unresolved reference: classifyNativeError`).

- [ ] **Step 3: Implement** the types and functions above in `PlaybackErrorClassifier.kt`, using a `Map<String, Map<Long, PlaybackErrorKind>>` table. Add `kind` with its default to `PlaybackState.Error`. Scheme parsing is case-insensitive via `substringBefore("://")`. No logging anywhere.

- [ ] **Step 4: Run and confirm it passes.** Run the Step 2 command, then `./gradlew :shared:iosSimulatorArm64Test :androidApp:assembleDebug`. Expected: PASS, full suite green, Android builds.

- [ ] **Step 5: Commit.**
```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackErrorClassifier.kt shared/src/commonMain/kotlin/com/alicious/streambox/player/StreamPlayer.kt shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackErrorClassifierTest.kt
git commit -m "feat(player): classify playback errors into engine-switchable kinds"
```

### Task 3: iOS native error facts, external-route flag and real-error probe

**Files:**
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/player/NativeErrorFacts.ios.kt`
- Modify: `shared/src/iosMain/kotlin/com/alicious/streambox/player/StreamPlayer.ios.kt`
  - `setMedia`: run `preflightErrorKind` first; the "Invalid stream URL" error carries kind `Missing`.
  - `updateFromPlayer` `AVPlayerItemStatusFailed`: build an `Error` with kind from `classifyNativeError`.
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/StreamPlayer.kt` (new default member)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/SwitchingStreamPlayer.kt` (delegate the new member to `renderPlayer`)
- Test: `shared/src/iosTest/kotlin/com/alicious/streambox/player/NativeErrorFactsTest.kt`
- Create: `tools/native_error_probe.swift`; Modify: `tools/run_vlc_format_probe.sh` (`PROBE_KIND=errors`)

**Interfaces:**
- Consumes: `NativeErrorFacts`, `ErrorCode`, `classifyNativeError`, `preflightErrorKind` (Task 2).
- Produces:
  - `internal fun nativeErrorFacts(error: NSError?, httpStatus: Long?): NativeErrorFacts`. Walks `NSUnderlyingErrorKey` up to depth 5 and reads only `domain` and `code`; `httpStatus` is taken only when it is in 400..599.
  - `internal fun lastHttpStatus(item: AVPlayerItem): Long?`, from `item.errorLog()?.events` last `errorStatusCode`.
  - `StreamPlayer.externalVideoRouteActive: Boolean get() = false`; `IosStreamPlayer` overrides it with `avPlayer.externalPlaybackActive`.

- [ ] **Step 1: Write the failing test** (`NativeErrorFactsTest`, iosTest).
  - `chainIsFlattenedInOrder`: `NSError(AVFoundationErrorDomain, -11800, userInfo = [NSUnderlyingErrorKey: NSError(NSOSStatusErrorDomain, -12847)])` → codes == `[("AVFoundationErrorDomain", -11800), ("NSOSStatusErrorDomain", -12847)]`.
  - `urlNeverEntersFacts`: an NSError with `NSURLErrorFailingURLStringErrorKey = "http://user:SECRET@host.test/x"` → `facts.toString()` contains neither `SECRET` nor `host.test`.
  - `httpStatusOutsideErrorRangeIgnored`: status 200 → `httpStatus == null`; 403 → 403.
  - `cyclicOrDeepChainIsBounded`: a 10-deep chain → `codes.size == 6`.
  - `invalidUrlReportsMissing`: `IosStreamPlayer().setMedia("   ")` → state is `PlaybackState.Error` with `kind == Missing`.

- [ ] **Step 2: Run and confirm it fails.** Run: `./gradlew :shared:iosSimulatorArm64Test --tests "com.alicious.streambox.player.NativeErrorFactsTest"`. Expected: compile FAIL (`Unresolved reference: nativeErrorFacts`).

- [ ] **Step 3: Implement** the Interfaces above. In the failed branch, `PlaybackState.Error(item.error?.localizedDescription, classifyNativeError(nativeErrorFacts(item.error, lastHttpStatus(item))))`. Then write the probe:
  - `tools/native_error_probe.swift` drives a bare `AVPlayer` (no Shared framework) against the existing loopback fixture server.
  - The runner gains `/status/403`, `/status/404` and `/unreachable` handling; the unreachable case points at a closed port.
  - Cases: `owned.mkv` (Container/Codec expected), progressive `owned.ts` without range support (Transport or Container), 403 HLS (Auth), 404 (Missing), closed port (Network).
  - It writes `{case, domain, code, underlying[], httpStatus}` to `results.json`. No URLs, only case names.
  - Rule: if a fixture's observed codes classify to `Unknown`, add the observed code to the Task 2 table under the expected kind, with a test row, in this commit. If an observed class contradicts the table (e.g. 403 classifies as Codec), stop and report.

- [ ] **Step 4: Run and confirm it passes.**
  - `./gradlew :shared:iosSimulatorArm64Test`: PASS.
  - `SIMULATOR_UDID=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37 PROBE_KIND=errors bash tools/run_vlc_format_probe.sh`: `allPassed: true`, every case classified as expected.
  - `./gradlew :androidApp:assembleDebug`: PASS.

- [ ] **Step 5: Commit.**
```bash
git add shared/src/iosMain/kotlin/com/alicious/streambox/player shared/src/iosTest/kotlin/com/alicious/streambox/player/NativeErrorFactsTest.kt shared/src/commonMain/kotlin/com/alicious/streambox/player tools/native_error_probe.swift tools/run_vlc_format_probe.sh shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackErrorClassifierTest.kt
git commit -m "feat(ios): classify AVPlayer failures from the error chain without URLs"
```

### Task 4: Auto recovery policy in PlaybackSession

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/player/EngineRecoveryPolicy.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackSession.kt` (`onPlayerState`, `carConnected` setter, `play`/`retry`/`start` reset per-candidate auto state)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/analytics/Analytics.kt` (event constant)
- Modify: `shared/src/commonTest/kotlin/com/alicious/streambox/fakes/Fakes.kt` (`FakeStreamPlayer.externalVideoRouteActive` var; `fail(kind)` helper that sets `PlaybackState.Error("x", kind)`)
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/EngineRecoveryPolicyTest.kt`, `shared/src/commonTest/kotlin/com/alicious/streambox/player/AutoCompatibilitySessionTest.kt`

**Interfaces:**
- Consumes: `PlaybackErrorKind.engineSwitchable`, `PlaybackState.Error.kind` (Task 2); `StreamPlayer.externalVideoRouteActive` (Task 3).
- Produces:
  - `enum class RecoveryMedia { Channel, LocalVideo, Cast }`
  - `data class RecoveryInput(val kind: PlaybackErrorKind, val onCompatibility: Boolean, val compatibilityChosenAutomatically: Boolean, val compatibilityAvailable: Boolean, val media: RecoveryMedia, val candidateIndex: Int, val candidateCount: Int, val externalVideoRouteActive: Boolean)`
  - `sealed interface RecoveryStep { data object SwitchToCompatibility : RecoveryStep; data object NextCandidate : RecoveryStep; data object GiveUp : RecoveryStep }`
  - `fun nextRecoveryStep(input: RecoveryInput): RecoveryStep`
  - `AnalyticsEvents.PLAYBACK_ENGINE_AUTO_SWITCHED = "playback_engine_auto_switched"`, params `PARAM_ERROR` = `kind.name.lowercase()` and the surface. Never the URL.

Rules, in order:
1. On native, the kind is switchable, the compatibility engine is available, the media is not `Cast`, and no external video route is active → `SwitchToCompatibility`.
2. On compatibility chosen manually → `GiveUp` (keeps `aManualCompatibilityErrorDoesNotAutomaticallySwitchEngineToABackup`).
3. Media is `Channel` and `candidateIndex + 1 < candidateCount` → `NextCandidate`. This covers both native non-switchable errors (today's behaviour) and auto-chosen compatibility failing; `SwitchingStreamPlayer.setMedia` already returns to native.
4. Otherwise → `GiveUp`.

Bound: at most 2 engine attempts per candidate.

Session decisions:
- Casts stay native-only in P1.1.
- A car connection change keeps today's reset to native (the car owns the drawable), and it clears the "auto already tried on this candidate" flag. One fresh auto attempt is allowed per connection change.

- [ ] **Step 1: Write the failing tests.**
  - `EngineRecoveryPolicyTest`: one test per rule, plus these cases:
    - `castNeverSwitches`;
    - `unavailableCompatibilityFallsToBackups` (Codec, no factory, index 0 of 2 → `NextCandidate`);
    - `externalVideoRouteSuppressesAutoSwitch` (Codec + route active → `NextCandidate`/`GiveUp`, never `SwitchToCompatibility`);
    - `autoCompatibilityFailureMovesToNextCandidate`;
    - `lastCandidateGivesUp`.
  - `AutoCompatibilitySessionTest`, with the `SwitchingStreamPlayer` + `FakeStreamPlayer` setup of `CompatibilitySessionTest`:
    - `codecErrorSwitchesToCompatibilityWithSameUrlAndMute`: muted, native `fail(Codec)` → `wrapper.usingCompatibilityEngine`; the compat fake's `mediaCalls.single().first == "https://media.test/a"`; `isMuted()`; `session.state` is not Error; one `PLAYBACK_ENGINE_AUTO_SWITCHED` event whose params contain no `media.test`.
    - `offlineAuthAndMissingNeverSwitchEngine`: for each of Network/Auth/Missing/Protected/Unknown on a channel with one backup → `!usingCompatibilityEngine` and the native fake got the backup URL next.
    - `autoSwitchWaitsForNativeStopBeforeCompatibilityLoads`: the native backend is `SlowRelease` → after `fail(Codec)` the compat `mediaCalls` are empty until `finish()`, then exactly 1.
    - `autoRecoveryIsBoundedAcrossBackups`: primary + 2 backups, every attempt fails with Codec on both engines → total `setMedia` calls across fakes == 6; final `session.state` is `PlaybackState.Error`; `CHANNEL_PLAY_FAILED` tracked once.
    - `stopDuringAutoSwitchLeavesSessionIdle`: `SlowRelease` native, `fail(Codec)`, `session.stop()`, `finish()` → compat `mediaCalls` empty; state `Idle`.
    - `pauseDuringAutoSwitchStaysPaused`: `fail(Codec)` with `SlowRelease`, `session.pause()`, `finish()` → the compat fake's state is `Paused`.
    - `localVideoAutoSwitchKeepsResumePosition`: a local video with saved position 60_000, native `fail(Container)` → after compat reports `Playing`, `compat.seeks == listOf(60_000L)`.
    - `carConnectionChangeRestoresNativeAndAllowsOneNewAutoSwitch`: auto→compat, `carConnected = true` → native; native `fail(Codec)` → compat again; that compat fails → `GiveUp` (no third switch).
    - `externalMediaStillCannotSelectCompatibility`: a cast with `fail(Codec)` → `!usingCompatibilityEngine`, state Error.

- [ ] **Step 2: Run and confirm it fails.** Run: `./gradlew :shared:iosSimulatorArm64Test --tests "com.alicious.streambox.player.EngineRecoveryPolicyTest" --tests "com.alicious.streambox.player.AutoCompatibilitySessionTest"`. Expected: compile FAIL (`Unresolved reference: nextRecoveryStep`).

- [ ] **Step 3: Implement** `nextRecoveryStep` in `EngineRecoveryPolicy.kt`, then replace the backup condition at the top of `PlaybackSession.onPlayerState` with one `nextRecoveryStep` call.
  - `SwitchToCompatibility`: set `_state` Buffering, `autoCompatibilityCandidate = candidateIndex`, `activePlayer.useCompatibilityEngine()`, track the event.
  - `NextCandidate`: today's backup branch.
  - `GiveUp`: fall through to today's error handling.
  - `compatibilityChosenAutomatically` = `autoCompatibilityCandidate == candidateIndex && usingCompatibilityEngine`.
  - `RecoveryMedia` comes from `_current`/`_external.localVideoId`.
  - The recovery runs only while `playbackRequested`.

- [ ] **Step 4: Run and confirm it passes.** Run: `./gradlew :shared:iosSimulatorArm64Test :androidApp:assembleDebug`. Expected: all tests PASS, including the existing `CompatibilitySessionTest`, `BackupStreamsTest` and `SwitchingStreamPlayerTest`. Android builds; Android has no compat factory, so rule 1 never fires.

- [ ] **Step 5: Commit.**
```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/player shared/src/commonMain/kotlin/com/alicious/streambox/analytics/Analytics.kt shared/src/commonTest/kotlin/com/alicious/streambox
git commit -m "feat(player): auto-switch to the compatibility engine on classified media errors"
```

### Task 5: Release VLC backend, PiP/AirPlay chrome and the no-URL-logging probe

**Files:**
- Rename + modify: `iosApp/iosApp/Playback/VLCProbeBackend.swift` → `iosApp/iosApp/Playback/VLCBackend.swift`
  - Drop `#if DEBUG`; class `VLCBackend`.
  - `VLCMediaPlayer(options: ["--quiet", "--no-stats", "--verbose=-1"])`; never set `VLCLibrary.debugLogging`.
  - Update the pbxproj file reference/build file name.
- Modify: `iosApp/iosApp/iOSApp.swift:15-16` (call `VLCBackend.install()` unconditionally)
- Modify: `tools/run_vlc_format_probe.sh` (`SOURCES` path to `VLCBackend.swift`, drop `-D DEBUG`)
- Create: `tools/vlc_logging_probe.swift`; Modify: `tools/run_vlc_format_probe.sh` (`PROBE_KIND=logging`)
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/player/EngineChrome.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/player/PlayerViewModel.kt` (`syncEngineUi` uses `engineChrome`)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/player/PlayerScreen.kt` (AirPlay at :288 and PiP gated on the chrome flags; `CompatibilityButton` copy)
- Modify: `shared/src/iosMain/kotlin/com/alicious/streambox/player/StreamPlayerSurface.ios.kt` (call `unbindIosPip(layer)` when the backend becomes `IosCompatibilityPlayer`)
- Modify: `iosApp/iosApp/CarWindow/CarWindowViews.swift:425,432` (labels)
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/player/EngineChromeTest.kt`

**Interfaces:**
- Consumes: `PlaybackSession.usingCompatibilityEngine`, `renderRevision` (existing).
- Produces:
  - `data class EngineChrome(val showPip: Boolean, val showAirPlay: Boolean, val notice: String?)`
  - `fun engineChrome(usingCompatibility: Boolean, pipSupportedBySystem: Boolean, remote: Boolean): EngineChrome`
  - `PlayerUiState.compatibilityNotice: String?`

Fixed copy (EN only):
- notice: `Compatibility mode · AirPlay sends audio only; Picture in Picture is off`
- button: `Try compatibility mode` / `Use default player`
- subtitle under the button while active: `Powered by VLCKit (VideoLAN) · LGPL 2.1+ · see About`
- the car window uses the same two button labels

- [ ] **Step 1: Write the failing test** (`EngineChromeTest`).
  - `compatibilityChromeHidesPipAndAirPlay`: `engineChrome(true, true, false)` == `EngineChrome(showPip = false, showAirPlay = false, notice = "Compatibility mode · AirPlay sends audio only; Picture in Picture is off")`.
  - `nativeChromeKeepsPlatformCapabilities`: `engineChrome(false, true, false)` == `EngineChrome(true, true, null)`; `engineChrome(false, false, false).showPip == false`.
  - `remoteHidesAirPlayRegardlessOfEngine`: `engineChrome(false, true, true).showAirPlay == false`.

- [ ] **Step 2: Run and confirm it fails.** Run: `./gradlew :shared:iosSimulatorArm64Test --tests "com.alicious.streambox.presentation.screens.player.EngineChromeTest"`. Expected: compile FAIL (`Unresolved reference: engineChrome`).

- [ ] **Step 3: Implement.**
  - Write `engineChrome` per the test, and wire it into `syncEngineUi`; `PipSession.active` keeps its existing `!compatible` rule.
  - Rename the backend and remove the `DEBUG` guards (only for VLC; mirroring guards stay).
  - Write `tools/vlc_logging_probe.swift`. It loads `http://probeuser:SB_SENTINEL_9F2C@127.0.0.1:<port>/missing.ts` through `VLCBackend` and runs to the error state. Meanwhile the runner captures the app's stdout/stderr (`simctl launch --console-pty`) and `xcrun simctl spawn <udid> log show --last 2m --predicate 'process == "VLCFormatProbe"'`.
  - The probe passes when neither capture contains `SB_SENTINEL_9F2C` or `probeuser`.

- [ ] **Step 4: Run and confirm it passes.**
  - `./gradlew :shared:iosSimulatorArm64Test`: PASS.
  - `SIMULATOR_UDID=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37 PROBE_KIND=logging bash tools/run_vlc_format_probe.sh`: `allPassed: true`.
  - `PROBE_KIND=timeout` and `PROBE_KIND=network` still pass with the renamed backend.
  - `./gradlew :androidApp:assembleDebug`: PASS.

- [ ] **Step 5: Commit.**
```bash
git add -A iosApp/iosApp/Playback iosApp/iosApp/iOSApp.swift iosApp/iosApp/CarWindow/CarWindowViews.swift iosApp/iosApp.xcodeproj/project.pbxproj tools/vlc_logging_probe.swift tools/run_vlc_format_probe.sh shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/player shared/src/iosMain/kotlin/com/alicious/streambox/player/StreamPlayerSurface.ios.kt shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/player/EngineChromeTest.kt
git commit -m "feat(ios): ship the VLC compatibility backend; hide PiP and AirPlay while it plays"
```

### Task 6: Third-party notice, license text and source offer in About

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/about/ThirdPartyNotices.kt`
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/presentation/screens/about/ThirdPartyNotices.ios.kt`, `shared/src/androidMain/kotlin/com/alicious/streambox/presentation/screens/about/ThirdPartyNotices.android.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/about/AboutScreen.kt` (new "Third-party software" section after `about_opensource_list`)
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/about/ThirdPartyNoticesTest.kt`

**Interfaces:**
- Consumes: the notice file format and the bundle paths `ThirdParty/MobileVLCKit-NOTICE.txt`, `ThirdParty/MobileVLCKit-COPYING.txt`, `ThirdParty/MobileVLCKit-COMPONENTS.txt` (Task 1).
- Produces:
  - `data class ThirdPartyNotice(val title: String, val summary: String, val sources: List<String>, val offer: String?, val licenseText: String, val componentsText: String?)`
  - `fun parseNotice(noticeText: String, licenseText: String, componentsText: String?): ThirdPartyNotice?`: null when the `Title` or `Summary` header is missing or `licenseText` is blank.
  - `expect fun bundledThirdPartyNotices(): List<ThirdPartyNotice>`: on iOS, reads the three files from `NSBundle.mainBundle`; Android returns `emptyList()`.

UI: for each notice it shows the title and summary, then these buttons:
- `View license (LGPL 2.1)` toggles the full license text inline;
- `Included components` toggles the components text;
- one `Source code` button per source opens it via `LocalUriHandler`;
- `Request source by email` opens `mailto:alicious.apps@gmail.com?subject=MobileVLCKit%203.7.3%20source`.

All new strings are English literals, following the existing `CompatibilityButton` practice.

- [ ] **Step 1: Write the failing test.**
  - `parsesShippedNoticeFile`: read the real `iosApp/ThirdParty/MobileVLCKit-NOTICE.txt` content (copy it into the test as a raw string constant that must match the file; Task 7 diffs them) → title `MobileVLCKit 3.7.3 (VideoLAN)`; `sources.size == 2`; `sources[0] == "https://code.videolan.org/videolan/VLCKit"`; `offer!!.contains("three years")`.
  - `missingLicenseRejects`: `parseNotice(valid, "", null) == null`.
  - `missingTitleRejects`: a notice without `Title:` → null.

- [ ] **Step 2: Run and confirm it fails.** Run: `./gradlew :shared:iosSimulatorArm64Test --tests "com.alicious.streambox.presentation.screens.about.ThirdPartyNoticesTest"`. Expected: compile FAIL (`Unresolved reference: parseNotice`).

- [ ] **Step 3: Implement** the parser, the expect/actuals and the About section per Interfaces. The iOS actual uses `NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)` on `pathForResource` within the `ThirdParty` directory, and returns `emptyList()` if any required file is missing.

- [ ] **Step 4: Run and confirm it passes.** Run: `./gradlew :shared:iosSimulatorArm64Test :androidApp:assembleDebug`. Expected: PASS; Android About is unchanged (empty list → section hidden).

- [ ] **Step 5: Commit.**
```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/about shared/src/iosMain/kotlin/com/alicious/streambox/presentation/screens/about shared/src/androidMain/kotlin/com/alicious/streambox/presentation/screens/about shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/about
git commit -m "feat(about): show the MobileVLCKit LGPL notice, license and source offer"
```

### Task 7: Verification, artifact inspection, size and ROADMAP

**Files:**
- Create: `tools/inspect_release_app.py`
- Modify: `docs/STORE.md` (size table; replace the "Local VLC phone and car-window prototype" Release sentence)
- Modify: `docs/ROADMAP.md` (§8d entries)
- Modify: `docs/superpowers/plans/2026-10-17-cartv-parity.md` (P1.1 status only; leave the row text)

**Interfaces:**
- Consumes: Task 1 bundle layout, Task 5 class name `VLCBackend`.
- Produces: `python3 tools/inspect_release_app.py <path/to/StreamBox.app>`, which exits 0 only when all of these hold:
  - `Frameworks/MobileVLCKit.framework/MobileVLCKit` exists and `lipo -archs` lists only the built `ARCHS`;
  - `otool -L` of the app binary includes `@rpath/MobileVLCKit.framework/MobileVLCKit`;
  - the three `ThirdParty/MobileVLCKit-*.txt` files exist, and NOTICE matches `iosApp/ThirdParty/MobileVLCKit-NOTICE.txt` byte for byte;
  - no `PlugIns/StreamBoxBroadcast.appex`;
  - `nm` of the app binary shows no `MirrorReceiver`/`MirrorRenderer`/`MirrorLabView` symbols, and `otool -L` shows no `ReplayKit`;
  - the Live Activity extension is still present.

- [ ] **Step 1: Prove the inspector bites.** Build Debug for the simulator, then run the inspector on it.
  - Build: `DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug -sdk iphonesimulator -destination 'id=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37' -derivedDataPath build/p11-debug build`
  - Inspect: `python3 tools/inspect_release_app.py build/p11-debug/Build/Products/Debug-iphonesimulator/StreamBox.app`
  - Expected: BUILD SUCCEEDED, then the inspector exits non-zero naming `StreamBoxBroadcast.appex` (Debug contains mirroring).

- [ ] **Step 2: Release build and inspection.** Run the same build with `-configuration Release -derivedDataPath build/p11-release`, then `python3 tools/inspect_release_app.py build/p11-release/Build/Products/Release-iphonesimulator/StreamBox.app`. Expected: BUILD SUCCEEDED; inspector exit 0.

- [ ] **Step 3: Full suites.** Run:
  - `./gradlew :shared:iosSimulatorArm64Test :androidApp:assembleDebug`
  - `python3 tools/test_vlc_packaging.py`
  - `python3 tools/test_mirror_packaging.py`
  - `PROBE_KIND=errors`, `logging`, `timeout` and `formats` runs of `tools/run_vlc_format_probe.sh` against `F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37`

  Expected: all green; record the shared test count.

- [ ] **Step 4: Simulator behaviour check (Release build installed on the UDID).**
  - Phone: play an owned MKV/MPEG-4 fixture through a local M3U → the native error auto-switches to compatibility mode; the notice shows; the AirPlay and PiP buttons are hidden; the About section opens the license and components text.
  - Car window: with the gate closed, no VLC picture.
  - Take screenshots and keep them outside git.

- [ ] **Step 5: Measure size.**
  - Record `du -sk` of the Release simulator `.app` for this commit and for the pre-P1.1 baseline `c9b7568` (built in a temporary `git worktree` with the same command).
  - Record `stat -f%z` of the embedded arm64 device binary, produced by `tools/embed_vlc.sh` with `PLATFORM_NAME=iphoneos ARCHS=arm64` into a temp bundle.
  - If local Apple Development signing works without any credential entry, `xcodebuild archive` + `-exportArchive` with `thinning = iPhone17,1` and record the App Thinning Size Report's compressed/uncompressed numbers. Otherwise record "device thinned size: pending owner (G4)".
  - Write the numbers to a "VLC in Release (P1.1)" size table in `docs/STORE.md`.

- [ ] **Step 6: Docs.** Add these entries in `docs/ROADMAP.md` §8d, stating exactly what was verified:
  - `[x] VLC engine in Release (P1.1)`: dynamic arm64-thinned MobileVLCKit 3.7.3 embedded with LGPL notice/license/components/source offer in About; classified auto-switch (codec/container/transport only, bounded with backups, casts native-only); PiP/AirPlay hidden while compatibility plays. Evidence: N shared tests, packaging and inspector checks, error/logging probes, Release simulator build. Size: X.
  - `[ ] VLC Release distribution`: blocked on owner gates G1–G5 (legal sign-off, source-offer commitment, component list, App Store validation, naming).
  - `[ ] Physical iPhone VLC checks`: AirPlay audio route sync, PiP absence, thermal over 30 min, real car gate. Not verified.

  Also mark P1.1 in the master plan as "implemented; distribution gated (G1–G5)".

- [ ] **Step 7: Commit.**
```bash
git add tools/inspect_release_app.py docs/STORE.md docs/ROADMAP.md docs/superpowers/plans/2026-10-17-cartv-parity.md
git commit -m "docs: record P1.1 VLC Release verification, size and open owner gates"
```
