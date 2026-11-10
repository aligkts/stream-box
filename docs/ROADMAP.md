# StreamBox — Roadmap

Single branch: `main`. Work top-to-bottom. Check items when done.  
Agents: implement **only the current unchecked phase item** unless told otherwise.

## Phase 0 — Project foundation

- [x] Docs locked (PRD, ARCHITECTURE, ROADMAP, DESIGN_BRIEF, STORE)
- [x] Cursor rules in `.cursor/rules/`
- [x] CMP project bootstrapped (`com.alicious.streambox`)
- [x] Android debug APK builds (`:androidApp:assembleDebug`)
- [x] iOS shared framework links (`linkDebugFrameworkIosSimulatorArm64`)
- [ ] App verified on Android emulator / physical device
- [ ] App verified on iOS simulator
- [x] Theme tokens placeholder (dark streaming) ready for Figma handoff

## Phase 1 — Domain + storage

- [x] Domain models: Playlist, Category, Channel, SourceType
- [x] SQLDelight schema + migrations strategy
- [x] PlaylistRepository (CRUD + observe)
- [x] Favorites persistence

## Phase 2 — M3U

- [x] Ktor client setup
- [x] `M3uParser` (EXTINF, tvg-logo, group-title, URL)
- [x] Add M3U flow (URL → fetch → parse → save)
- [x] Error states: invalid URL, empty list, HTTP failure
- [x] commonTest for parser fixtures

## Phase 3 — XTREAM (live only)

- [x] XTREAM API client (auth, live categories, live streams)
- [x] Map streams to playable URLs
- [x] Add XTREAM flow (server + user + pass)
- [x] Category browsing for XTREAM playlists
- [x] No VOD/series in this phase

## Phase 4 — UI (post-Figma)

- [x] Apply Figma tokens/components to theme
- [x] Onboarding + disclaimer
- [x] Home (playlist list + empty state)
- [x] Add Source (tabs: M3U | XTREAM)
- [x] Channel list (search, group filter)
- [x] Favorites screen
- [x] EN + TR string resources

## Phase 5 — Player

- [x] `PlayerController` expect/actual
- [x] Android Media3/ExoPlayer actual
- [x] iOS AVPlayer actual
- [x] Player UI: play/pause, buffering, error retry
- [x] Rotate / fullscreen basics
- [x] Playlist delete (Home)
- [x] Player chrome: title, play/pause icons, mute, PiP button
- [x] Picture-in-Picture (Android + iOS auto/background)

## Phase 6 — Soft launch polish

- [x] Analytics events (see PRD §8) — `LoggingAnalytics` facade; swap provider later
- [x] Crash-safe error messages — `UserFacingErrors` for network/HTTP/playback
- [x] Privacy policy URL + in-app link — `docs/PRIVACY.md` + Settings → Privacy
- [ ] Store screenshots from final UI — checklist in `docs/STORE.md` (capture on device)
- [ ] Internal Test / TestFlight build — steps in `docs/STORE.md` (upload from your accounts)

## Phase 7 — Monetization (after 1–2 weeks data)

- [x] Paywall UI + Premium gate wiring (favorites) — **disabled for soft launch**
- [x] Soft-launch free flag: `AppConfig.PAYWALL_ENABLED = false`
- [ ] Add RevenueCat API keys + store products, then set `PAYWALL_ENABLED = true`
- [ ] Review analytics → confirm favorites (or categories) as gated feature

## Phase 8 — CarPlay video (iOS)

Spec: `docs/superpowers/specs/2026-10-11-carplay-video-design.md` · Plan: `docs/superpowers/plans/2026-10-11-carplay-video-8a.md`

### 8a — Car display

- [x] CarPlay scene scaffold — verified on Xcode 26.5 simulator (audio entitlement)
- [ ] Video shown on the car display — unverified: needs a video-capable vehicle profile (standalone CarPlay Simulator from Additional Tools, or a real car) and Apple's approval
- [x] Recently watched storage (schema v2)
- [x] Shared `PlaybackSession`
- [x] `CarCatalog` + Swift bridge
- [x] Car browser (Channels / Favorites / Recent) — verified on simulator; list truncation (limit 500) not exercised
- [x] Now Playing, audio fallback, error alert — verified on simulator
- [x] AirPlay button on phone player
- [ ] Docs + full regression — docs done; regression pass run on iOS sim + Android emulator, PiP not exercised
- [x] Entitlements granted 2026-10-16; StreamBox uses CarPlay Audio only (Apple does not support combining Audio and Video)
- [ ] Real-vehicle test of the car interface with the Audio entitlement (Kia Picanto: no video; Peugeot 408: video)

### 8b — iPhone as remote for the car session

- [x] With a car connected, the phone player screen becomes a remote (channel, "Playing on car", previous / play-pause / next, mute, sleep timer); PiP, rotation lock and AirPlay are hidden
- [x] "Watch on phone" switches to the normal player; a car button switches back; the choice resets when the car disconnects
- [x] Persistent "playing on car" bar on list screens (8d mini player)

### 8c — DLNA receiver + paywall activation

Spec: `docs/superpowers/specs/2026-10-11-dlna-receiver-design.md` · Plan: `docs/superpowers/plans/2026-10-11-dlna-receiver-8c.md`

- [x] Cast quota (10 free successful casts)
- [x] External (non-channel) media in `PlaybackSession`
- [x] SSDP messages + device/service descriptions
- [x] SOAP handling + renderer
- [x] HTTP router + Swift bridge
- [x] Socket transport, debug receiver row, `tools/dlna_send.py` — control path verified on simulator
- [x] Favorites are free (paywall gate removed)
- [x] SSDP discovery verified with `tools/dlna_send.py discover` (simulator, 2026-10-11)
- [x] Car Cast tab — receiver starts on the tab and stops when leaving it; cast received and played on simulator
- [x] Receiver on a real iPhone (2026-10-16): discovered on home Wi-Fi among other DLNA devices, cast from `tools/dlna_send.py` played and stopped
- [x] Car Cast tab on a real car (2026-10-16, Kia Picanto, wireless CarPlay + Personal Hotspot): discovered at the hotspot address, cast played through the car speakers, tab showed Receiving + title
- [ ] A real sender app's DLNA cast button (so far only `tools/dlna_send.py`)
- [ ] RevenueCat activation: Pro product + keys, `PAYWALL_ENABLED = true`, and a phone entry point to the paywall (nothing navigates to it now that favorites are free)

### 8d — Ideas from CarTV (opened 2026-10-16)

- [x] Mini player: phone list screens (while the car keeps playing) and the car window, tap to return to the player
- [x] Hide channels that don't respond: background check of M3U channels (Xtream opt-in, P1.7), every 6 h, offline-safe; Settings switch; "Show" on the channels screen; car lists follow the setting — verified on simulator with a real list (23 of 172 hidden)
- [x] Automatic backup streams (P1.4): after manual backups, up to 3 same-name channels in the same playlist (case/diacritics/HD-FHD-UHD-4K-SD and quality/backup bracket tags folded; regional tags like (FR)/(TR) kept apart), hidden channels, the channel itself and duplicate URLs skipped, engine recovery per candidate; covered by shared unit tests (333 shared iOS-simulator tests pass); not verified on a real failing provider or a real large playlist
- [x] Live Activity controls (P1.5): iOS 17+ play/pause and stop buttons via LiveActivityIntent, iOS 16.2-16.x display only; setPlaying unit-tested; intents, stale-card ending and UI build-verified only (Debug and Release simulator builds green); Lock Screen / Dynamic Island button taps not verified (no manual check was possible headlessly); physical iPhone not verified
- [x] Xtream channel health (P1.7): opt-in per playlist on the channels screen, one probe at a time, only while idle, cancelled when playback starts, stops at 401/403/429/509 or "max connections"-style text without marking channels; unit-tested; not verified with a real Xtream account/provider, nor on a 1-connection account when playback starts during a probe
- [x] Car mini bar seen on the simulator (real car pending)
- [x] Compact car-window tab layout (2026-10-17): all five English titles fit on one line with equal capsule heights; Channels/Favorites selected states visually verified on the reported simulator display
- [x] Phone Cast screen (iOS tab): status, free casts left, how-to and which apps work; runs the receiver while a car is connected and the screen is open — verified on simulator with a test cast
- [x] My videos (iOS): import from Files / Photos into app storage (excluded from backup), phone list with progress and delete, car window Videos tab, resume where left off — import verified on simulator
- [x] My videos played on the car display and resumed from the saved spot (simulator; real car pending)
- [x] QR code for the M3U URL (iOS camera; Android CameraX + bundled ML Kit; no Play services runtime dependency by design; not verified on a device without Play services) — iOS button verified on simulator, iOS scanning needs a real camera; Android: see the P1.8 line
- [x] My videos and QR on Android (P1.8): Files (multi-select) and Photo Picker (video only) import into `filesDir/Videos` (backup-excluded, no media permission), ExoPlayer plays them via `file://` with resume and restart-at-end; QR via CameraX + bundled ML Kit with the camera permission requested inside the scanner. The Cast tab stays iOS-only. Verified: 346 shared iOS-simulator tests pass (0 failures), `:androidApp:assembleDebug` green, iOS Debug simulator build green (Xcode 26.5); on emulator `Medium_Phone_API_36.1` 10 of 10 checks passed (import, resume, restart at end, offline playback, Activity recreation, delete, `file://` playback, stale `.part` cleanup after a process kill); QR decode verified headlessly on `Medium_Phone_API_36.1` and on the 16 KB page `Pixel_10_Pro`, and the APK is 16 KB aligned. Not verified: a physical Android device; a system image without Play services (all AVDs are Play images); `.part` cleanup after an in-process cancel or failed copy; a clip recorded with the Camera app (the test clip was pushed and media-scanned); a multi-GB file; a full disk; a live camera scan of a printed code. The final fresh-install smoke test was not re-run in this task. Final review fixes: a Photo Picker import whose name is only the media id (for example "20") is titled "Video <yyyy-MM-dd HH:mm>" from DATE_TAKEN (else DATE_ADDED, else now); the manifest marks `android.hardware.camera` as not required (aapt2 badging shows no required camera feature); the scanner shows "Camera unavailable" instead of a black screen when the camera cannot be bound and moves from denied to the camera when access is allowed in Settings; stored file names "." and ".." are rejected; channels and casts may only use http(s), and `file://` plays only files inside `filesDir/Videos` (`content://`, `asset://` and other schemes are refused). Verified after these fixes: 348 shared iOS-simulator tests pass (0 failures), `:androidApp:assembleDebug` and the iOS Debug simulator build (Xcode 26.5) are green; on `Medium_Phone_API_36.1` the scanner moved from denied to the live camera after access was granted in the background, a Photo Picker import of media id 20 was titled "Video 2026-10-18 22:34", and that video played. Not verified: the "Camera unavailable" screen (needs a device whose camera cannot be bound) and a refused `file://` channel on a device. Dependency note: bundled `barcode-scanning` pulls the Java-only client `play-services-mlkit-barcode-scanning`, as observed in the dependency tree (no model, no native code; the model loads from the APK).
- [x] My videos in the template car UI (section above Recently watched on the Recent tab; no room for a fifth tab)
- [x] Live Activity while something plays on the car (Lock Screen card verified on simulator)
- [x] Phone playback continues after leaving the player (mini player stops it); sleep timer belongs to the shared session and survives navigation — unit-tested; physical-device background lifecycle check pending
- [x] Backup stream URLs per channel: phone player ⋮ editor, up to 5 HTTP(S) URLs, local persistence, ordered fallback on player errors, explicit Retry starts with primary; bounded attempts and pause/switch races regression-tested
- [x] Phone Car mode: landscape request, large audio-only controls, previous / pause / next / mute / Stop; entry, pause and exit verified on iOS 26.5 simulator; Android compiled (device UX pending)

### 8d — Mirroring and alternative engine evaluation (2026-10-16)

Research: `docs/superpowers/specs/2026-10-16-mirroring-decoder-feasibility.md`

- [x] Evaluate screen mirroring: ReplayKit on 26.x, ScreenCaptureKit on 27+, content limits and current SDK 27 car-scene blocker documented; no capture prototype yet
- [x] Evaluate alternative decoder/player: VLCKit candidate, AVPlayer renderer coupling, dependency and integration requirements documented; no engine installed
- [x] iOS public User-Agent request fix: guarded iOS 16+ AVURLAsset option, blank/CR/LF rejection, iOS 15 default; platform tests pass (network child-request verification pending)
- [x] Manual VLC phone prototype: pinned MobileVLCKit 3.7.3 in Debug only, same session, native default/reset on car connection; HLS picture and default-player return seen on simulator; no VLC car/PiP/AirPlay claim or physical playback verification
- [x] Debug VLC format validation (owned MP4/TS/MKV/HLS) and manual car-window renderer: simulator picture, gate hide/show, native return and phone remote verified; 219 shared tests; real-vehicle validation pending; corrupt-media timeout added in the off-car follow-up below
- [x] Debug phone screen-mirroring prototype: user-started ReplayKit extension, bounded local video/app-audio transport, preview and explicit sample-buffer PiP; 7 synthetic integration cases passed, UI prepared/stopped on simulator, signed build installed on Ali iPhone; plan `docs/superpowers/plans/2026-10-17-mirroring-phone-prototype.md`
- [x] Initial iPhone system broadcast: user reported video counter increases and screen preview appears (2026-10-17); cross-app/PiP follow-up recorded below; audio sync not yet verified
- [x] Ali iPhone cross-app mirroring and Stop (user-reported 2026-10-17): another app appears live in the floating preview; Stop closes the preview and clears the iOS broadcast indicator
- [x] Debug car-window mirroring implementation (2026-10-17): separate permanently muted renderer, existing gate and active-scene checks, explicit Cast entry, DLNA demand suspension/restoration, disconnect/lock/interrupt cleanup and content-free diagnostics; 17 generated integration cases, 10 orientation/PCM checks and 10 demand assertions passed; signed update installed on Ali iPhone
- [x] Release screen mirroring packaging and Cast-tab entry (P1.2, 2026-10-19): `StreamBoxBroadcast.appex` and App Group `group.com.alicious.streambox.mirroring` in every configuration, lab (Mirror lab, floating preview) Debug-only, inspector flipped to require the extension; Cast-tab Screen mirroring section with Apple's broadcast picker (public API), `MirrorSession` (30 s arming timeout, failure releases car output, ordinary playback stops mirroring), car window behind `ParkGate`, production never plays captured audio, content-free metrics. Evidence (simulator): shared tests, `:androidApp:assembleDebug`, Swift wire/demand/status/latency checks, packaging tests, phone and orientation probes, Debug and Release simulator builds, `inspect_release_app.py` OK on Release and FAIL on Debug lab symbols; signed Release device build with development profiles succeeded and carried the App Group (distribution profiles not tested, OG1). Pipeline latency (capture callback to renderer queue only, 17 samples) p50 8.10 / p95 17.77 / max 50.12 ms; 600 s soak footprint +64 KiB (whole probe process, not the extension alone)
- [x] Sender-app guides in Cast tab (P2.7): shipped, every app flagged `verifiedOnDevice = false`; unverified app list until P1.9
- [x] Android HTTP-only data source for streams (P1.2 follow-up): local-URI HLS refusal not checked on a device
- [ ] Physical vehicle mirroring acceptance: actual car-window presentation, video gate transitions and disconnect behavior; generated receiver tests do not prove vehicle output
- [ ] P1.9 physical mirroring acceptance (OG3), not verified: real system broadcast sheet and VoiceOver activation of the picker; car-window mirroring in a real car; physical A/V offset < 150 ms (film at 240 fps, car screen vs. car speakers, using `make_av_sync_clip` flash/beep clip); the extension's own memory over 30 min on Ali iPhone against the broadcast-extension limit; lock/stop/disconnect and gate transitions in the Picanto; blocked status on device (it needs the phone renderer to accept video while the car picture is hidden); per-app sender guide verification; the metrics packet may drop about one frame per 5 s (unmeasured); Android HLS `file:///` segment refusal on a device; distribution signing (OG1)
- [ ] Remaining physical phone mirroring validation: portrait/landscape, other PiP/background/lock/cancel transitions, audio/video timing and routing, memory/latency/thermal observations; Debug car integration tracked separately
- [x] Screen mirroring experiment brief: `docs/superpowers/specs/2026-10-17-screen-mirroring-probe.md`; Debug phone implementation tracked above; physical and release gates remain
- [x] VLC engine in Release (P1.1): dynamic arm64-thinned MobileVLCKit 3.7.3 embedded with LGPL notice/license/components/source offer in About; classified auto-switch (codec/container/transport only, bounded with backups, casts native-only); PiP/AirPlay hidden while compatibility plays. Evidence: 279 shared tests, packaging and inspector checks (`tools/inspect_release_app.py` fails on Debug, passes on Release), error/logging/timeout/formats probes, Release simulator build and archive. Release simulator check: owned MKV auto-switched, notice shown, no PiP/AirPlay buttons, About license and components open. Size: Release simulator app +34.8 MB (50.2 → 85.0 MB); device thinning report 28.1 MB compressed / 72.9 MB uncompressed. Binary scan found libzvbi 0.2.35 (possible GPL-only, see G3)
- [ ] VLC Release distribution: blocked on owner gates G1–G5 (legal sign-off, source-offer commitment, component list incl. libzvbi, App Store validation, naming)
- [ ] Physical iPhone VLC checks: AirPlay audio route sync, PiP absence, thermal over 30 min, real car gate, car-window gate with compatibility playback in the Release build, PiP-in-background auto-switch suppression, auto-switch suppressed under AirPlay video. Not verified

### 8d — Off-car playback follow-up (opened 2026-10-17)

- [x] Debug VLC 20-second waiting/stall timeout: monotonic and pause-aware, terminal error, safe stop and explicit native retry; real adapter simulator probe and unit tests
- [x] Imported local videos on phone without car: native player, seek/resume, EOF restart, missing-file feedback and mini-player navigation; unit tests (UI/physical evidence tracked in follow-up)
- [x] Ali iPhone local-video check (user-reported 2026-10-17): picture, audio and duration bar normal; audio continues while locked and playback position advances on unlock
- [x] Native iOS playback intent: pause during loading survives polling; resume reports actual readiness; 2 regression tests RED→GREEN, full suite 238 passed
- [x] Real-engine simulator HTTP stall/recovery: native → VLC, VLC stall Error after ~21 s, restored delivery + native Retry, paused switches both ways and final release acknowledged; this is not physical radio-loss evidence
- [ ] Remaining off-car iPhone lifecycle verification: separate Home/background transition, network loss/recovery, audio interruptions and engine switches; physical checks still pending

### 8d — Phase 2: CarTV features (opened 2026-10-19)

- [x] P2.1 Subtitles (embedded + external, track picker on phone and car) — implemented 2026-10-19; phone verified; car window pending owner check / P1.9 (plan `2026-10-19-cartv-parity-p2-subtitles`)
  - Verified: 462 shared iOS-simulator tests passed (0 failed; 459 at the Task 8 run, plus the final-fix Koin graph and two attach tests); `:androidApp:assembleDebug`; iOS Debug and Release simulator builds (Xcode 26.5); `test_vlc_packaging` (11 OK), `test_mirror_packaging` (3 OK), `inspect_release_app` OK; the no-logging grep over the subtitle code found nothing (the only new `print` is in the dev tool `tools/make_subtitle_clip.swift` and prints language codes).
  - Verified on the iOS simulator (F520B1B3, Debug app, owned clip from `tools/make_subtitle_clip.swift`): import from Photos; the CC menu lists Off / English / Turkish / Add subtitle file…; Turkish shows `TR çğış N` through AVPlayer. Adding the cp1254 `subtitle-clip-1254.srt` shows "Subtitles added", and the overlay shows `External 3 ğş` at 0:04, checked after a forward seek only, with the embedded track hidden. After leaving, closing the mini player and reopening, "Subtitle file" is still selected and "Remove subtitle file" is offered.
  - Verified on the Android emulator (Medium_Phone_API_36.1, debug APK): import via Files; the CC menu lists Off / English / Turkish / Add subtitle file…; Turkish shows `TR çğış 1` (Media3). Adding the cp1254 `.srt` from Download shows "Subtitles added" and `External 1 ğş`. Seeking to 0:04 shows `External 3 ğş`. Remove clears the overlay, and no `.srt`/`.vtt` is left in `files/Videos`. Deleting the video works.
  - Not verified: car window subtitles and picker (needs StreamBox open on the CarPlay display; real car is P1.9); the AVPlayer 125 % text-size rule (no visible effect on the simulator; device check); the VLC SPU track path inside the app (the `--sub-text-scale=150` effect was only seen in the Task 4 simulator probe); HLS/WebVTT channel subtitles from a real provider; PGS/DVB bitmap and CEA-608 subtitles; the `.vtt` import path in the app (parser unit-tested only); on iOS, Off hiding the text, text staying after pause/resume, and seeking back with external subtitles were not checked in the app; on Android, the `.vtt` file import, Off and pause/resume were not checked in the app (Android Off was only seen in the Task 5 probe); the 16 KB Pixel_10_Pro AVD; physical iPhone and Android devices. The external overlay not appearing in system PiP or on AirPlay video is by design. The phone external overlay sits at the bottom of the player screen, not inside the letterboxed video area (Phase 4 design item).
- [x] P2.2 Jellyfin & Emby (media-server source: sign in, libraries → series → seasons → episodes, resume synced to the server) — implemented 2026-10-20; phone verified against the repo's fake server; car window pending owner check / P1.9; real servers not verified (plan `2026-10-19-cartv-parity-p2-media-servers`)
  - Verified: 549 shared iOS-simulator tests passed (0 failed); `:androidApp:assembleDebug`; iOS Debug and Release simulator builds (Xcode 26.5); `test_vlc_packaging`, `test_mirror_packaging` and `inspect_release_app` green; `python3 tools/fake_media_server.py --selftest` prints `selftest OK`. The no-logging grep over the P2.2 code found only a test-skip `println` in `KeychainSecretStoreTest` (prints an OSStatus). The fake server logs held no token or password.
  - Verified on the iOS simulator (F520B1B3, Debug app, `tools/fake_media_server.py` on 127.0.0.1:8096, owned clip from `tools/make_subtitle_clip.swift`): adding `http://127.0.0.1:8096` as `demo` shows the "isn't encrypted" warning, signs in and opens the Library; Home shows the source with a `JELLYFIN` badge. After killing and relaunching the app, the Library opens without signing in again (Keychain token reused). Shows → Fake Series → Season 1 lists E1, E2, E3 although the server returns E3, E1, E2. E2 plays from the direct stream URL; the fake logs a start and a progress report after about 10 s. Next logs a stop for E2 and plays E3; closing the mini player logs a stop for E3. Returning from the player refreshes the season list (E3's bar shows the paused position), and reopening the source lists E3 under Continue watching. With `--expire-tokens` the Library shows "Sign in again", and the password restores it with a new session. Removing the source logs a logout; a wrong user name shows "Wrong username or password." and clears the password; adding it again signs in with a new session and no request uses the old token. With `--kind emby`: the `EMBY` badge, the same episode order, and E2 plays through the `api_key` stream URL with start, progress and stop reports; removal logs a logout.
  - Verified on the Android emulator (Pixel_10_Pro AVD, API 36, debug APK, `adb reverse tcp:8096 tcp:8096`): add with the http warning and `JELLYFIN` badge; Season 1 in order E1, E2, E3; E2 plays (Media3) with start, progress and stop reports; the season list shows E2's progress after leaving the player. After force-stopping and restarting the app, the Library opens without signing in again (Keystore token reused). Removing the source logs a logout, and adding it again signs in with a new session.
  - Not verified: real Jellyfin and Emby servers (only the repo's fake was used); transcode playback (the fake answers `master.m3u8` with 404, and the fallback was not triggered in the app because direct play worked); Emby's acceptance of `api_key` and of URL-encoded `MediaBrowser` header values on a real server; Jellyfin 10.11 header handling; seek/resume start position of a partly watched server item; previous; libraries larger than one page (100 items); "Sign in again" and Emby on Android; the Medium_Phone_API_36.1 AVD (the running Pixel_10_Pro AVD was used); physical iPhone and Android devices; the car window Library tab (needs StreamBox open on the CarPlay display; owner check) and the real car (P1.9).
  - Known issue: the iOS player title is truncated (for example "E2" instead of "E2 Second"); cosmetic, Phase 4.
  - Final fix wave (2026-10-20): going back in the Library refreshes the level, so Continue watching at the root is current; a finished server item replays from the start on iOS; removing a playing source stops playback before logout; the car Library reads a fresh token for every tap and opens the player only when the item plays; a failed token write fails the sign-in without saving the source; Android Auto Backup and device transfer skip the token prefs. Unit-tested and build-verified; not re-checked in the app.
- [x] P2.3 Xtream VOD & series (opened by the owner 2026-10-19) — implemented 2026-10-20; phone verified against the repo's fake Xtream panel; car window pending owner check / P1.9; real panels not verified (plan `2026-10-20-cartv-parity-p2-xtream-vod`)
  - Verified: 612 shared iOS-simulator tests passed (0 failed); `:androidApp:assembleDebug`; iOS Debug and Release simulator builds (Xcode 26.5); `test_vlc_packaging` (11 OK), `test_mirror_packaging` (3 OK) and `inspect_release_app` OK; `python3 tools/fake_media_server.py --kind xtream --selftest` prints `selftest OK` (Jellyfin, Emby and Xtream). The no-logging grep over the 46 Kotlin/Swift/SQL files added or changed by P2.3 found nothing. The fake panel log held no user name, password, `player_api` URL or stream path.
  - Verified on the iOS simulator (F520B1B3, Debug app, `tools/fake_media_server.py --kind xtream` on 127.0.0.1:8096, owned 60 s clip `build/av-sync-clip.mp4` from `tools/make_av_sync_clip.swift`): adding `http://127.0.0.1:8096` through Add source → XTREAM imports the source with an `XTREAM` badge, and Channels lists the live fixture channel "Fake Live One". "Movies & Series" opens the Library (Movies, Series). Movies → Fake Movies → Fake Xtream Movie plays (AVPlayer); after leaving at about 10 s the movie row shows a progress bar and the Library root lists it under Continue watching. After killing and relaunching the app, Continue watching is still there, and playing it resumed (seen at 0:25 after a tap paused it; stored ≈24 s). Series → Fake Shows → Fake Xtream Series lists Season 1 and Season 2 with one `get_series_info` call; Season 1 lists S1 E1, E2, E3 although the panel returns E3, E1, E2, and opening the season made no second call. E1 plays, and Next plays E2; E2's progress shows in the season and under Continue watching. The movie labelled `.mkv` (MP4 bytes) also played. Deleting the source removes its rows from `xtream_resume` (checked in the simulator database), and adding it again shows the Library with no Continue watching.
  - Verified on the Android emulator (Pixel_10_Pro AVD, debug APK, `adb reverse tcp:8096 tcp:8096`): add through the XTREAM form; Channels lists "Fake Live One"; "Movies & Series" → Movies → Fake Movies → Fake Xtream Movie plays (Media3); after about 12 s and back the row shows progress and the root lists it under Continue watching. After force-stopping and restarting the app, Continue watching is still there and playing resumed near the saved spot (0:25 shortly after start; resume inferred from the timeline; the DB was not read). Season 1 lists E1, E2, E3 in order; E1 plays and Next plays E2.
  - Not verified: real Xtream panels and their JSON variants (only the repo's fake was used; lenient parsing is unit-tested only); large catalogs on real panels (client paging of 100 and lists over one page); a real MKV or other container needing the compatibility fallback (the fake serves the same MP4 bytes under every extension); live channel playback from the fake (the fake serves the MP4 at the `.m3u8` path: AVPlayer shows "Playback failed", compatibility mode fetched it but was still buffering; P2.3 does not change live playback); "account rejected" in the app (auth 0 is selftested in the fake and unit-tested in the app only); delete and re-add on Android; Season 2 playback; previous; the car window Library tab with Xtream sources (needs StreamBox open on the CarPlay display; owner check); physical iPhone and Android devices; the real car (P1.9).
  - Test-run notes: on the iOS simulator the player's top-bar back arrow, and Next while the video was playing, did not react to injected taps (an edge swipe went back; Next worked once playback had ended; during playback it did not react to injected taps — owner check). Not reproduced by hand; owner check on a device. Continue watching drops an item watched past its last 15 s, by the existing `resumeFrom` rule.
- [x] P2.4 Search everywhere — phone cross-playlist channel/own-video search and parked-only car-window letter grid implemented (2026-10-20). Template search is unavailable for this app category on the current iOS 26.5 target: Apple's 2026-10-13 CarPlay Developer Guide permits audio/video Search only on iOS 27+; deliberately not pushed on 26.x.
  - Verified: 656 shared iOS-simulator tests, Android debug build, iOS Debug and Release simulator builds (Xcode 26.5), 11 VLC packaging tests, 3 mirror packaging tests, and Release inspection all pass. Final independent static review found no Critical/Important issues. Added regression coverage for blocked key input, failed search recovery/retry, and redacted state descriptions.
  - iOS simulator UI: imported a loopback-only four-channel fixture; `cafe` finds `Café TV`; `sky sports` finds `SKY-SPORTS HD` and `SKY-SPORTS TWO`, with playlist name `search`. Tapping HD opens its player; Next selects TWO and becomes disabled at the end of the two-result queue. The My videos section shows both existing test clips for `clip`; `%` clears results and shows the minimum-token hint. These observations confirm navigation/queue behavior, not continuous picture/audio playback (the existing MP4-over-channel fixture triggered compatibility mode).
  - Not verified: Android emulator search UI; car-window search/gate transitions/narrow-display horizontal key scrolling; physical devices or a real car; 100k-row backfill performance (batch/resume tests use 1,200 rows); cancellation after a repository lookup has already suspended (debounce cancellation and stale-result guards are covered/reviewed). Android Studio exposed no running-device surface to UI automation, and reading its UI stalled once; no Android UI pass is claimed.
  - Matching: tokens shorter than two characters are ignored; `BBC 1` therefore also matches `BBC 2`, and `A B` has no searchable token. Search text stays in memory and is never persisted or sent to analytics. Car video results retain the existing `source=videos` play-start label; search events themselves use `surface=car` and a count bucket only.
- [x] P2.5 In-app browser — implemented for iPhone only (WKWebView, one temporary tab, explicit local favorites, compatible video selection and phone/car handoff through PlaybackSession; no car browser). Design approved by owner; Android and iPad entry hidden.
  - Verified: 662 shared iOS-simulator tests (0 failures/errors), Android debug build, final iOS Debug/Release26.5 simulator builds, 11 VLC + 3 mirror packaging tests and Release inspector; standalone Swift URL/candidate/lifetime tests (including pending-handoff invalidation) and exact extraction-script tests; owned fixture selftest (4 checks); real iOS26.5 WebKit probe (9 checks) for loopback loading, relative/deduplicated/same-origin discovery, encrypted/blob omission, dynamic insertion, ordinary file-input suppression, temporary cookie creation and fresh-store cookie/history isolation. No real provider/account was used.
  - iOS26.5 app UI follow-up (2026-10-21, after owner unlocked the Mac): all six final toolbar icons fit on screen and expose labels; saved a loopback page favorite with the exact URL shown in the confirmation, closed/reopened Browser to an empty address/disabled history, reopened the persisted favorite, and later removed it (Favorites then showed empty). Find video offered two compatible sources; Play on car was disabled without a car. Play on phone dismissed Browser and opened the generic Browser video player. A second owned colored H.264 clip (`build/subtitle-media/subtitle-clip.mov`, served by fixture `--clip`) showed picture in the native phone player. Returned to Home/mini player, reopened the running browser session from its title, and stopped playback. With the loopback server stopped, Reload showed the fixed load error; restarting the server and Reload restored the page. Test favorite removed; local fixture stopped. No real account/provider used.
  - Follow-up fix (2026-10-21): the browser mini-player title was initially disabled because only channel/local/server IDs could open a player. Added browser-origin state and a shared canOpenPlayer condition; its tap adopts the existing session through the existing resume route. New regression failed first on missing policy, then passed; full suite662/0 and Android assembleDebug passed; iOS Debug/Release builds, Release inspector and visual mini-player reopening passed.
  - Not verified: audible no-overlap, page-to-page Back/Forward behavior, background/native-interruption/disconnect timing, car handoff and ParkGate changes on car display, physical devices, real websites/DRM, older iOS including pre18.4 file-picker behavior. Simulated Home/background input did not produce a confirmed transition, and the Mac locked again at the end; no background acceptance is claimed. Shared policy/session tests and real-WebKit probes do not replace physical audio/car checks.
  - Browser videos have an explicit origin, a generic title and no cast analytics/quota callbacks; page text/URLs/results are not logged or sent to analytics. Blob/MediaSource, protected or cross-origin iframe-only videos, and streams requiring WebKit cookies/headers may not transfer. Only explicitly saved favorites persist. Native file-picker denial is iOS18.4+; older ordinary file-input UI suppression is not an adversarial sandbox.
  - Independent review found one Important lifecycle issue (a stale handoff could leave controls blocked); fixed in the shared Swift lifetime state with a failing-then-passing regression. iPhone idiom gating also added. Distribution owner gates remain unchanged; no push or upload.
- [ ] P2.6 Real-time captions (on-device)
  - [x] Approved first slice (2026-10-21): native local file-video PCM capture and on-device Speech integration; English/Turkish recognition choices when the device supports their on-device models. Phone subtitle controls offer Start/Stop; existing phone/car overlays show at most two lines. HLS, VLC/compatibility, remote progressive streams, DRM, mirroring, PiP and external AirPlay caption presentation remain outside this slice. The parent item stays open for live-stream coverage and physical acceptance.
  - Speech permission is requested only after explicit Start. No microphone, cloud fallback, additional decoder/provider request, saved audio/transcript or transcript diagnostics. Speech requires on-device support and `requiresOnDeviceRecognition=true`; unavailable models/permissions produce fixed states. Existing soft-launch Pro policy remains in effect.
  - Shared session owns subtitle exclusion and invalidation: stop/Off/other subtitle, pause/buffering, seek, retry/new item, engine switch, car connection changes and background/interruption stop recognition. Car-owned capture additionally requires ParkGate and stops when the gate closes. Late authorization and result callbacks cannot revive a canceled generation. A five-second no-PCM timeout ends startup. PCM producer uses eight preallocated slots and nonblocking locks; capture removes only its unique tap's copied audio mix.
  - Verified: shared iOS-simulator suite669/0, Android assembleDebug, Swift queue/lifetime/locale/tail-fit regressions, iOS Debug build. Owned spoken-video real-iOS AVPlayer probe8/8: PCM/nonzero energy, playback advancement, detach/closed queue/unrelated-mix protection, trailing two-line layout at narrow/car widths. Host AVPlayer also delivered176421 PCM frames with >7s progress and clean detach. Generated fixture uses local macOS speech synthesis; no account/provider.
  - Independent final review found one Important display issue: leading-line clipping hid newest speech. Fixed with renderer-measured trailing text and RED→GREEN regressions; full suite669/0. Minor deferred: opening ParkGate while the caption dialog is already open can leave Start disabled until another event or reopening the dialog.
  - Not verified: actual physical on-device Speech recognition, permission/model behavior end to end, audible continuity, physical car/gate transitions, framework-internal memory release. Simulator phone accessibility stopped exposing its content after the system Photos picker; app menu acceptance is not claimed. Pure Swift generation tests do not establish Speech-service integration. iOS Release build and Release packaging inspector also passed after the display fix. No push/upload.
- [x] P2.8 Playlist conveniences — implemented 2026-10-21; simulator UI acceptance remains unverified.
  - Add Source → M3U now offers “Paste playlist link”. Clipboard text is read only inside that explicit gesture. A single bounded HTTP(S) .m3u/.m3u8 or explicit M3U export link fills the existing form; Import remains a separate action. Rejected paste keeps the typed URL and uses a fixed error. No clipboard data is logged or placed in navigation arguments; the form's diagnostic description remains redacted.
  - Settings → Data: “Refresh playlists on app open”, default off, persisted locally. Applies once per phone app process, after onboarding and playback idle; no refresh on tab/foreground changes. Disabling it while waiting cancels the pending fetch. Home shows waiting/progress and dismissible fixed success/failure states.
  - Automatic/manual refresh share one singleton mutex. A late M3U/XTREAM response updates only an existing source in one SQLite transaction, preserving favorites; deleting during fetch cannot resurrect the source. Failed content commits roll back metadata/channels. Importers propagate cancellation; startup has a cooperative30s timeout (synchronous parse/DB work is not a strict wall-clock deadline). Media servers remain excluded. Existing hidden-channel full-list header was already shipped.
  - Verified: shared/native suite686/0, Android assembleDebug, iOS Debug. New tests cover URL rejection/query preservation, form-only Paste/no network, preference persistence, disabled/onboarding/once-only/idle/disable-while-waiting, timeout/cancellation, single-flight, deletion during fetch/commit, favorite preservation and SQLite rollback. An initial Native runner “Index120 out of bounds for length2” disappeared on focused and then full standalone rerun; no product failure is inferred or concealed.
  - Independent final review: no Critical/Important/Minor findings. UI/clipboard permission prompts are unverified: Android emulator was not exposed in Studio's running-device panel; iOS displayed Home but phone AX content was empty and coordinate input did not navigate despite unlock/rebind/raise attempts. Physical lifecycle/CarPlay and large-provider parsing performance remain unverified. iOS Release build and Release packaging inspector passed. No push/upload.

### 8d — Phase 3: release preparation (opened 2026-11-10)

- [x] P3.4 Remove Debug test scaffolding — removed the Debug-only open-on-Cast-tab block (25a523e), the receiver address on the Cast tab (4ac8f9c, with the `DlnaReceiver.baseURL` property it needed) and the `dlnaDiagnostic` file trail in `SsdpSocket`. Verified: iOS Debug and Release simulator builds (Xcode 26.5). The car Cast tab now opens on the first tab like Release builds; receiver start is unchanged (it starts when the Cast tab is selected).
- [x] P3.2 Car setup on the phone — implemented 2026-11-10 (spec `2026-11-10-car-setup-onboarding-design`, plan `2026-11-10-cartv-parity-p3-car-setup`). iPhone-only "Car setup" screen (watch on the car screen, Cast, Mirror, My videos; Location and Local network rows), shown once automatically after onboarding (also once for existing installs) when playback is idle, and from Settings → Car setup. The car side no longer asks for either permission: without Location the car window says "Open StreamBox on your iPhone → Car setup to allow Location"; the car Cast tabs (car window and CarPlay template) start the receiver only after local network access was asked on the phone (Car setup, the phone Cast screen, or an earlier receiver run, detected by the saved DLNA device id).
  - Verified: 710 shared iOS-simulator tests (0 failures; run directly from the test binary because Gradle intermittently fails to parse a SQLite stack trace printed by an existing P2.8 test), `:androidApp:assembleDebug`, iOS Debug and Release simulator builds (Xcode 26.5), 11 VideoLAN + 3 mirror packaging tests, Release inspector OK. iOS 26.5 simulator (iPhone 17 Pro): existing-user install opened Car setup automatically; Location Allow showed the system prompt and the row turned "✓ Allowed"; Local network Allow saved the flag, the row turned "Asked" and no receiver socket was open afterwards; one tap on Done returned to Home without the screen reopening (final-review fix: the automatic open is consumed in memory before navigating) and saved the shown flag; a relaunch went straight to Home; Settings → Car setup reopened it; with Location revoked the row showed "Open Settings".
  - Not verified: fresh-install path through onboarding + first playlist (simulator taps on the Compose onboarding pager did not register; the existing-user path was driven by setting the onboarding flag), the "Open Settings" button itself, the Android emulator (the entry is hidden by construction: no iOS hooks), the car window and CarPlay template messages (no CarPlay display in this simulator), the real local network prompt timing on a device, and the real car.

## Deferred (do not start unless opened)

- Localization pass (decided 2026-10-11): new work is written in English only; Turkish and any other languages are added in one pass at the end. Existing TR strings stay as they are until then.

- EPG / XMLTV
- [x] XTREAM VOD & Series — opened by the owner on 2026-10-19 as CarTV-parity item P2.3 (see Phase 8d / master plan); implemented 2026-10-20 (P2.3 above)
- Multi-device sync
- Parental PIN
- Cloud backup
- iOS Firebase Analytics / Crashlytics (Android wired; needs GoogleService-Info.plist)

## Current focus

**Phase 8d — ideas from CarTV** (8a car tests continue). Soft-launch items in Phase 6–7 stay open in parallel.
