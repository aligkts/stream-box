# P2.5 Browser Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** iPhone-only temporary browser with explicit favorites and user-selected video transfer to the existing phone/car session.
**Architecture:** Shared BrowserFavorites validates bounded JSON in app_setting; PlaybackSession distinguishes browser-origin external media from casts. An optional common BrowserControl hook presents a Swift UIKit WKWebView controller in the phone scene; an iOS BrowserBridge exposes shared storage/session operations. The Compose player adopts the handoff through its existing resume-session route.
**Tech Stack:** Kotlin Multiplatform, kotlinx.serialization, Ktor URL parsing, Compose, Swift/UIKit/WebKit, Xcode 26.5.
**Spec:** docs/superpowers/specs/2026-10-20-cartv-parity-p2-browser-design.md (approved by owner: “okey”).

## Global Constraints

- Main only, package com.alicious.streambox; no backend or later roadmap work.
- Browser only on iPhone; optional hook is unset on Android. No browser on car display.
- Never log browser text, URLs, titles, errors or page results; Now Playing title is Browser video.
- Fresh nonPersistent data store per presentation; only explicit favorites persist.
- Existing ParkGate/session stop barrier remain authoritative; browser playback never counts as a cast.
- New strings English per current ROADMAP deferral; existing Turkish resources retained.
- No new dependency. Public iOS15+ media suspension/close APIs verified in local26.5 headers.

## Review Focus

1. Navigation/background/car disconnect during asynchronous discovery/handoff must invalidate pending callbacks.
2. Browser audio and native playback must never overlap; suspend/close media before native request.
3. Untrusted page results, forbidden URL schemes, credentials and excessive input must be rejected natively.
4. Browser Ready/Error must never invoke cast callbacks, quota or cast analytics.
5. Temporary cookies/history and diagnostic descriptions must not leak after closing; favorite-save exact URL remains explicit.

### Task 1: Shared favorites and browser media origin

**Files:** create domain/browser/BrowserFavorites.kt and platform/BrowserControl.kt under commonMain; modify player/PlaybackSession.kt and di/Koin.kt; tests domain/browser/BrowserFavoritesTest.kt and player/PlaybackSessionTest.kt.
**Interfaces:** BrowserFavorite(url:String,title:String), BrowserFavorites(settings) with suspend all():List<BrowserFavorite>, save(url,title):Boolean, remove(url); normalizeBrowserUrl(input):String?; MAX_BROWSER_URL=4096, MAX_BROWSER_TITLE=120, MAX_BROWSER_FAVORITES=50. JSON version1, at most256KiB, malformed/unknown-version resets read to empty. Exact normalized-URL dedup; userinfo/controls/unsupported scheme/empty host rejected; no implicit HTTP downgrade. BrowserControl.open:(((Boolean)->Unit)->Unit)? callback indicates watch-on-phone. PlaybackSession.playBrowser(url:String,surface:PlaybackSurface), ExternalMedia.isBrowser:Boolean=false; browser fixed title, no cast tracking, native-only recovery. Existing playExternal remains cast.

- [x] Write failing tests: HTTPS default, HTTP allowed, schemes/userinfo/control/oversize denied; favorite save/dedup/remove/recreate/malformed-version/cap/redaction; browser queue reset, no cast events/callback, metadata generic.
- [x] Run `./gradlew :shared:iosSimulatorArm64Test --tests '*Browser*'` → FAIL missing API.
- [x] Implement bounded JSON validation with mutex around read-modify-write; preserve CancellationException. Refactor external setup through a private common method with explicit browser flag; retain existing cast behavior.
- [x] Run full shared suite and Android assemble → PASS; commit Task1.

### Task 2: iPhone browser, presentation, media handoff

**Files:** new iosMain/browser/BrowserBridge.kt; new iosApp/iosApp/Browser/BrowserController.swift and BrowserPage.swift; add project source refs; modify iOSApp.swift, App.kt, HomeScreen.kt and PlayerViewModel.kt (read adopted session watchOnPhone intent).
**Interfaces:** BrowserBridge singleton uses Koin BrowserFavorites and PlaybackSession; load/save/remove callbacks (fixed Boolean failure), prepare() pauses session, play(url,onCar):Boolean validates connection again, session watchOnPhone set by native callback route. Swift presenter installs BrowserControl.open before Compose UI, callback only after successful handoff. BrowserController owns WKWebView/ephemeral data store, controls, favorites/results sheets, native URL validation and generation counters. BrowserPage holds pure URL/result validation plus bounded detection script. Native allows only HTTP(S) navigation; direct recognized video/HLS MIME offered without autoplay. Reject custom schemes/downloads, default TLS handling, capture denied. User action scans currentSrc/src/source in main document/same-origin frames; mediaKeys/encrypted observation blocks protected candidates; generic labels; no privileged JS message handler.

- [x] Write a Swift executable policy harness for URL validation, dedup/cap, stale-generation invalidation, same-origin extraction script with owned fixture; observe FAIL before implementation.
- [x] Implement phone UI and platform hook. Native media paused on browser open. Suspend all page media and close presentations, invalidate page, dismiss/release webview, then play via bridge; recheck generation/app-active/car before final call. Background suspends page and cancels handoff; close cancels callbacks, releases delegates/observers/data store. No pending navigation restores content at reopen.
- [x] Register optional Browser Home entry only on iOS. Successful callback navigates PlayerDestination(resumeSession=true); route adopts watchOnPhone from session instead of restarting media.
- [x] Compile/test Swift harness, iOS Debug and shared tests → PASS; commit Task2.

### Task 3: Owned fixture, verification and docs

**Files:** tools/browser_fixture.py, tools/test_browser_policy.swift, docs/ARCHITECTURE.md, docs/STORE.md, docs/ROADMAP.md and master-plan row.

- [x] Serve owned loopback HTML/MP4; selftest relative/dynamic/duplicate/same-origin/cross-origin/blob/encrypted candidate pages, navigation/cookie/failure cases. Fixture never logs request paths or headers.
- [x] Observe iOS entry/navigation/favorite save/open/remove/discovery/transfer/close/reopen/failure when UI automation permits. Record every unobserved criterion explicitly, particularly audio, car gate, physical devices.
- [x] Run shared full tests, Android assembleDebug, iOS Debug+Release26.5, VLC/mirror packaging, Release inspector and logging/diagnostic review → PASS.
- [x] Fresh independent whole-change code review, fix Important/Critical findings with tests, record minors.
- [x] Update docs/ROADMAP evidence; local commits on main; no push or distribution upload.

## Execution rulings

Owner approved the full design and asked to implement in this ongoing session. Continue inline (same method as P2.4), with final independent review; no second approval for routine execution details. The single-main user instruction overrides worktree guidance. Design/plan docs do not constitute a promise of arbitrary-site transfer support.

## Execution record

- Owner approved design “okey”; shared implementation committed as b84c9f7.
- Shared661 tests/Android build green. Initial missing shared API tests failed, then passed.
- Swift policy harness initially failed on missing BrowserPage API; then passed. Final-review
  regression initially failed on missing beginHandoff/state API, then passed: every lifetime
  invalidation cancels pending handoff. No second reviewer needed for this tested fix pass.
- Independent browser_review: one Important stuck-handoff issue fixed as above; iPad restriction
  fixed with phone-idiom hook guard. Older WebKit file-input denial remains an explicitly
  unverified compatibility limit; ordinary interactions are suppressed by the isolated script,
  but it is not a security sandbox. No claim of hostile-page file-upload enforcement.
- Actual iOS26.5 WebKit probe:9/9 checks passed, using the exact bundled isolated scripts:
  same-origin/relative/dedup, encrypted/blob omission, dynamic insertion, ordinary file-input
  suppression, temporary cookie creation and fresh-store cookie/history isolation. Fixtures
  stayed on loopback; no browser request path, cookie or error was logged.
- App UI: Browser Home hook, blank initial view and owned HTTP page loading observed.
  Initial toolbar clipped; changed to equal-width icon buttons. Mac then locked, preventing
  final layout and favorite/transfer UI acceptance. Owner was asked asynchronously to unlock;
  implementation/automated gates continued. No unlock or lock-screen bypass was attempted.
- Additional native ownership check: explicit page resume/Reload pauses any native source
  that may have started during interruption before unsuspending WebKit.
- All app/car/audio/older-OS unobserved acceptance cases are listed in ROADMAP, not marked as
  device verified. Final build/packaging outcomes recorded alongside the final documentation.

Final automatic gates:661 shared tests/0 failures/0 errors and Android assembleDebug pass;
final Debug and Release simulator builds pass.11 VLC and3 mirror packaging tests pass;
Release inspector reports “has the Release shape”. No new BrowserController compiler warnings
remain after main-actor callback cleanup. Existing unrelated build warnings remain.
Logging scan of new production browser code found no print/log/analytics calls. Standalone
Swift policy/lifetime and Node extraction/file-input checks pass; real iOS WebKit probe9/9.
UI observation step is complete only as an evidence record with the Mac-lock barrier and
unobserved criteria documented; it does not claim the app acceptance checklist passed.

Local implementation commits: b84c9f7 (shared favorites/origin),52a6ec5 (iPhone browser, bridge, lifecycle hardening and fixture/probes). No push or upload.

## Phone acceptance follow-up — 2026-10-21

Owner unlocked the Mac. Observed final toolbar fit and labels; favorite save/open/remove with
exact-URL confirmation, preserved favorite after Browser close and blank reopen; Find video
listing two candidates; disabled car action with no car; successful phone handoff and native
picture from an owned colored H.264 fixture. Test fixture gained an optional `--clip` so its
mostly-black A/V-sync default need not be mistaken for absent picture; four fixture selftests
passed with the owned subtitle movie. The default clip and physical sync artifact were unchanged.

Observed a browser mini-player navigation defect: title disabled because no channel/local/server
ID exists. Added explicit isBrowser state and canOpenPlayer, reusing the existing adopted-session
callback. Regression first failed on missing state/policy, then full662 shared tests and Android
assembleDebug passed. New Debug app showed enabled mini-player title and it reopened the phone
player. Existing incoming casts retain their previous non-navigable behavior (asserted).

Stopped loopback server: Reload showed “Couldn’t load this page. Tap Reload to retry.” Reopened
server and Reload restored normal state. Removed only the newly created Browser test favorite;
Favorites displayed empty. Native test playback stopped and local fixture stopped.

Home/background simulation did not yield an observed transition; no such acceptance is claimed.
Mac locked again at the end. Acoustic no-overlap, real car/gate, physical devices, older OS and
page Back/Forward remain unverified. No request to unlock again is needed for completed checks.

Follow-up final gates: iOS Debug/Release26.5 builds and Release inspector pass on the mini-player fix. Workspace diff check clean. Test app terminated after the Mac relocked to release the temporary browser session. No push or upload.
