# StreamBox — Store & Compliance Notes

## Listing (draft)

**Name:** StreamBox  
**Subtitle (EN):** M3U & XTREAM Playlist Player  
**Subtitle (TR):** M3U ve XTREAM Oynatıcı

**Description (EN — short):**
StreamBox plays media playlists you provide. Add an M3U URL or XTREAM Codes credentials, browse channels, and watch with a smooth native player. StreamBox does not host, sell, or provide any media content.

**Keywords direction:** m3u, playlist player, xtream, iptv player, stream player (avoid keyword stuffing; follow each store’s rules)

## Legal framing (required in listing + onboarding)

- StreamBox is a **generic playlist/media player**
- Users must have legal rights to the sources they add
- No built-in channel lists, no partner streams, no “free TV” claims

## Privacy

- Policy source of truth: [`docs/PRIVACY.md`](PRIVACY.md)
- In-app: Settings → Privacy (summary + “Open full policy online”)
- Hosted URL: `AppConfig.PRIVACY_POLICY_URL` (GitHub raw privacy policy)
- No account system in v1
- Data stored on device: playlist URLs, XTREAM credentials, favorites
- Jellyfin/Emby (P2.2): the server address, user name and user id are stored on the device only, and the access token only in the Keychain (iOS) / Android Keystore-encrypted storage. The password is sent once to the user's own server to sign in and is never stored. Removing the server signs out and deletes the token. Nothing is sent to StreamBox. No server address, user name, user id, token or password is sent to analytics; analytics only carries `source_type = media_server`.
- Xtream movies & series (P2.3): watch positions for movies and episodes (item id, title, position, duration) are stored locally on the device only and are never sent to the panel, to StreamBox or to analytics. Deleting the source deletes its saved positions. The Xtream password stays in on-device storage as before and is never logged; analytics only carries `source_type = xtream`.
- Soft-launch analytics: local logging + Firebase Analytics when `androidApp/google-services.json` is present (see `docs/FIREBASE.md`)
- Crash reporting: Firebase Crashlytics when configured (Android); iOS Firebase TBD
- Contact: `alicious.apps@gmail.com`

## CarPlay (Phase 8)

- **Entitlements granted 2026-10-16:** CarPlay Audio App and CarPlay Video App (Case-ID 22795088). Apple: the two may not be combined in one app; the Audio entitlement now covers apps that mix audio and video, while Video-only apps are hidden in cars without video support. **The current experimental car-window configuration contains both entitlements** (device file `iosApp/iosApp/iosApp.entitlements`). This combination is unsupported according to Apple; the supported Audio-only template configuration is a separate distribution option. The Debug VLC experiment does not change this existing entitlement configuration. Enable "CarPlay Audio App" on the `com.alicious.streambox` App ID in Certificates, Identifiers & Profiles before building for a device.
- Listing wording: "watch on the car display in supported vehicles when parked". Never mention watching while driving.
- **2026-10-16 decision (product owner, risk accepted):** device builds carry both `carplay-audio` and `carplay-video` to get the car window described in ARCHITECTURE.md, although Apple's grant email says the combination is not supported. Enable "CarPlay Video App" on the App ID as well. App Review note must describe this plainly: own UI in a CarPlay window scene, video only while parked (location speed + car interface limits), audio otherwise. Do not claim Apple approved it.
- **Build with Xcode 26.5 (iOS 26 SDK), not Xcode 27, for now.** UIKit treats the CarPlay window scene's focus lookup as unsupported when the app links the iOS 27 SDK and throws `NSInternalInconsistencyException` ("Accessing the focus system through UIScreen is no longer supported") the moment the car sends a focus event (seen on the simulator 2026-10-16). With the iOS 26 SDK it only logs a warning. Archive with `DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`. Revisit before Apple requires the iOS 27 SDK (expected spring 2027). No public workaround exists (see P1.6 in `docs/superpowers/plans/2026-10-17-cartv-parity.md`); do not swizzle the private UIScreen method or fake the linked SDK version.
- The app embeds a Live Activity extension (`com.alicious.streambox.LiveActivity`, target `StreamBoxLiveActivity`). Its `MARKETING_VERSION` / `CURRENT_PROJECT_VERSION` build settings must match the app's `CFBundleShortVersionString` / `CFBundleVersion` in `iosApp/iosApp/Info.plist` on every release.
- Simulator builds use `iosApp/iosApp/iosApp-simulator.entitlements` (audio + multicast). `iosApp/iosApp/iosApp.entitlements` is the device file (CarPlay Audio only; add multicast once that entitlement is granted).
- Before submitting a CarPlay build: regenerate the provisioning profile after enabling the CarPlay Audio capability on the App ID.

## DLNA receiver (Phase 8c)

- Entitlement: `com.apple.developer.networking.multicast` — requested 2026-10-11; on 2026-10-16 the capability was enabled on the App ID and a development profile containing it was generated, so it is in device builds now (same conditional `CODE_SIGN_ENTITLEMENTS` as CarPlay).
- `NSLocalNetworkUsageDescription` is set (EN + TR). The receiver runs only while the car Cast tab is open; a phone debug row exists in Debug builds only.
- Listing wording: "send video from other apps to the car display". Do not name third-party services, and note that protected (DRM) content is not supported.

## Permissions

- Android: INTERNET; possibly FOREGROUND_SERVICE only if background play is added later (not v1)
- iOS: network. `NSAllowsArbitraryLoads` is enabled (2026-10-11) because users add their own playlist, XTREAM, stream, and logo URLs, many of which are plain HTTP; without it those sources fail (error -1022). Android already allows cleartext. **App Review justification to paste when asked:** "StreamBox is a media player for user-supplied playlists. The app does not know the hosts in advance and many user-provided media servers only offer HTTP, so App Transport Security exceptions cannot be scoped to specific domains. StreamBox's own requests (privacy policy, analytics) use HTTPS."

## Screenshot demo playlist (legal public HLS)

File in repo: [`docs/samples/screenshot-demo.m3u`](samples/screenshot-demo.m3u)  
Channels use neutral names (News / Movies / Nature / …). Streams are public test HLS only — StreamBox does not host them.

**Import URL (after this file is on `main`):**

```
https://raw.githubusercontent.com/aligkts/stream-box/main/docs/samples/screenshot-demo.m3u
```

**Local fallback (same Wi‑Fi as device):**

```bash
cd docs/samples && python3 -m http.server 8765
# Phone: http://<your-lan-ip>:8765/screenshot-demo.m3u
# Android emulator: http://10.0.2.2:8765/screenshot-demo.m3u
```

Do **not** show third-party logos as if StreamBox owns the content. This sample has no `tvg-logo` entries on purpose.

### Capture order (7 screens) — exact UI state

Use **EN** locale for App Store / Play primary listing. Status bar: full time, full battery, wifi (hide notifications). Light / dark: stick to the app’s dark theme.

| # | Screen | App state before capture | What must be visible | Avoid |
|---|--------|--------------------------|----------------------|--------|
| **1** | **Onboarding** | Fresh install / clear app data so onboarding shows. Do **not** tap Continue yet. | Brand (StreamBox), headline, disclaimer / legal framing, primary CTA | Any playlist already loaded; system dialogs |
| **2** | **Home — empty** | Finish onboarding. **No** playlists imported yet. | Empty state + clear **Add Source** affordance | Demo playlist already on Home |
| **3** | **Add Source — M3U** | From empty Home → Add Source. Stay on **M3U** tab. Paste the import URL above into the URL field. **Do not** tap Import yet (or wait until after shot #3). | M3U tab selected, URL field filled with the raw GitHub (or local) URL, Import enabled | XTREAM tab; password fields; error snackbars |
| **4** | **Channel list** | Import the demo playlist. Open it from Home. Optionally filter group **Movies** or leave **All**. Search field empty (or type nothing). | Category/group chips + a scrollable list of neutral channel names | Search keyboard open; empty list; real IPTV brand names |
| **5** | **Player** | Tap **Classic Film** or **Open Movie**. Wait until video is playing (not buffering spinner). Controls visible briefly if needed, then capture with title readable. | Playing video, channel title, play/pause chrome | Buffering forever; error retry; third-party watermark that looks like StreamBox content |
| **6** | **Favorites** | From channel list, star **Morning Briefing** + **Classic Film** (at least one). Open Favorites tab/screen. | ≥1 favorited channel row | Empty favorites; paywall (soft launch has paywall off) |
| **7** | **Settings** | Open Settings. Scroll so **SUPPORT** (or Privacy / About) is in frame. No status pill needed. | Privacy row (and preferably About / version) visible | Dialogs open; “cache cleared” toast covering UI |

**Suggested shoot path:** #1 → #2 → #3 → Import → #4 → #5 → back → favorite → #6 → #7.

Phone frames: 6.7" / 6.1" Android + 6.7" iPhone (capture native screenshots, frame later in Play / ASC).

## Soft launch / closed testing

### Android — release signing (one-time)

Repo already wires signing when `key.properties` exists. **You only create the keystore and fill passwords.**

```bash
cd /Users/aligoktas/GeneralProjects/stream-box

# 1) Create keystore (save passwords in a password manager — losing them blocks updates)
keytool -genkeypair -v \
  -keystore androidApp/streambox-release.keystore \
  -alias streambox \
  -keyalg RSA -keysize 2048 -validity 10000

# 2) Copy example → real file (gitignored)
cp key.properties.example key.properties
# Edit key.properties: set storePassword + keyPassword to what you just chose

# 3) Build Play upload
./gradlew :androidApp:bundleRelease
# Output: androidApp/build/outputs/bundle/release/androidApp-release.aab
```

Never commit `key.properties`, `*.keystore`, or `*.jks` (already in `.gitignore`).

### Android — Internal testing

```bash
./gradlew :androidApp:bundleRelease
```

1. Play Console → Internal testing track
2. Upload AAB
3. Add testers by email / Google Group
4. Share opt-in link

### iOS — TestFlight

```bash
./gradlew :shared:linkReleaseFrameworkIosArm64
# Archive via Xcode: iosApp/iosApp.xcodeproj
```

1. Archive → Distribute → App Store Connect
2. Enable TestFlight internal testers
3. Confirm privacy URL is live before external test

## Soft launch plan

1. Ship v1.0 free on both stores (or closed testing first)
2. Collect analytics 1–2 weeks
3. Paywall highest-usage premium feature in v1.1
4. Pricing: $1.49/month or $7.99 lifetime

## Package / IDs

- Application ID / Bundle ID: `com.alicious.streambox`
- Contact / seller: Ali / Alicious (confirm exact developer account names at publish time)
- Support: alicious.apps@gmail.com

## VLC compatibility engine on phone and car window (2026-10-17, Release since P1.1)

- Recreate the pinned local dependency with `bash tools/setup_vlc.sh` before any iOS build.
- MobileVLCKit 3.7.3 ships in every configuration as of P1.1; see "VLC in Release (P1.1)" below.
- “Try compatibility mode” is a manual channel action on the phone or custom car window; classified
  codec/container/transport errors also switch to it automatically (not for casts). Connection
  transitions and new media return to native playback. The phone stays a remote while car
  compatibility playback is active; both car renderers use the existing video gate. Car VLC picture,
  gate hide/show and native return were seen on the simulator (Debug, before P1.1). Physical car
  validation and universal codec support are not established; PiP and AirPlay are hidden while
  compatibility plays. The separate format probe passed owned MP4, TS, MKV and HLS samples;
  corrupt-media startup waiting is bounded at 20 seconds; pause suspends the budget and explicit
  Retry returns to native playback. Known UX cost: in compatibility mode a stalled or corrupt
  candidate can wait up to 20 s before the next backup is tried, so a channel with several bad
  backups can take 20 s per candidate before the final error.
- Automatic switches are not made while Picture in Picture is active (also in the background), while
  AirPlay video is active, or while a car is connected and the user chose to watch on the phone;
  those errors go to backups or are shown.
- User-Agent overrides use the public AVURLAsset option on iOS 16+; iOS 15 retains the system default.
- Screen mirroring ships separately; see "Screen mirroring in Release (P1.2)" below. Experiment brief: `docs/superpowers/specs/2026-10-17-screen-mirroring-probe.md`.


### Debug phone mirroring experiment (2026-10-17)

Superseded for packaging by "Screen mirroring in Release (P1.2)" below. The Mirror lab, floating preview and PiP remain Debug-only.

## VLC in Release (P1.1)

Packaging facts (Task 1, `tools/embed_vlc.sh`, Xcode phase "Embed VLC engine"):

- MobileVLCKit 3.7.3 (VLCKit 319ed2c0, libVLC 79128878) is embedded unmodified as a dynamic framework
  at `Frameworks/MobileVLCKit.framework`, linked via `@rpath`, so it can be replaced by a compatible build.
- The binary is thinned with `lipo` to the build's `ARCHS` (arm64 on device); headers, modules and dSYMs are not shipped.
- `ThirdParty/MobileVLCKit-COPYING.txt` (full LGPL text), `-NOTICE.txt` (exact upstream revisions, source links,
  written offer) and `-COMPONENTS.txt` (bundled libraries) are copied into the app bundle.
- Compliance approach: LGPL 2.1 section 6(b) (separate, replaceable shared library) plus section 6(c)
  (written three-year source offer to alicious.apps@gmail.com, with upstream source links).
- Since P1.2 Release carries `StreamBoxBroadcast.appex` and the mirroring App Group; only the Debug lab views are excluded (see "Screen mirroring in Release (P1.2)").
- Release distribution (TestFlight/App Store) is blocked until G1 is recorded here.
- Archive guard: the "Embed VLC engine" phase fails every archive/export (`ACTION = install`) unless
  `iosApp/ThirdParty/DISTRIBUTION_APPROVED` exists. Ordinary Debug/Release builds (simulator or device) are
  unaffected. Only the owner creates that file, and only after G1 and G3 below are closed; agents never
  create it. G4 needs an archive, so it runs after the file exists (or with a temporary local copy that is
  not committed). `tools/test_vlc_packaging.py` covers the guard.

Verification (2026-10-18, Xcode 26.5, commit after a732338):

- At P1.1, `tools/inspect_release_app.py` passed on the Release simulator app and on the Release device
  archive app. Since P1.2 it requires the broadcast extension and mirroring App Group in Release, fails on
  the Debug simulator app only because of the Debug lab symbols, and rejects any Debug lab text (such as
  "mirroring preview") in the shipped extension.
- The bundled NOTICE is byte-identical to `iosApp/ThirdParty/MobileVLCKit-NOTICE.txt` and to the
  `ThirdPartyNoticesTest` constant. A Release simulator build bundles NOTICE, COPYING and COMPONENTS.
- Component scan (nm/strings of the shipped arm64 binary): FFmpeg is the LGPL build (no
  `--enable-gpl`, no libpostproc). x264/x265, libmpeg2, liba52, libdca, FAAD2, libmad, libdvdnav/libdvdread
  and libcddb are absent. **libzvbi 0.2.35 is present** (VLC Teletext decoder). Upstream ships it under
  GPL-2.0-or-later, so it is a possible GPL-only component. G3 must resolve it before distribution.
  Details are in `iosApp/ThirdParty/MobileVLCKit-COMPONENTS.txt`.
- Simulator only: the Release app auto-switched an owned MKV/MPEG-4 channel to compatibility mode.
  The player showed the notice and no PiP/AirPlay buttons. About opened the license and the component text.
  Not verified: physical iPhone, real car, car-window gate with compatibility playback in this build,
  AirPlay audio sync, thermals, App Store validation.

### VLC in Release (P1.1) - size

| Measurement | Value |
|---|---|
| Release simulator `.app`, pre-P1.1 baseline `c9b7568` (`du -sk`) | 50,188 KB |
| Release simulator `.app`, P1.1 (`du -sk`) | 84,952 KB (+34,764 KB) |
| `MobileVLCKit.framework` inside the Release simulator app (`du -sk`) | 35,444 KB |
| Embedded arm64 device binary, unsigned, `tools/embed_vlc.sh` (`stat -f%z`) | 36,064,672 bytes |
| Same binary in the signed Release device archive (`stat -f%z`) | 36,540,992 bytes |
| Release device archive `.app` (`du -sk`) | 71,272 KB |
| App Thinning Size Report, `thinning = iPhone17,1`, development export | 28.1 MB compressed, 72.9 MB uncompressed |

The thinning export used local Apple Development signing only (`method = debugging`). No account
sign-in or App Store upload happened. This is not App Store validation (G4 stays open).

Open owner gates:

- [ ] G1 - LGPL approach: counsel confirms it suffices with App Store signing/FairPlay encryption (LGPL section 10) and whether object files for relinking must also be offered.
- [ ] G2 - Source offer: owner approves the offer text and contact, and decides whether to self-host a copy of the source archive. The offer must cover the complete corresponding source of every bundled LGPL contrib (FFmpeg, libplacebo, FriBidi and the others in `MobileVLCKit-COMPONENTS.txt`), not only VLCKit/libVLC.
- [ ] G3 - Component list: owner confirms `iosApp/ThirdParty/MobileVLCKit-COMPONENTS.txt` is complete and no GPL-only module is in the 3.7.3 binary (now from a binary scan; libzvbi 0.2.35 is a possible GPL-only component, see above; licenses unverified).
- [ ] G4 - App Store validation: owner runs Xcode Organizer "Validate App" on a Release archive (no `PrivacyInfo.xcprivacy` exists today).
- [ ] G5 - Naming: owner confirms the UI says "compatibility mode", About credits VideoLAN, and the "VLC" name/cone is not used in the UI.

## Screen mirroring in Release (P1.2)

Facts (2026-10-19, simulator plus one signed Release device build):

- The extension's ReplayKit error text names the Cast tab ("Open StreamBox's Cast tab while connected to CarPlay and tap the screen mirroring button.") or says "StreamBox stopped screen mirroring."; ReplayKit has no quiet finish, so a deliberate stop shows the second text too.
- Release contains `StreamBoxBroadcast.appex` and App Group `group.com.alicious.streambox.mirroring`; `tools/inspect_release_app.py` was flipped deliberately to require them and to reject the Debug lab symbols.
- A signed Release device build with development profiles succeeded and carried the App Group. Distribution profiles were not tested.
- G1-G5 and the `DISTRIBUTION_APPROVED` archive guard are unchanged; agents never create that file.
- Not verified: real system broadcast sheet and VoiceOver activation; car-window mirroring in a real car; physical A/V offset; the extension's own memory over 30 min; lock/stop/disconnect and gate transitions in the Picanto; sender-app guides (all flagged unverified; store copy lists no app); Android HLS `file:///` segment refusal on a device.

Owner gates:

- OG1: enable the App Group on App IDs `com.alicious.streambox` and `com.alicious.streambox.Broadcast` and refresh Release and distribution profiles. Pending.
- OG2: approve the App Review wording below. Pending.
- OG3: physical acceptance (P1.9) on Ali iPhone and the Picanto. Pending.

App Review wording (DRAFT, pending owner approval, OG2; not submitted):

> Screen mirroring: the user starts an iOS screen broadcast from StreamBox's Cast tab using Apple's broadcast picker. While a CarPlay car is connected, StreamBox shows the broadcast on the car display only when the vehicle appears parked (based on location speed and the car's interface limits); video is hidden immediately otherwise and sound continues. It is meant for passengers and for use while parked. Apps that protect their content (DRM) cannot be mirrored and appear black; StreamBox does not bypass this. Nothing is recorded, stored or uploaded; the microphone is not used.

## Search privacy (P2.4)

Search runs against channel names and imported-video titles already on the device. It does not query
providers, media servers, or remote movie catalogs. Typed text lives in memory only; StreamBox does
not save search history, log the text, or send it to analytics. Search analytics contains only the
phone/car surface and a result-count bucket (`0`, `1-10`, `>10`). This does not change OS keyboard
behavior or a user's third-party keyboard settings.

## Phone browser privacy and compatibility (P2.5)

The iPhone Browser uses a fresh temporary WebKit website data store per presentation. StreamBox
does not save typed address drafts, browser history, page content, cookies or detected video
URLs, and adds no browser analytics. Only explicitly confirmed favorites (page URL and title)
are stored as local app data with the app's existing backup behavior. The save sheet shows the
exact URL, which may include private query parameters. The OS/third-party keyboard's own
behavior is outside this app-level storage policy.

Compatible videos can be selected for the normal StreamBox player. Websites using protected
playback, blob/MediaSource, cross-origin embedded players, or browser-only cookies/headers may
not transfer. The car receives only native-player media behind its existing parked-video gate;
there is no car browser. Playback metadata is the generic “Browser video”. Upload/download,
external-app launch, camera and microphone features are not enabled. Native file-picker denial
uses the iOS18.4+ delegate; older ordinary file-input interactions are suppressed by the page
script, with older OS behavior unverified. No general-purpose secure-sandbox guarantee is made.

Verification status and remaining physical/car/UI checks are recorded in ROADMAP P2.5. Existing
VLC and mirroring distribution owner gates remain unchanged.
