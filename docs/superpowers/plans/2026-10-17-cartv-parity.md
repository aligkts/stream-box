# CarTV Parity Master Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking. This is a master plan: every phase below gets its own detailed plan (`docs/superpowers/plans/2026-10-17-cartv-parity-pN-<name>.md`) written right before that phase starts, because each phase is an independent subsystem.

**Goal:** First finish every half-built feature, then give StreamBox every feature CarTV ships (app + cartv.app/tr, reviewed 2026-10-16), so nothing CarTV offers is missing.

**Architecture:** Keep the existing shape: shared Kotlin `PlaybackSession` owns playback for phone, car window and template UI; iOS-only capabilities are reached through small hook objects (`CastReceiverControl`, `LocalVideoImport`, `QrCodeScanner` pattern); car video stays behind `ParkGate`. New media sources (Jellyfin/Emby, Xtream VOD) come in as new playlist source types feeding the same catalog, and new engines (VLC) sit behind `SwitchingStreamPlayer`.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, SQLDelight, Ktor, Koin; Swift/SwiftUI, AVFoundation, ReplayKit/ScreenCaptureKit, ActivityKit + App Intents, MobileVLCKit 3.7.3 (pinned), RevenueCat.

**Spec:** CarTV feature inventory in this conversation (app screens: Discover/Browser/Cast to Screen/Cast from an app/Settings/Pro; site: M3U+QR, mirroring, 35+ sender apps, Jellyfin & Emby, MKV/HEVC/DTS + subtitles, car mode, own videos, mini player, privacy, Live Activity, Pro tiers, partner program, 21 languages); state of the code in `docs/ROADMAP.md` Phase 8d and `docs/superpowers/specs/2026-10-16-mirroring-decoder-feasibility.md`.

## Global Constraints

- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video only while `ParkGate.videoAllowed` is true; every new car renderer (VLC, mirroring, browser) uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`) until P1.6 removes the SDK 27 focus crash.
- New strings English only; the language pass is P3.6.
- Store copy and App Review notes never promise viewing while driving and never claim Apple approved the car window.
- AGENTS.md: EPG, VOD/series, backend and cloud sync stay closed unless ROADMAP opens them. Phases P2.3 (Xtream VOD/series) and anything needing a server must open a ROADMAP item first.

## Review Focus

- Two engines or two renderers alive at once (VLC + AVPlayer, mirroring + channel) produce double audio; every switch must stop the old one first (existing `SwitchingStreamPlayer` stop barrier).
- Car moves while VLC, mirroring or browser video is on the car screen: picture must disappear within the same 1 s gate tick.
- Phone offline / server unreachable during health checks, Jellyfin login or Pro purchase restore: nothing is deleted or hidden, errors are explained.
- Credentials (Xtream, Jellyfin, Emby, browser logins) only in the Keychain-backed store, never in logs, analytics or crash reports.
- Purchases: Pro bought on one device restores on another; refunds/expired subscriptions remove Pro without losing data.

---

## Phase 0 — One worker in the repository

The repository currently has a second session's uncommitted mirroring work (`MirrorReceiver.swift`, `MirrorRenderer.swift`, `tools/mirroring_*`, `2026-10-17-mirroring-car-follow-up.md`).

- [x] Owner stops the other session or tells it to commit; then `git status` must be clean before P1 starts. (Codex closed 2026-10-17; tree clean.)
- [x] If the work is left uncommitted, decide: commit as-is under its own plan, or hand it to P1.2. (Verified, last change finished, committed as 9de3114; physical acceptance stays in P1.2/P1.9.)

## Phase 1 — Finish what is half built

Each item ends Release-ready (not Debug-only) or is explicitly marked as staying Debug with a reason.

| # | Item | Today | Done when | Detailed plan |
|---|------|-------|-----------|---------------|
| P1.1 | VLC engine in Release | Debug-only, manual switch, MobileVLCKit 3.7.3 pinned, auto-switch on native error exists in `PlaybackSession` | Release links VLC; Auto policy: native first, VLC on classified codec/container/transport errors only; PiP + AirPlay behaviour defined (VLC: no PiP, AirPlay audio route only, UI hides the buttons); LGPL notice + relink/source offer in About; app size measured | `p1-vlc-release` — **implemented; distribution gated (G1–G5)** |
| P1.2 | Mirroring to the car window | Release packaging, Cast-tab start, gated car view, metrics done (simulator); physical acceptance in P1.9 | Release: user starts broadcast from the Cast tab, car window shows it behind `ParkGate`, audio in sync (<150 ms measured), stop/lock/disconnect clean, memory under extension limit for 30 min; FairPlay content explained in UI | `p1-mirroring-car` (adopt the existing follow-up plan) |
| P1.3 | Pro purchase | RevenueCat not wired, paywall unreachable, cast quota inert | RevenueCat SDK with keys from owner; products: lifetime (one-time), plus yearly and weekly subscriptions (CarTV parity, see P3.5); paywall reachable from Settings, Cast tab quota, Car mode, mirroring; restore; offer-code redemption | `p1-pro` — **blocked on owner:** App Store Connect products + RevenueCat project/API keys |
| P1.4 | Automatic backup streams | Only manual per-channel backup URLs | On failure, after manual backups, try other channels in the same playlist with the same normalized name (case/diacritics/“HD/FHD/SD” suffix folded), bounded to 3, never across playlists; health-check skips nothing new | `p1-auto-backups` — **implemented 2026-10-18; unit-tested, builds green; not verified on a real failing provider** |
| P1.5 | Live Activity controls | Display only | iOS 17+: play/pause and stop buttons via `LiveActivityIntent` calling `PlaybackSession`; iOS 16.2–16.x keeps display-only | `p1-live-activity-controls` — **implemented 2026-10-18; setPlaying unit-tested; intents and UI build-verified only; button taps on Lock Screen/Dynamic Island and physical iPhone not verified** |
| P1.6 | iOS 27 SDK car-window crash | Avoided by building with Xcode 26.5 | Car window survives `UIFocusMovementAction` when linked against SDK 27 (approach to evaluate in order: give the scene a focus-capable root that answers `preferredFocusEnvironments`; switch to ScreenCaptureKit-era APIs; last resort documented) — verified on the simulator by forcing a focus move | `p1-sdk27-focus` |

**P1.6 decision (owner, 2026-10-17):** no public fix exists. UIKit 26.5 (`-[_UIFocusBehavior_CarPlay requiresLegacyScreenBasedWindowLookup]`, decided by an Apple-internal preference) forces screen-based focus lookup for the CarPlay idiom, and `_screenBasedFocusUnsupported` throws when the app links SDK ≥ 27. Rejected: swizzling the private UIScreen method (App Review risk) and faking the linked SDK version (circumvents Apple's SDK requirement). Kept: build with the iOS 26 SDK; revisit before Apple requires the iOS 27 SDK for uploads (expected spring 2027). P1.2 therefore stays on ReplayKit.
| P1.7 | Xtream channel health | Skipped on purpose (connection limits) | Opt-in per Xtream playlist, 1 connection at a time, only when nothing is playing, stops at first “max connections” response | `p1-xtream-health` — **implemented 2026-10-18; unit-tested, builds green; real Xtream account not verified** |
| P1.8 | Android parity for phone features | Android lacks My videos, QR, Cast tab | My videos (SAF picker, copy to app storage, ExoPlayer seek/resume) and QR (CameraX + ML Kit, Play-services-free fallback) on Android; Cast tab stays iOS-only (no car target on Android) | `p1-android-parity` — **implemented 2026-10-18; 346 shared tests, Android assemble and iOS build green; 10/10 emulator checks on Medium_Phone_API_36.1, QR decode headless on Medium_Phone and 16 KB Pixel_10_Pro; physical Android device, non-Play-services image, in-process cancel .part cleanup and a Camera-app clip not verified; Photo Picker titles use the media id (known issue, final wave)** |
| P1.9 | Real-world verification | Many simulator-only checks | One consolidated device/car test list run in the Picanto and recorded in ROADMAP (park gate, mini bar, Videos, Live Activity, QR camera, real DLNA sender app, mirroring, VLC formats) | no plan; checklist generated on request |

## Phase 2 — CarTV features StreamBox does not have yet

| # | Feature (CarTV wording) | Plan of record | Detailed plan |
|---|------|------|------|
| P2.1 | Embedded and external subtitles | Track picker on phone player and car window; AVPlayer legible tracks + VLC SPU tracks; external `.srt/.vtt` next to imported videos or picked from Files; size/position readable on the car screen | `p2-subtitles` — **implemented 2026-10-19; phone verified, car window pending owner check / P1.9; 462 shared tests, Android assemble, iOS Debug/Release, packaging and inspection green; embedded TR track, add cp1254 .srt, overlay cue after a forward seek, reopen restore (iOS simulator) and add/seek/remove (Android Medium_Phone_API_36.1) verified in the app; not verified: iOS Off, pause/resume and seek-back with external subtitles, Android `.vtt` file, Off and pause/resume, car window subtitles and picker, AVPlayer 125 % size, in-app VLC SPU, provider HLS/WebVTT, bitmap/CEA-608 subtitles, Pixel_10_Pro and physical devices not verified** |
| P2.2 | Jellyfin & Emby | New source type `MEDIA_SERVER`: login (server URL, user, password → access token in Keychain), libraries → series → seasons → episodes, ordered episodes, resume position synced to the server, direct play with transcode fallback URL | `p2-media-servers` — **implemented 2026-10-20; phone verified against the repo's fake server, car window pending owner check / P1.9; 549 shared tests, Android assemble, iOS Debug/Release, packaging and inspection green; add with http warning, Keychain/Keystore token kept across app restart, ordered episodes, direct play with start/progress/stop reports, library refresh after playback, Continue watching, sign in again (iOS), remove with logout and fresh re-add verified on the iOS simulator (Jellyfin and Emby fake) and the Android emulator (Jellyfin fake); not verified: real Jellyfin/Emby servers, transcode playback (fake returns 404), Emby `api_key` and URL-encoded headers on a real server, Jellyfin 10.11 header handling, car window Library tab, physical devices and the real car** |
| P2.3 | Xtream VOD & series | Opens the deferred ROADMAP item; same browse model as P2.2 using `get_vod_streams`/`get_series_info` | `p2-xtream-vod` — **implemented 2026-10-20; phone verified against the repo's fake Xtream panel, car window pending owner check / P1.9; 612 shared tests, Android assemble, iOS Debug/Release, packaging and inspection green; add via the XTREAM form with the live fixture channel, Movies & Series → categories → movies, local resume with Continue watching kept across an app restart, ordered episodes (E1, E2, E3 from an out-of-order reply) with Next, delete clears resume rows verified on the iOS simulator and (except delete) the Android emulator; not verified: real Xtream panels and their JSON variants, large catalogs on real panels, real MKV/compatibility fallback, car window Library tab, physical devices and the real car** |
| P2.4 | Search everywhere | Car window search (on-screen letter grid, parked only), template UI search via `CPSearchTemplate`, cross-playlist search on phone | `p2-search` — implemented 2026-10-20; iOS 26.5 template search unavailable (audio/video requires iOS 27+); car/Android UI acceptance pending, see ROADMAP |
| P2.5 | In-app browser | Phone-only `WKWebView` with favorites; video found in the page can be sent to the car through the existing session (parked gate applies); nothing typed is stored except favorites; no browser on the car screen | `p2-browser` — implemented; iPhone temporary browser/favorites/native handoff, real-WebKit subsystem checks passed; phone UI acceptance observed2026-10-21; acoustic/background/car acceptance pending, see ROADMAP |
| P2.6 | Real-time subtitles (partial native local-file slice implemented 2026-10-21; HLS/VLC and physical acceptance pending) | On-device speech recognition (`SFSpeechRecognizer`, on-device only) of the playing audio, shown as captions on the car screen; Pro feature like CarTV | `p2-live-captions` |
| P2.7 | Sender-app guides | Guides shipped, all unverified until P1.9 | folded into P1.2 |
| P2.8 | Playlist conveniences (implemented 2026-10-21; UI/physical acceptance pending) | Paste-detect M3U link on the clipboard, “refresh on open” option, show full list from a hidden-channels header (done) | `p2-playlist-ux` |

## Phase 3 — Product, business and reach

| # | Item | Notes |
|---|------|-------|
| P3.1 | Car mode as Pro | Gate decided with P1.3 pricing |
| P3.2 | Onboarding for car features (done 2026-11-10: iPhone Car setup screen; car side no longer prompts) | First run explains car, cast, mirroring, videos; location + local network permission prompts asked in context |
| P3.3 | App Store presence | Screenshots, “passengers only / parked” copy, review notes; privacy labels for location, camera, local network |
| P3.4 | Remove Debug test scaffolding (done 2026-11-10) | Open-on-Cast-tab (25a523e), address row (4ac8f9c), `dlnaDiagnostic` |
| P3.5 | Pricing parity | Weekly (with intro week), yearly, lifetime; offer codes; partner/affiliate codes via App Store offer codes — owner decides prices |
| P3.6 | Languages | Turkish complete first, then the CarTV set of 21 languages via string catalogs |

## Order and gates

1. P0 must be green before anything touches playback or car files.
2. P1.6 early: it decides whether later work can use the iOS 27 SDK (ScreenCaptureKit for P1.2).
3. P1.1 before P2.1 (subtitles need the engine boundary) and before P2.2 (server streams hit codec gaps).
4. P1.3 needs owner input; it can start any time the keys arrive and does not block other items.
5. Every phase ends with: shared tests green, Android assemble green, Xcode 26.5 simulator build green, ROADMAP updated with exactly what was and was not verified.

## Self-review

- Coverage: every CarTV item from the inventory maps to a row (mirroring P1.2, sender apps P2.7, Jellyfin/Emby P2.2, formats/subtitles P1.1+P2.1, car mode done + P3.1, own videos done, mini player done, privacy (no account) already true, Live Activity P1.5, Pro tiers P1.3/P3.5, partner program P3.5, 21 languages P3.6, browser P2.5, real-time subtitles P2.6, QR done, hidden channels done).
- Not copied on purpose: none; the browser is phone-only and car video keeps the park gate, which is a safety condition, not a missing feature.
