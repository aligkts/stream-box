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

## Local VLC phone and car-window prototype (2026-10-17)

- Recreate the pinned local dependency with `bash tools/setup_vlc_probe.sh` before a Debug iOS build.
- MobileVLCKit 3.7.3 ships in every configuration as of P1.1; see "VLC in Release (P1.1)" below.
- “Try with VLC” is a manual channel experiment on the phone or custom car window. Connection
  transitions and new media return to native playback. The phone stays a remote while car VLC is
  active; both car renderers use the existing video gate. Car VLC picture, gate hide/show and native
  return were seen on the simulator. Physical car validation, PiP, AirPlay and universal codec
  support are not established. The separate format probe passed owned MP4, TS, MKV and HLS samples;
  corrupt-media startup waiting is bounded at 20 seconds in Debug; pause suspends the budget and explicit Retry returns to native playback.
- User-Agent overrides use the public AVURLAsset option on iOS 16+; iOS 15 retains the system default.
- Screen capture is not included. Experiment brief: `docs/superpowers/specs/2026-10-17-screen-mirroring-probe.md`.


### Debug phone mirroring experiment (2026-10-17)

Mirror lab, the ReplayKit upload extension and its App Group are Debug-only prototype components.
Release simulator artifact checked: no broadcast extension, mirroring App Group, ReplayKit or VLC
linkage; Live Activity remains. Do not advertise screen mirroring in this release based on synthetic
preview tests. The owner confirmed initial system capture, other-app floating preview and explicit Stop on Ali iPhone. Physical audio/video timing, remaining lifecycle transitions and sustained device performance are still acceptance gates. The Debug car-window follow-up adds a separate muted layer behind the existing gate and active-scene checks; real vehicle mirroring has not been verified. No release mirroring claim is made.

## VLC in Release (P1.1)

Packaging facts (Task 1, `tools/embed_vlc.sh`, Xcode phase "Embed VLC engine"):

- MobileVLCKit 3.7.3 (VLCKit 319ed2c0, libVLC 79128878) is embedded unmodified as a dynamic framework
  at `Frameworks/MobileVLCKit.framework`, linked via `@rpath`, so it can be replaced by a compatible build.
- The binary is thinned with `lipo` to the build's `ARCHS` (arm64 on device); headers, modules and dSYMs are not shipped.
- `ThirdParty/MobileVLCKit-COPYING.txt` (full LGPL text), `-NOTICE.txt` (exact upstream revisions, source links,
  written offer) and `-COMPONENTS.txt` (bundled libraries) are copied into the app bundle.
- Compliance approach: LGPL 2.1 section 6(b) (separate, replaceable shared library) plus section 6(c)
  (written three-year source offer to alicious.apps@gmail.com, with upstream source links).
- Debug-only mirroring sources and `StreamBoxBroadcast.appex` remain excluded from Release.
- Release distribution (TestFlight/App Store) is blocked until G1 is recorded here.

Open owner gates:

- [ ] G1 - LGPL approach: counsel confirms it suffices with App Store signing/FairPlay encryption (LGPL section 10) and whether object files for relinking must also be offered.
- [ ] G2 - Source offer: owner approves the offer text and contact, and decides whether to self-host a copy of the source archive.
- [ ] G3 - Component list: owner confirms `iosApp/ThirdParty/MobileVLCKit-COMPONENTS.txt` is complete and no GPL-only module is in the 3.7.3 binary (currently generated from upstream, unverified).
- [ ] G4 - App Store validation: owner runs Xcode Organizer "Validate App" on a Release archive (no `PrivacyInfo.xcprivacy` exists today).
- [ ] G5 - Naming: owner confirms the UI says "compatibility mode", About credits VideoLAN, and the "VLC" name/cone is not used in the UI.
