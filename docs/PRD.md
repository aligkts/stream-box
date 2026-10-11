# StreamBox — Product Requirements Document

**Package:** `com.alicious.streambox`  
**Platforms:** Android + iOS (Compose Multiplatform)  
**Category:** Entertainment / Video  
**Primary language:** English · Secondary: Turkish

## 1. Problem

Users with their own IPTV / M3U subscriptions lack a modern, stable mobile player that:

- Imports playlists quickly (M3U URL or XTREAM credentials)
- Lists channels without jank
- Plays streams via native players (ExoPlayer / AVPlayer)

StreamBox does **not** host or provide content. Users supply their own sources.

## 2. Positioning

> Your playlists. Your player. Nothing hosted by us.

Legal stance: StreamBox is a generic media playlist player. Copyright responsibility for streamed content lies entirely with the user and their provider.

## 3. Goals (v1)

| Goal | Success signal |
|------|----------------|
| Add M3U or XTREAM source in &lt; 60s | First successful play within first session |
| Stable playback | Play success rate &gt; 85% of attempts |
| Clean dark UI | Store screenshots look premium |
| Soft-launch free → paid | Favorites / categories usage justifies paywall |

## 4. Non-goals (v1)

- EPG / TV guide
- VOD / series catalogs (XTREAM VOD deferred)
- Cloud sync / accounts / backend
- Multi-room casting beyond OS share where free (AirPlay route picker and CarPlay video are in scope from Phase 8)
- Screen mirroring, in-car browser
- Content discovery or curated lists

## 5. User flows

### 5.1 Onboarding
1. Value prop + disclaimer (“You provide your own playlist”)
2. CTA: Add Playlist
3. Skip → empty home with Add CTA

### 5.2 Add source
**Option A — M3U URL**
- Name (optional), URL, optional User-Agent
- Fetch → parse → save

**Option B — XTREAM Codes**
- Name, Server URL, Username, Password
- Authenticate → fetch live categories + streams → save

### 5.3 Browse & play
- Home: playlists
- Playlist detail: groups/categories + search + channel list
- Tap channel → fullscreen player
- Favorite toggle on channel

### 5.4 Favorites
- Cross-playlist favorites list
- Soft-launch: unlocked; later may be paywalled

## 6. Feature matrix

| Feature | v1.0 (free soft launch) | v1.1+ (monetization) |
|---------|-------------------------|----------------------|
| Unlimited playlists | ✅ | ✅ |
| M3U URL import | ✅ | ✅ |
| XTREAM live TV | ✅ | ✅ |
| Search + group filter | ✅ | ✅ |
| Native player | ✅ | ✅ |
| Favorites | ✅ (measure) | Likely paywall |
| Category management UX | ✅ (measure) | Likely paywall |
| 2+ XTREAM accounts extras | — | Optional paywall |
| EPG | ❌ | v1.1+ candidate |
| XTREAM VOD/Series | ❌ | Later |
| AirPlay route picker (iOS) | — | ✅ free (Phase 8a) |
| Recently watched | — | ✅ free (Phase 8a, car display first) |
| CarPlay video: browse + play own channels (iOS 26.4+) | — | ✅ free, unlimited (Phase 8a) |
| iPhone as remote for the car session | — | ✅ free (Phase 8b) |
| Receive casts from other apps (DLNA) on the car display | — | 10 free successful casts, then Pro (Phase 8c) |
| Favorites | ✅ | ✅ free (gate removed in Phase 8c) |

## 7. Monetization

**Decided 2026-10-11 (supersedes the favorites/categories paywall candidates below for the CarPlay release):** playing your own channels, including on the car display, is free and unlimited. Receiving casts from other apps is free for 10 successful casts, then requires **Pro**, a one-time purchase. The paywall and RevenueCat are activated in Phase 8c.

The cast counter runs from the first release that includes the receiver; blocking starts only when `PAYWALL_ENABLED` is turned on, so users who already used their 10 casts are asked for Pro on their next cast.

CarPlay video is shown only in supported vehicles and is subject to the system's playback policy; never describe it as watching while driving.

Earlier soft-launch notes:

- Soft launch: **fully free for 1–2 weeks**
- Instrument analytics: add source, parse success, play success/fail, favorite taps, category usage
- Then enable: **$1.49/mo** or **$7.99 lifetime** for the highest-usage premium candidates
- Billing: RevenueCat (Android Play Billing + StoreKit)

## 8. Analytics events (minimum)

- `onboarding_completed`
- `playlist_add_started` / `playlist_add_succeeded` / `playlist_add_failed`
- `source_type` = `m3u` | `xtream`
- `channel_play_started` / `channel_play_succeeded` / `channel_play_failed`
- `favorite_toggled`
- `search_used`

Provider TBD (Firebase Analytics or TelemetryDeck — decide at instrumentation task).

## 9. Acceptance criteria (v1 ship)

- [ ] User can add M3U URL and see channels
- [ ] User can add XTREAM live and see categories/channels
- [ ] Channel opens in in-app player (Android + iOS)
- [ ] Favorites persist locally
- [ ] EN + TR strings for all user-facing UI
- [ ] Store privacy policy + disclaimer ready
- [ ] No backend dependency

## 10. Out of scope reminders for agents

Do not add EPG, VOD, accounts, or server sync unless ROADMAP explicitly opens that item.
