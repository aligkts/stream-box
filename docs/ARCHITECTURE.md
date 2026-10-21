# StreamBox — Architecture

## Stack

| Layer | Choice |
|-------|--------|
| UI | Compose Multiplatform (shared) |
| DI | Koin |
| Async | Coroutines + Flow |
| Network | Ktor Client |
| Local DB | SQLDelight (`StreamBoxDatabase`, see `docs/MIGRATIONS.md`) |
| Settings | Multiplatform Settings or DataStore-like via SQLDelight |
| Player | Android Media3/ExoPlayer · iOS AVPlayer (`expect`/`actual`) |
| Payments | Soft-launch free; Paywall UI ready; `PAYWALL_ENABLED` gate; RevenueCat keys later |
| Analytics | Facade + Logging + Firebase Analytics (Android when `google-services.json` present) |
| Crash | Firebase Crashlytics (Android when configured) |
| CarPlay | Swift templates in `iosApp/iosApp/CarPlay` over shared Kotlin (`CarCatalog`, `PlaybackSession`); iOS 26.4+ |

**Package:** `com.alicious.streambox`  
**No backend.** All data is on-device.

## Module layout (target)

```
stream-box/
├── androidApp/          # Android entry (applicationId com.alicious.streambox)
├── shared/              # shared UI + domain/data (Compose Multiplatform)
│   └── src/
│       ├── commonMain/
│       ├── androidMain/
│       └── iosMain/
├── iosApp/              # Xcode entry
├── docs/
└── .cursor/rules/
```

Prefer starting with the official KMP wizard / KMP-App-Template structure:

```
androidApp/   # Android application entry (com.alicious.streambox)
shared/       # KMP shared UI + logic (Compose)
iosApp/       # Xcode entry
docs/
.cursor/rules/
```

Do not fight this layout on day one. Split modules later only if needed.

## Package structure (commonMain)

```
com.alicious.streambox/
├── di/
├── domain/
│   ├── model/           # Playlist, Channel, Category, SourceType
│   ├── repository/
│   └── usecase/
├── data/
│   ├── m3u/             # M3uParser
│   ├── xtream/          # XtreamApi + DTOs
│   ├── local/           # SQLDelight DAOs
│   └── repository/      # implementations
├── player/              # PlayerController expect/actual
├── presentation/
│   ├── navigation/
│   ├── theme/
│   ├── components/
│   └── screens/
│       ├── onboarding/
│       ├── home/
│       ├── addsource/
│       ├── channels/
│       ├── player/
│       └── favorites/
└── util/
```

## Domain models (minimal)

```kotlin
enum class SourceType { M3U, XTREAM }

data class Playlist(
    val id: String,
    val name: String,
    val sourceType: SourceType,
    // M3U: url (+ optional userAgent)
    // XTREAM: serverUrl, username, password (store encrypted-at-rest if feasible; at least not in logs)
)

data class Category(
    val id: String,
    val playlistId: String,
    val name: String,
)

data class Channel(
    val id: String,
    val playlistId: String,
    val categoryId: String?,
    val name: String,
    val streamUrl: String,
    val logoUrl: String?,
    val isFavorite: Boolean,
)
```

## Data flows

### M3U
1. GET playlist URL (Ktor)
2. Parse `#EXTINF` lines → channels (+ `group-title` → categories)
3. Persist playlist + channels in SQLDelight
4. UI observes Flow from repository

### XTREAM
1. `player_api.php?username=&password=` auth / server info
2. Live categories + live streams endpoints
3. Map to `Category` / `Channel` (build playable URL per XTREAM convention)
4. Persist + observe

### Playback
1. UI requests `PlayerController.play(url)`
2. Platform actual uses ExoPlayer / AVPlayer
3. Emit buffering / playing / error states to UI

### Shared playback session

`PlaybackSession` (commonMain, Koin singleton) owns the only `StreamPlayer` in the process, plus the
current channel and the next/previous queue. The phone `PlayerViewModel` and the CarPlay scene both
drive it. Playback continues after the phone player screen closes, with or without a car; the mini
player exposes Stop. The session owns the sleep timer too, so navigating away does not cancel it.
This preserves an in-process session, not a guarantee that Android keeps the process alive in the
background (no foreground playback service is added here). The player is created on first use and re-created after `stop()`. Play analytics are emitted here with
a `surface` parameter (`phone` | `car`). A channel is recorded in `recent_channel` when it reaches
`Playing`.

### Backup streams and phone Car mode (Phase 8d)

`BackupStreams` stores up to five user-supplied HTTP(S) URLs per channel in existing `app_setting`
values (`channel_backup_urls:<channelId>`). The phone player’s overflow button opens the editor.
Empty text clears the list; invalid input leaves stored values intact. Nothing is logged. The main
playlist URL remains unchanged; saving applies on the next Play or Retry. On a native player Error,
`PlaybackSession` tries each distinct backup once, keeping channel ID, metadata, queue, user agent
and mute. When exhausted it exposes the error. Retry starts again with the primary. This reacts to
reported errors, not to an arbitrary buffering timeout.

After the manual list, `AutoBackupCandidates` appends up to 3 automatic candidates: other channels in
the same playlist with the same normalized name. Case, diacritics and trailing HD/FHD/UHD/4K/SD are
folded; a trailing (..) or [..] group is folded only when it is a quality or backup tag (HD, FHD, UHD,
4K, SD, HEVC, H265, backup, yedek, alt, or a resolution like 1080p), so regional variants such as
(FR) and (TR) stay apart. It skips the channel itself, hidden (failed health check) channels and URLs
already in the list. They are ordinary candidates for `nextRecoveryStep`, so the engine-switch policy
runs per candidate.

The automatic candidates are looked up after the media is loaded. An error that has run out of
candidates while that same-name lookup is still running is held and shown as Buffering; when the
lookup finishes, playback advances to the first appended candidate, or the error is shown if none was
added.

URLs are never logged or sent to analytics. A switch request invalidates old candidates before
repository suspension; pause and the sleep timer suppress automatic fallback.

The phone player’s Car mode is a Compose audio control screen with large buttons and a landscape
request. It attaches no video surface, disables phone PiP, and restores the prior orientation lock
when leaving. It shares the same session; the car display retains its existing parked-video gate.
Orientation requests target the active phone scene, not the CarPlay scene.

### iOS VLC compatibility engine (2026-10-17, Release since P1.1)

AVPlayer requests now use `AVURLAssetHTTPUserAgentKey` through `createStreamAsset` on iOS 16+.
Blank values and CR/LF injection are omitted; iOS 15 keeps the system default because the public
option is unavailable. The platform tests verify option selection, availability guarding and local/
remote asset construction; actual HLS child-request headers have not been captured in a network test.

`SwitchingStreamPlayer` wraps the native backend and an optional compatibility factory. Swift installs
`VLCBackend` (MobileVLCKit) in every configuration, Release included, since P1.1; the Kotlin
`IosCompatibilityPlayer` relays commands, status and a native UIView. The phone surface follows
renderer revisions and detaches stale native PiP controllers. The manual “Try compatibility mode” /
“Use default player” action is limited to channels and is available on the phone without a car and
in the custom car window. Automatic recovery (`nextRecoveryStep`) switches to the compatibility
engine once per candidate only for classified codec/container/transport errors (not casts, not while
AirPlay video is active), then tries the next backup, else shows the error. While compatibility plays,
the phone player hides PiP and AirPlay and shows the compatibility notice; About shows the LGPL
notice, license text, component list and source offer. UI text says “compatibility mode”, never “VLC”. Next/new media, Retry and either car connection transition
restore native playback. `StreamPlayer.renderRevision` propagates through `PlaybackSession` and
`CarNowPlaying`, so a renderer change is visible even when playback remains Buffering. Car snapshots
read existing engine state without creating a player; the phone observer also does not allocate a
replacement after Stop.

The car window mounts the compatibility UIView in its safe area only while the existing video gate
allows it, and detaches it when blocked or leaving the player. While car VLC is active the phone is
always a remote, including after a previous Watch on phone choice: a UIView cannot belong to two
screens. Disconnect requests native playback behind the asynchronous stop barrier. Compatibility
PiP and AirPlay controls remain hidden.

Player stop is acknowledged asynchronously (`releaseWhenStopped`); a replacement waits for it and
only the newest pending media request starts. PlaybackSession also holds a stop barrier across Stop
and a later Play, preventing a replacement session from racing VLC teardown. The relay reapplies
mute when playback becomes ready and preserves pause intent against late native state notifications.

The official MobileVLCKit 3.7.3 archive is pinned by SHA-256 in `tools/setup_vlc.sh`, extracted
into ignored `iosApp/Vendor`, and linked/embedded in every configuration via `tools/embed_vlc.sh`
(unmodified dynamic framework, thinned to the build's `ARCHS`, with the LGPL text, notice and
component list under `ThirdParty/`; see docs/STORE.md "VLC in Release (P1.1)"). The Release build
plays through VLC on classified errors or on the manual choice. `tools/test_vlc_packaging.py` verifies the phase in
disposable bundles, and `tools/inspect_release_app.py <StreamBox.app>` checks a built Release app
(thinned framework, `@rpath` link, bundled notices, broadcast extension and App Group present, no Debug lab symbols, Live Activity present).
Distribution stays blocked on the owner gates in docs/STORE.md; performance and physical vehicle
validation are still open. `tools/run_vlc_format_probe.sh` separately validates
owned MP4/H264/AAC, MPEG-TS/H264/AAC, MKV/MPEG4/MP3 and HLS over loopback: video/time progression,
pause/resume and asynchronous Stop passed. This library probe does not imply all provider streams
work. The adapter uses a 20-second `CompatibilityWatchdog` with a monotonic clock for
startup/rebuffer waiting. It also tracks a media clock once it has demonstrably advanced, detecting
stalls even if libVLC still reports Playing; unknown clocks alone do not count as stalled. Explicit
pause suspends the budget and resume starts a fresh one. A timeout stops VLC asynchronously and
latches Error through late callbacks/stop acknowledgement. Manual compatibility errors do not enter
the session's native backup-URL fallback; explicit Retry returns to the primary/native engine.
`PROBE_KIND=timeout tools/run_vlc_format_probe.sh` runs the actual adapter/relay, proving timeout,
long pause, resume budget, fresh-backend recovery and release on the simulator. Automatic engine
fallback is limited to the classified errors above.

The native iOS player keeps explicit playback intent separately from AVPlayer readiness. Polling an
unready item preserves an explicit Paused state; Play reads the current native status rather than
optimistically claiming Playing. Native asset failures still take precedence over pause intent.
`NativePauseTest` exercises the actual native backend with a controlled coroutine scope.
`PROBE_KIND=network PROBE_TIMEOUT=300 tools/run_vlc_format_probe.sh` uses real native/VLC engines
and an owned paced HLS fixture, interrupts HTTP body delivery during VLC playback, then restores it
and retries with native playback. It also checks paused switches and final release. This verifies a
loopback HTTP stall, not physical radio loss or calls; mute checks retain intent, not acoustic output.
Runner termination failures fail the result and always unblock/close the fixture server.

### Car window (2026-10-16)

With both CarPlay entitlements (audio + video), iOS connects a plain `UIWindowScene` to the car
display under the role `UIWindowSceneSessionRoleCarPlay`. That role is not in the public SDK and
Apple has said combining the two entitlements is not supported; the product owner accepted that
risk. StreamBox draws its own SwiftUI interface there (`iosApp/iosApp/CarWindow`): tabs, a logo
grid, and a full-screen player bound to the shared session's AVPlayer.

Video in the car window is gated by `ParkGate` (iosMain, unit-tested), fed by `CarGate`: location
speed (When In Use permission) plus the car's interface limits. One reading above 3 m/s hides video
at once; three consecutive slow readings within 15 s are needed to show it; no permission or stale
data means no video. Audio and controls keep working.

If iOS stops offering the window role, the template scene (`CarPlaySceneDelegate`) is still declared
and takes over.

### Screen mirroring (Release) and lab (P1.2, 2026-10-19)

Production (all configurations): the Cast tab embeds Apple's `RPSystemBroadcastPickerView`
(public API, `showsMicrophoneButton = false`) selecting `StreamBoxBroadcast.appex`; a simultaneous tap
recognizer calls `MirrorSession.prepareForCar()`. Mirroring needs a connected car window. The extension
and App Group `group.com.alicious.streambox.mirroring` are embedded in every configuration (a missing built
extension fails the build) and `tools/inspect_release_app.py` now requires them in Release. `MirrorSession`
arms `MirrorReceiver` and releases ownership after 30 s without an authenticated broadcast; a failed start
releases car output; starting ordinary playback stops mirroring. `MirrorStatus` maps receiver state to the
phone/car status (unavailable, idle, waiting, noPicture with the protected-video hint, mirroring, blocked
while the park gate hides the car picture, paused, failed). Ordinary playback stops mirroring only on an
idle → non-idle playback transition, not on every playback snapshot. Car video uses the same `ParkGate` and active-scene checks as other renderers and is cleared
synchronously. Production never plays captured audio: the mirrored app's own sound uses the normal
(CarPlay) route and the car renderer is permanently muted.

Metrics (`MirrorMetrics`) hold numbers only. The latency is pipeline latency from the capture callback to
the renderer queue; it is not acoustic A/V sync. Acoustic offset is measured physically with the generated
flash/beep clip (P1.9). The lab (Mirror lab sheet, floating preview/PiP, audio toggle) stays Debug-only.
The sections below describe the lab prototype and the shared transport.

### Phone mirroring lab and transport (Debug prototype, 2026-10-17)

The Debug-only Mirror lab sheet prepares a phone preview and exposes Apple's
`RPSystemBroadcastPickerView`, selecting `com.alicious.streambox.Broadcast`. The user starts the
broadcast in system UI. Normal PlaybackSession is stopped before preparing. Connecting CarPlay stops an existing phone-only experiment; the Debug car Cast screen now has an explicit Screen mirroring entry. Selecting it yields normal playback, suspends DLNA transport while retaining current screen requests, and asks the user to prepare/start the broadcast on the phone. Back/Stop reconciles DLNA against screens that are still open.

The small ReplayKit upload extension contains no Kotlin framework. `MirrorWire.swift` is shared
with the host: bounded JSON header (4 KiB) and binary payload (1 MiB) with incremental framing.
An App Group (`group.com.alicious.streambox.mirroring`) stores only a refreshed loopback port/session
UUID descriptor, written atomically with owner-only permissions. Captured samples are never stored.
The host binds IPv4 loopback explicitly; a hello and every packet require the current random token.
The extension sends at most one sample until ACK, dropping new samples under backpressure. Ordinary
media ACK waiting has no timeout during host suspension; startup and final shutdown are bounded.

Video is oriented upright, JPEG-compressed to at most 640 pixels per dimension, and limited to
8 fps by presentation timestamps and wall clock. App audio is converted to Float32 interleaved PCM,
up to two channels/48 kHz/8192 frames. Microphone samples are ignored. The host validates dimensions
before JPEG decoding, audio byte counts and timestamp discontinuities. A shared
AVSampleBufferRenderSynchronizer drives video/audio renderers with a small bounded lead; audio
starts muted for every new session and requires an explicit opt-in. No measured physical A/V sync
or audio-route guarantee is inferred from this clock setup.

Pause, disconnect, stop and a one-second video gap flush image/audio. Backgrounding without floating
preview clears output and drops incoming samples; foregrounding re-anchors timing and discards the
pending old media sample. The explicit sample-buffer PiP button can provide visible preview while
using another app; it never auto-starts. PiP startup failure runs the same background-clear path.
The owner confirmed a real iPhone system-started broadcast, live other-app PiP and explicit Stop on 2026-10-17. Generated callbacks through the real sender/TCP/renderer also passed; those generated results do not establish physical orientation, audible synchronization, routing, latency or thermal behavior. Protected and some AVPlayer content remain unsupported
capture candidates, as documented in the feasibility spec.

The Debug car preview uses a second, permanently muted `MirrorRenderer`, not the phone/PiP layer.
Car connection, active car scene, explicit selection and CarGate must all permit video; any loss flushes
and removes the car image synchronously. The first video after eligibility returns is discarded;
frames are never retained for replay on unblock. Phone renderer backpressure cannot starve the car.
Phone background reception is allowed only for explicit PiP or a selected active car scene. Lock's
protected-data notification stops both outputs; an audio interruption (usually the mirrored app
starting its own sound) only mutes the preview, and while mirroring the audio session mixes with
other apps; disconnect stops the
broadcast, and no session restarts itself. Actual lock notification delivery remains a device gate.
The existing speed/interface heuristic is not a trustworthy parked signal or official support claim.
The Debug lab shows dimensions, outstanding render intervals, maximum local receiver processing time
and the host's thermal state; these are not end-to-end latency, acoustic A/V sync or extension memory
measurements. Generated orientation checks cover EXIF rotations, colored corners and PCM timestamp/
payload preservation; physical acceptance and vehicle output remain separately pending.

The extension and App Group are embedded in every configuration since P1.2 (see above). Only
`MirrorLabView.swift` and `MirrorFloatingPreview.swift` are excluded from the Release host build;
the Release embed phase keeps the Live Activity.

### Phone Cast screen (Phase 8d)

`DlnaReceiver` runs while at least one owner asks for it: the car's Cast tab (`.carTab`) or the
phone Cast tab (`.phoneScreen`, through `CastReceiverControl`). The phone tab only asks while a car is
connected, because casts play on the car screen and iOS suspends the app's sockets in the background
without CarPlay. Android has no receiver and hides the tab (P1.8 keeps it iOS-only).

### My videos (Phase 8d)

`LocalVideoImporter` (Swift) opens Files (`UIDocumentPicker`, as copy) or Photos (`PHPicker`, no
library permission) and copies each video into Application Support/Videos, excluded from backup;
`LocalVideoBridge` registers it in `local_video` (schema v4) by file name, because the container path
changes between installs. `LocalVideoFiles` (expect/actual) resolves names to file URLs.
`PlaybackSession.playLocalVideo` plays them as external media with a `localVideoId`: no cast quota or cast analytics, resume from the saved spot once the item is ready
(`resumeFrom` restarts nearly finished videos), and the position is saved every 5 s and whenever
something else is loaded or playback stops. Home › My videos now opens the same native player on
the phone without a car, with title, finite-duration progress/seek and mini-player navigation. A
connected car retains the remote behavior. Reopening the same paused video adopts it; finished video
restarts from zero rather than an older saved position, and Play at EOF rewinds. Missing/deleted
files stop the old media and show a safe import-again error. UI/bridge metadata reads do not lazily
allocate a player and clear that error. Channel-only backup and VLC controls are hidden for videos.
The car window has a Videos tab; the template Recent screen includes My videos.

Android (P1.8): `MainActivity` registers `OpenMultipleDocuments` (Files) and `PickMultipleVisualMedia`
(video only) launchers, so no media permission is needed. Results go to `LocalVideoAndroidBridge`,
which hands them to the shared `LocalVideoImportRunner` (copy on the IO dispatcher, one item at a
time, `ImportStatus` reported on the caller scope) and copies each video through a `.part` file into
`filesDir/Videos/<uuid>.<ext>`, excluded from backup. A Photo Picker item whose display name is only
digits (the media id) is titled "Video <date taken>" (`pickedVideoTitle`). `AndroidStreamPlayer` uses
`DefaultDataSource` so ExoPlayer opens `file://` as well as HTTP; because that source also reads
`content://` and `asset://`, `streamSchemeErrorKind` limits channels and casts to http(s) and allows
`file://` only for a file directly inside `filesDir/Videos`. The picker and scan hooks are installed per owning
Activity (`AndroidPlatformHooks.install`) and cleared in `onDestroy` only if that Activity is still the
owner. QR scanning runs in `QrScanActivity` (CameraX + bundled ML Kit; no Play services runtime
dependency by design; not verified on a device without Play services). It shows "Camera unavailable"
when no camera can be bound and re-checks a denied permission on resume. The result returns through `QrScanRelay` and is never logged. The Cast tab stays iOS-only.

### Subtitles (P2.1, 2026-10-19)

**Model.** `SubtitleTrack(id, label, language, isExternal)` (`player/Subtitles.kt`). A selection is a
`String?` track id and `null` means Off. Each engine encodes its own stable per-item index in the id:
`av:<i>` (AVPlayer legible group), `vlc:<id>` (VLC SPU), `exo:<group>:<track>` (Media3), and
`external` (`EXTERNAL_SUBTITLE_ID`, the user's file). String ids cross Swift and Compose without enum
bridging.

**Intent and reconciliation.** `PlaybackSession` keeps a `SubtitleIntent` (`Off`, `External`, or
`Embedded(label, language)`). Whenever the active engine reports tracks, the pure function
`reconcileSubtitle` decides what to ask for. Engine ids change across a native → VLC switch, so only
label and language carry over. Label is matched first because "English SDH" and "English" share a
language. The intent survives automatic engine switches, backup-candidate switches and Retry. It resets on
every new play request (channel, next/previous, cast, another video). A local video with a stored
subtitle file starts with `External`. Embedded choices are not stored per video. An identical repeated
request is allowed once (cap 2), because VLC applies its own default after reporting tracks. While the
external overlay is on, the session forces the engine's embedded selection to `null`, so two renderers
never show at once. The 200 ms cue ticker runs only while `External` is selected.

**Who renders what.** Embedded tracks are drawn by each engine: `AVPlayerLayer` draws legible output on the
phone and in the car window (they share one `AVPlayer`). Every item gets `textStyleRules` with
`kCMTextMarkupAttribute_RelativeFontSize = 125`. VLC draws SPU into its drawable, using
`--sub-text-scale=150`. Both size settings are design intent, not verified on a device or in the car: the
125 % rule showed no visible effect on tx3g in the simulator, and the VLC scale was only seen in a simulator
probe, not in the app. Media3 `PlayerView`'s `SubtitleView` uses the system caption style and size.
StreamBox does not re-render formats it does not parse (PGS, DVB, CEA-608). External files use one
commonMain parser (`subtitles/SubtitleParser.kt`: SRT and WebVTT, linear tag stripping, ASS position tags
ignored) and an app-drawn overlay. The phone overlay is `SubtitleOverlay.kt`, sized by
`subtitleFontSizeSp` (4.5 % of the surface height, 16–30 sp). The car overlay is 26 pt semibold in
`CarWindowViews.swift`. Both draw white text on a 60 % black rounded box, centred at the bottom, at most
3 lines, and move up above the controls while they show. The phone overlay is drawn at the bottom of the
player screen, not inside the letterboxed video area; placing it over the picture is a Phase 4 design item. The overlay does not depend on the engine, so it
survives an engine switch.

**Known limitation.** The external overlay is not part of the video layer. It does **not** appear in
system PiP or on an AirPlay video receiver. Embedded tracks follow the engine there.

**External storage and decoding.** "Next to imported videos" means the file is stored next to the
video in app storage as `Videos/<uuid>.srt|.vtt`. It is referenced by the nullable column
`local_video.subtitle_file_name` (schema v5, `migrations/4.sqm`). The pickers hand out sandboxed copies
with no sibling access, so a same-folder lookup is impossible. The file is added from the phone
player's subtitle menu ("Add subtitle file…", a Files/SAF picker) and removed there too. Deleting the
video deletes its subtitle file. `LocalSubtitleAttacher` rejects files over `MAX_SUBTITLE_BYTES`
(2 MiB) before decoding, writes atomically and runs off the main thread. Reading and parsing run
off the main thread as well. Decoding (`decodeSubtitleBytes`) tries strict UTF-8 first (BOM
stripped), then UTF-16 when there is a BOM, and otherwise Windows-1254. The stored copy is re-encoded as
UTF-8. At most 20 000 cues are kept. Channels and casts get embedded tracks only. Subtitles are never
fetched from the network. Subtitle text, cue content and subtitle file names are never logged or sent
to analytics.

**Car window** (design intent; not verified on the CarPlay display or in a car). The large-button track
picker and the overlay text both sit inside the
`if gate.videoAllowed` branch of `CarWindowViews.swift`. They disappear in the same gate tick as the
picture, and an open picker closes when the gate closes.

### Media servers: Jellyfin & Emby (P2.2, 2026-10-20)

**Source and storage.** A media server is a playlist row with `SourceType.MEDIA_SERVER` and the columns
`media_server_kind`, `media_server_url`, `media_server_user_id` and `media_server_user_name`
(schema v6, `migrations/5.sqm`). It holds no channels. It is left out of channel browsing: Home channel
counts, the car window Channels tab, the CarPlay template browser, refresh-all and the health check. Home
shows a `JELLYFIN`/`EMBY` badge and opens `MediaLibraryScreen` instead of Channels.

**Token, never the password.** `MediaServerAccounts` signs in with `POST /Users/AuthenticateByName`
(`Username`/`Pw` in the JSON body only). Only the access token is stored, through `SecretStore` under
`media_server_token:<playlistId>`. On iOS this is `KeychainSecretStore` (generic password,
`AfterFirstUnlockThisDeviceOnly`). On Android it is `KeystoreSecretStore` (AES-256-GCM with a
non-exportable AndroidKeyStore key, ciphertext in private prefs). The password lives only in the add-source
and sign-in-again form state and is cleared after each attempt. A 401 while browsing shows "Sign in again"
for the same source. Removing the source calls `POST /Sessions/Logout` (best effort, 5 s), then deletes
the secret, then the row. The device id is a random install id in settings (`media_server_device_id`).

**One client, both servers** (`data/mediaserver/MediaServerApi.kt`). The kind is detected from
`GET /System/Info/Public` `ProductName`. Every request sends the same `MediaBrowser Client=…, Device=…,
DeviceId=…, Version=…[, Token=…]` value in `Authorization` and `X-Emby-Authorization`, plus
`X-Emby-Token` once signed in. Values are URL-encoded so non-ASCII device names (Turkish) cannot break
the header. Browsing is `GET /Users/{id}/Views`, `/Items?ParentId=…` (pages of 100) and
`/Items/Resume`. Episodes are also sorted on the client by (season, episode, name), so a server that
ignores `SortBy` still gives the right order. Every error is mapped to a fixed-message exception, so
no URL, user id or token reaches a message or a log.

**Stream URLs** (`MediaServerUrls.kt`) carry the token as a query parameter, because the players cannot be
relied on to send headers: `ApiKey` for Jellyfin, `api_key` for Emby. Direct play is
`{base}/Videos/{id}/stream?static=true&{key}={token}`. The fallback is the HLS transcode
`/Videos/{id}/master.m3u8?...`. These strings are secret and never logged.

**Playback and progress.** A server item plays through the local-video path of `PlaybackSession`
(`ExternalMedia.serverItemId`). It uses the same resume rules, and its candidates are `[direct, transcode]`
with the usual native → compatibility → next-candidate recovery. Next/previous move through the list the
item was started from (a season's episodes or a library's playable items). `MediaServerProgressReporter`
sends `/Sessions/Playing` at start, `/Sessions/Playing/Progress` every 10 s and on pause, and
`/Sessions/Playing/Stopped` on leave (ticks: 10,000 per ms). Failures are dropped silently, and playback
never waits for the server. On the phone, the library reloads when the player is closed, and a level
shown again by going back is quietly reloaded, so resume bars and Continue watching show the reported
position. The car window has no player-close reload: it reloads a level when going back to it and when
the Library tab is shown again. Removing a source whose item is playing stops playback first (the stop is
reported while the token still works), then logs out.

**Car window.** A "Library" tab appears when a media-server or Xtream source exists. It drills down server →
(Continue watching | libraries) → … → playable items with the existing large car rows. Video plays only
inside the existing `if gate.videoAllowed` player. The CarPlay template UI is not extended (P3.1).
Design intent; not verified on the CarPlay display or in a car.

**Testing.** `tools/fake_media_server.py` is a standard-library fake on `127.0.0.1:8096`
(`--kind jellyfin|emby`, `--expire-tokens`, `--selftest`) with a fixture user and libraries. It never
prints tokens or passwords. Real or public servers are never used for testing.

### Xtream movies & series library (P2.3, 2026-10-20)

**One browse model for both source types.** `MediaLibraryViewModel` and the car `CarLibrary` depend only on
`LibrarySource` (`domain/library/LibrarySource.kt`). The `LibrarySources` resolver picks the media-server or
the Xtream implementation by the playlist's `sourceType` and keeps one `XtreamLibrarySource` per playlist, so
its caches survive navigation. Nothing from the catalogue is imported into the database.

**Tree** (`XtreamLibrarySource`). The root shows Continue watching plus "Movies" (`vod`) and "Series"
(`series`). Movies → `get_vod_categories` → `get_vod_streams&category_id=…`. Series →
`get_series_categories` → `get_series&category_id=…` → `get_series_info&series_id=…` → seasons (map keys of
`episodes`) → episodes, ordered by the P2.2 `orderForPlayback` rules. A movie or series list without a
category is never requested, because big panels return the whole catalogue for it. Whole lists are paged
on the client in slices of 100. `get_series_info` is cached per series, so opening a season makes no second
call. `XtreamVodApi` reads every reply leniently (numbers or strings, `[]` for empty maps, missing fields).
A reply with `user_info.auth` 0, or HTTP 401/403, becomes `ACCOUNT_REJECTED` ("The server rejected this
account…"; car: "Check this source on your phone."). Other failures become fixed-message exceptions with no
cause, as in P2.2.

**Stream URLs** come from `XtreamUrlBuilder`: `{base}/movie/{user}/{pass}/{id}.{ext}` and
`{base}/series/{user}/{pass}/{id}.{ext}` (`ext` from `container_extension`, `mp4` when missing). They carry
the password and are never logged, shown or sent to analytics; analytics carries only `source_type = xtream`.
Playback goes through the server-item path (`PlaybackSession.playServerItem`, as for media servers), not the
local-video path, with one candidate per entry and native → compatibility recovery.

**Local resume.** Xtream panels keep no watch position, so `XtreamResumeReporter` stores it in the
`xtream_resume` table (`migrations/6.sqm`, key `playlist_id` + `item_id`) on start, progress and stop.
`RoutingProgressReporter` sends each entry to the media-server reporter or the Xtream one by the playlist's
source type. Continue watching is this playlist's rows that pass `resumeFrom` (at least 5 s in and more
than 15 s from the end), newest first, at most 20. Deleting the playlist deletes its rows.

**Entry points.** Phone: an Xtream playlist's Channels screen has a "Movies & Series" top-bar action that
opens the Library. Car window: the Library tab lists media servers and Xtream sources
(`observeLibrarySources`). The live channel import is unchanged.

**Testing.** `tools/fake_media_server.py --kind xtream` serves `player_api.php` (auth, live, VOD and series
actions) and `/movie|series|live/…` paths on `127.0.0.1:8096`, with a fixture account defined in the file.
It never logs the user name, the password or a request path. Real Xtream panels are never used for testing.

### Live Activity (Phase 8d)

While a car is connected, `CarLiveActivity` (iOS 16.2+) mirrors `CarPlayback` into a Live Activity
(`CarPlaybackAttributes`: title, kind channel/cast/video, playing) shown on the Lock Screen and in the
Dynamic Island by the `StreamBoxLiveActivity` widget extension. It ends when playback goes idle or the
car disconnects. On iOS 17+ the activity has play/pause and stop buttons, implemented as
`LiveActivityIntent`s that call the shared `PlaybackSession` through a handler registered by the app.
Stop ends every StreamBox activity immediately; play/pause with nothing loaded (a card left over from
an earlier process) ends them too; and at launch, with no car scene connected, leftover cards are
ended. On iOS 16.2-16.x the activity stays display only (extension deployment target remains 16.2).
Verified: `setPlaying` is unit-tested; the intents, the stale-card handling and the UI are
build-verified only. The button taps themselves and a physical iPhone were not tested.

### Channel health (Phase 8d)

`ChannelHealthChecker` (commonMain) probes M3U channels in the background through `StreamProbe`
(HLS manifest must start with `#EXTM3U`; other streams need a 2xx to a ranged GET; 8 s timeout,
4 at a time). M3U behaviour is unchanged. Xtream playlists are skipped by default because every
probe counts against the account's connection limit; a per-playlist opt-in (`XtreamHealthOptIn`,
switch on the channels screen) runs one probe at a time, only while nothing is playing, and cancels
when playback starts. "Playing" begins the moment a play request is made (`PlaybackSession.busy`),
before the player sends its first request.

`StreamProbe.probe()` returns a `ProbeOutcome`; a `ConnectionLimit` outcome (HTTP 401/403/429/509, or
a response body with connection-limit phrases such as "max connections") stops the pass without
marking any channel. The probe logic is unit-tested; no real Xtream account was used, and
cancel-on-playback with a 1-connection account is not verified.

Results live in `channel_health` (schema v3) and are refreshed after 6 h; a channel that plays is
marked available. Nothing is stored until some channel in the run answers,
and a batch where nothing answers is only stored if an earlier good channel still answers, so an
offline phone never hides everything. `ChannelHealthMonitor` starts runs (app start, car start,
opening a playlist, refresh, switching the setting on). The channels screen and `CarCatalog` hide
failed channels while Settings → "Hide channels that don't respond" is on; Favorites and Recent never
hide. Stream URLs are never logged.

### Phone as remote (Phase 8b)

`PlaybackSession.carConnectedState` drives `PlayerUiState.mode` (`playerMode(carConnected, watchOnPhone)`).
In `PlayerMode.Remote` the phone player renders no video surface, keeps its controls on screen, and
disables PiP; playback itself is the same shared session the car is showing.

### CarPlay (iOS, Phase 8)

1. `CarPlayBridge.ensureStarted()` (iosMain) starts Koin; it is called from both the phone view
   controller and the CarPlay scene, because the app can be launched from the car alone.
2. `CarCatalog` (iosMain) exposes playlists, categories (with counts and a synthetic uncategorized
   group), channels, favorites, and recents as callbacks, since Swift does not collect Flows.
3. `iosApp/iosApp/CarPlay` builds the templates and calls `PlaybackSession`:
   `CarPlaySceneDelegate` (lifecycle), `CarPlayBrowser` (tabs: Channels, Favorites, Recent, Cast),
   `CarPlayNowPlaying` (playback error alert).
   Now Playing metadata and the system playback buttons are app-wide, in `iosApp/iosApp/NowPlayingCenter.swift`,
   so they also work on the lock screen and in cars where the StreamBox interface is not shown.
4. `CarPlayback` (iosMain) flattens the session into a `CarNowPlaying` snapshot for Swift.

Things learned on the simulator that the code depends on:

- The scene must be declared with `UISceneClassName = CPTemplateApplicationScene`; `AppDelegate`
  also routes the CarPlay role explicitly because of the SwiftUI app lifecycle.
- A list item whose `CPPlaybackConfiguration` prefers video does nothing when the car does not
  support video. Presentation is therefore chosen per session from
  `CPSessionConfiguration.supportsVideoPlayback` (video if supported, otherwise audio + Now Playing).
- An app with only the video entitlement is hidden in cars without video support.
- Some cars allow a single alert button, so the playback error alert always keeps Close.

The `com.apple.developer.carplay-video` entitlement is applied to simulator builds only until Apple
approves it for the team; then `CODE_SIGN_ENTITLEMENTS` must be made unconditional.

### DLNA receiver (iOS, Phase 8c)

Other apps on the local network can send a video URL to StreamBox ("StreamBox (Car)").

- `commonMain/dlna`: pure protocol code — `SsdpMessages` (discovery), `DlnaDescriptions` (device and
  service XML), `Soap`, `DlnaRenderer` (control actions → `PlaybackSession.playExternal`),
  `DlnaHttpRouter`, and `CastQuota` (10 free successful casts, then Premium).
- `iosMain/dlna/DlnaBridge`: callback API for Swift; persists the device id in `app_setting`.
- `iosApp/iosApp/Dlna`: sockets only (`NWConnectionGroup` for SSDP multicast, `NWListener` for HTTP).
- Only `http`/`https` URLs are accepted; URLs and titles are never logged or sent to analytics.
- Subscriptions (GENA) are acknowledged but no events are sent; seeking is not supported.
- Test without a sender app: `tools/dlna_send.py`.

## Navigation

Simple sealed routes (Compose Navigation):

- `Onboarding`
- `Home`
- `AddSource`
- `Playlist(playlistId)`
- `Player(channelId)`
- `Favorites`

## Security / privacy

- Do not log XTREAM passwords or full stream URLs with credentials
- Media servers: never log the password, access token, user id, server URL or stream URL; only the token is stored (Keychain / Android Keystore), the password is never stored
- Clear “user-provided content” disclaimer in onboarding + store listing
- HTTPS preferred, but user-supplied sources are often plain HTTP, so cleartext is allowed on both platforms: Android `usesCleartextTraffic`, iOS `NSAllowsArbitraryLoads` (see `docs/STORE.md` for the review justification)

## Testing priority

1. `M3uParser` unit tests (commonTest)
2. XTREAM DTO mapping tests
3. Repository fake + use case tests
4. Manual playback on device/simulator

## Explicit exclusions

No EPG stack, no VOD modules, no remote config server unless ROADMAP adds them.

### Search across playlists and own videos (P2.4, 2026-10-20)

`SearchCatalog` searches channel names across playlists and local-video titles, without contacting
providers or downloading remote catalogs. Channel inserts fill `search_name`; migration `7.sqm`
(schema v8) leaves existing rows NULL for `ChannelSearchBackfill`, launched off the main thread
in batches of 500 using a rowid cursor. Bound SQLDelight queries match up to four normalized tokens
and filter health-hidden channels before LIMIT (phone 200, car 50). Latin accents and combining
marks are folded, punctuation becomes spaces, and tokens under two characters are dropped.
Every remaining token must match. Thus `BBC 1` searches `bbc`, while `A B` returns empty.

Phone `SearchViewModel` debounces by 250 ms, cancels superseded work and checks cancellation before
publishing results. Lookup failures clear results/loading and allow another query. `SearchUi.toString`
redacts the query. A channel tap starts the same-playlist visible-result queue; the player route adopts
that existing session (`resumeSession = true`) rather than replacing its queue. Own videos use the
existing local-video playback path.

The Swift car window uses callback-based `CarSearch`, a 40-character letter grid, and the same catalog.
The view hides keys outside `CarGate.videoAllowed`; every tap also passes the current gate to
`applyParkedKey`, which preserves the query when blocked. Keys are fixed 56 x 56 pt, with horizontal
scrolling per row on narrow displays; results and the query remain readable when blocked. Actual car
layout and gate transitions remain unverified. Query text is held only in memory and is never logged,
saved or included in analytics; `search_performed` contains only surface and result-count bucket.

No `CPSearchTemplate` is pushed on the iOS 26.5 target. The Xcode 26.5 header declares general
API availability from iOS 12 but does not authorize categories; Apple's
[CarPlay Developer Guide](https://developer.apple.com/download/files/CarPlay-Developer-Guide.pdf)
(2026-10-13, printed page 15) limits audio/video Search to iOS 27+. Unsupported templates throw at
runtime. Reconsider template search only with an explicitly opened SDK/target update.

### Phone browser (P2.5, 2026-10-20)

`BrowserControl.open` is an optional platform hook. iOS installs it for the phone idiom only;
Android and iPad show no Browser entry. Swift `BrowserController` owns one temporary WKWebView
in the active phone application scene. Each presentation creates a fresh `.nonPersistent()`
data store. Close releases the WebView/delegates/scripts and does not restore a page at reopen.
No browser view is created in either car scene. All navigation is HTTP(S), rejects userinfo,
control characters and ambiguous/local/executable schemes, and reuses one view for popups.

`BrowserFavorites` is a Koin singleton over the existing `app_setting` key
`browser_favorites_v1`; JSON version 1 stores at most 50 explicit URL/title pairs, URLs up to
4,096 characters, titles up to 120, total UTF-8 JSON at most 256 KiB. A mutex serializes changes.
Only the user-confirmed committed page URL is saved, including its query/fragment; the save
sheet shows the exact URL. History, draft input, page HTML, detected media and cookies are never
saved by StreamBox. Diagnostic descriptions redact favorite/candidate values. Generic playback
metadata is “Browser video”; no page title or URL is forwarded to Now Playing.

Find video invokes the bounded bundled `BrowserPage.scanScript` in the isolated
`WKContentWorld.defaultClient`, inspecting currentSrc/src/source in the document and accessible
same-origin frames. It omits encrypted/mediaKeys-marked elements and non-HTTP(S) sources.
Results are bounded/deduplicated/validated again in Swift; there is no privileged JS message
handler. Direct main-frame video/HLS MIME responses can be selected through Find video, rather
than auto-played. Blob/MediaSource, cross-origin iframe-only players, protected streams and
streams requiring browser cookies/custom headers/referrers are not promised to transfer.

Opening/resuming a browser page pauses native playback. Native playback from another source or
car disconnect suspends the browser, and backgrounding invalidates pending operations and
suspends page playback. Reload is required after interruption. Handoff suspends all WebKit
media and closes media presentations before dismissing/releasing the WebView and asking the
shared session to play. `BrowserLifetime` tokens invalidate navigation, scan, background,
process-termination, close and pending handoff callbacks; invalidation clears pending handoff
state. App-active state and car connection are checked again after dismissal. The normal player
adopts the session and its watch-on-phone choice. Actual audio overlap/lifecycle timing and
car-screen output remain unverified; the code's barriers are not physical-device evidence.

`PlaybackSession.playBrowser` marks `ExternalMedia.isBrowser`; it uses the existing native-only
external recovery path, clears channel queues/subtitles and avoids DLNA quota callbacks and
cast analytics. `CarNowPlaying.isBrowser` keeps the Live Activity media kind as video. Video on
the car follows the existing ParkGate renderer branch; no web page reaches the car display.

File uploads/downloads are unsupported. The public WKUIDelegate file-picker denial is available
on iOS 18.4+; the isolated document-start script also suppresses ordinary file-input clicks and
clears file-change events on older WebKit. That script is UI suppression, not an adversarial
page sandbox; older iOS file-picker behavior has not been tested. Camera/microphone requests
are explicitly denied. No TLS trust override, credential harvesting or cookie transfer is added.

`tools/browser_fixture.py` serves owned loopback fixtures without logging request paths/headers.
`tools/run_browser_webkit_probe.sh` exercises the exact bundled scripts in real iOS WebKit and
proves same-origin extraction, protected/blob omission, dynamic additions, ordinary file-input
suppression and new-store cookie/history isolation. It does not exercise the app's browser
buttons, native handoff/audio, real DRM/providers, an older OS or a real car.

P2.5 phone acceptance follow-up (2026-10-21): the six icon controls, favorite save/open/remove,
blank Browser reopen with persisted favorites, Find video selection, car-disabled state, phone
native picture, and fixed load-error/Reload recovery were observed in the iOS26.5 app. Browser
mini-player navigation now carries `isBrowser` and uses `canOpenPlayer` to adopt the running
session, keeping ordinary incoming casts non-navigable. The regression is covered by
`NowPlayingBarTest.browserVideoReopensItsRunningSession` and the actual mini-player tap was
observed after the fix. Acoustic overlap, background timing and real car acceptance remain open.
The loopback fixture accepts `--clip <owned video>` for visible-picture testing.


### On-device captions: native local-file slice (P2.6, 2026-10-21)

`LiveCaptionPlatform` installs optional iOS hooks before the session is created; Android has no hook.
`PlaybackSession` owns a `LiveCaptionController` with ephemeral state, a bounded160-character cue
and generation tokens. Starting eligible local playback captions turns off embedded/external
subtitles; choosing any other subtitle stops captions. Pause, buffering, seek, retry, source/engine
changes, connection changes and native interruption/background callbacks invalidate recognition.
`carVideoAllowedForCaptions` is fed by `CarGate`; car-owned capture requires its permission,
while phone viewing remains independent. Car text still lives inside the existing ParkGate branch.

`LiveCaptionsService` uses only the session's native AVPlayer and local AVURLAsset. Speech
permission follows explicit Start, locale support and Pro eligibility. It always requires on-device
recognition, checks model availability and never requests microphone access. Delayed permission
and Speech callbacks carry generations. Task renewal occurs after45s of active capture; silent
text clears after3s, and startup without PCM ends after5s. Errors map to fixed states without logs.
Recognition and audio samples never persist or enter analytics. Physical Speech/permission/audio
acceptance remains unverified; helper tests exercise generations, not the full Speech framework.

`CaptionAudioTap` attaches a read-only post-effects MTAudioProcessingTap to one native local
single-audio-track asset without an existing mix. Eight preallocated PCM slots and try-locks keep
the render callback bounded and nonblocking; a50ms main-thread timer drains at most eight slots
into Speech. Tap contexts are retained until audio-system finalization. AVPlayerItem.audioMix is a
copy property: teardown recognizes the unique tap inside the copied mix and preserves unrelated
mixes. Application queue bounds do not prove Speech-framework internal buffering/release timing.
Phone TextMeasurer and car UIFont bounds select a suffix that fits two lines, keeping newest words
visible instead of clipping them below older text. External subtitle layout is unchanged.

Apple excludes HLS from AVPlayerItem.audioMix. The bundled VLC callbacks replace its existing
audio output and expose the player pointer through a private VLCKit category. Neither path is used
for streaming captions. Remote progressive, HLS/VLC, DRM, mirroring and external/system caption
surfaces remain unsupported. P2.6 stays open beyond this approved first slice.


### Playlist conveniences (P2.8, 2026-10-21)

`copiedM3uUrl` recognizes one HTTP(S) M3U/M3U8 path or explicit `type=m3u/m3u_plus`
export link, at most4096 characters, rejecting controls, whitespace, userinfo, prose/multiple links
and oversized data. Add Source reads the clipboard only inside its Paste button, updates the
existing redacted form and never starts import automatically. Invalid paste preserves the typed URL.
No clipboard content is persisted independently, logged, or passed through navigation arguments.

`refresh_playlists_on_open` is a default-off `app_setting`, observed by Settings. The root phone
`MainViewModel` calls the singleton `StartupPlaylistRefresh.runOnce()`. Its in-memory attempt flag
survives view-model recreation but resets on process restart. Before network work it checks the
preference/onboarding, then waits for `PlaybackSession.playbackIdle` or preference disablement.
The refresh call has a cooperative30s coroutine timeout; synchronous parsing/SQL cannot promise
an exact wall-clock deadline. It does not modify playback. Home observes its content-free state.
Foreground/tab navigation does not initiate more attempts; physical lifecycle acceptance is pending.

`RefreshAllPlaylistsUseCase` is now a singleton with a try-lock mutex shared by manual and startup
refresh. It still skips media servers. Both M3U and XTREAM importers accept `refreshExisting=true`
only on this path, and propagate `CancellationException`. Successful refresh calls the repository's
`replaceExistingPlaylistContent`, checking existence, updating metadata and replacing content in one
SQLite transaction. Existing favorites remain attached to matching channel IDs; rollback preserves
previous content. Add Source keeps its existing insertion path. Deleting a source during a pending
fetch cannot recreate it or its channels when the response arrives. No DB schema migration is needed.
