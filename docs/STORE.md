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

## Permissions

- Android: INTERNET; possibly FOREGROUND_SERVICE only if background play is added later (not v1)
- iOS: network; ATS exceptions only if justified for HTTP streams

## Screenshot checklist (capture from final UI)

Phone frames (6.7" / 6.1" Android + 6.7" iPhone):

1. Onboarding — brand + disclaimer
2. Home empty state — “Add Source”
3. Add Source — M3U tab filled
4. Channel list — categories + search
5. Player — live playback (use a legal test stream)
6. Favorites — at least one starred channel
7. Settings — privacy row visible

Do **not** show third-party logos as if StreamBox owns the content.

## Soft launch / closed testing

### Android — Internal testing

```bash
./gradlew :androidApp:assembleRelease   # or bundleRelease for Play
```

1. Play Console → Internal testing track
2. Upload AAB/APK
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
