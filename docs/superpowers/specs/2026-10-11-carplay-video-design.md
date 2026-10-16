# CarPlay Video — Design (Phase 8a: car display)

**Date:** 2026-10-11
**Status:** Awaiting review
**Scope of this spec:** Phase 8a only. Phases 8b and 8c get their own specs.

## 1. Goal

Let StreamBox users browse their channels and watch them on the CarPlay display, using Apple's
official CarPlay video app category (`com.apple.developer.carplay-video`). Ships as an update to the
live app.

Success means: with an iPhone on iOS 26.4+ connected to a car that reports video support, the user
opens StreamBox on the car display, picks a channel from Channels, Favorites, or Recent, and it plays
on the car display without touching the phone.

## 2. Release plan

One App Store update containing three sub-projects, built in this order:

| Phase | Content | Spec |
|-------|---------|------|
| 8a | Car display: browse and play | This document |
| 8b | iPhone as remote for the car session | Separate |
| 8c | DLNA receiver ("cast from other apps") + paywall activation | Separate |

Decisions already made that later phases depend on:

- **Paywall model:** playing your own channels on the car display is free and unlimited. Receiving
  casts from other apps is free for 10 successful casts, then requires Pro. Pro is a one-time
  purchase. Nothing is gated in 8a; RevenueCat wiring happens in 8c.
- **Out of scope for the whole release:** screen mirroring, in-car browser, software decoder
  (VLCKit-style), EPG, VOD.

## 3. Constraints

- iOS only. Android behaviour does not change, apart from the shared playback refactor in §5.2.
- Deployment target stays iOS 15.3. All CarPlay code is gated on iOS 26.4 availability.
- The car display must be fully usable on its own. The CarPlay Entitlement Addendum (§3.1) forbids
  requiring interaction with the iPhone while in CarPlay mode.
- Whether video is shown is decided by the system and the vehicle, not by the app. StreamBox never
  tries to present video when the session disallows it, and no store copy or in-app text promises
  playback while driving.
- Only streams AVPlayer can open will play. Unsupported streams show an error.
- Never log XTREAM passwords or stream URLs that contain credentials.
- EN primary, TR secondary for every new string.

## 4. Approach

Thin Swift CarPlay layer in `iosApp`, backed by the existing shared Kotlin code for data and playback.

Rejected alternatives:

- **All Kotlin/Native:** the iOS 26.4 CarPlay APIs may not be present in the Kotlin platform
  bindings yet, and registering scene delegates from Kotlin is awkward.
- **All Swift, reading SQLite directly:** duplicates repository logic and schema knowledge.

## 5. Components

### 5.1 `CarPlaySceneDelegate` (Swift, `iosApp/iosApp/CarPlay/`)

Owns the CarPlay scene lifecycle. On connect it builds the root tab bar and hands the
`CPInterfaceController` to `CarPlayBrowser`. On disconnect it tears down observers.

Depends on: `CarCatalog`, `PlaybackSession`.

### 5.2 `PlaybackSession` (Kotlin, `commonMain/player/`)

A Koin singleton that owns the single `StreamPlayer` for the process. Today each player screen
creates its own player through `StreamPlayerFactory`; that changes so the phone UI and the car UI
drive the same playback.

Interface:

- `state: StateFlow<PlaybackState>` — forwarded from the player.
- `current: StateFlow<Channel?>` — the channel being played.
- `play(channelId: String, queue: List<String>)` — starts a channel; `queue` is the ordered list of
  channel ids it was picked from, used for next/previous.
- `next()`, `previous()`, `togglePlayPause()`, `stop()`.

`PlayerViewModel` is refactored to use `PlaybackSession` instead of creating a player. Leaving the
phone player screen no longer releases the player while a CarPlay scene is connected.

### 5.3 `CarCatalog` (Kotlin, `iosMain/carplay/`)

A callback-based facade over `PlaylistRepository` so Swift does not consume Kotlin Flows directly.

- `observePlaylists(onChange) -> Cancellable`
- `observeCategories(playlistId, onChange) -> Cancellable`
- `observeChannels(playlistId, categoryId, onChange) -> Cancellable`
- `observeFavorites(onChange) -> Cancellable`
- `observeRecents(onChange) -> Cancellable`

Channels with no category are exposed under a synthetic "Other" category.

### 5.4 Recently watched (Kotlin + SQLDelight)

New table:

```sql
CREATE TABLE recent_channel (
  channel_id TEXT NOT NULL PRIMARY KEY,
  last_watched_at INTEGER NOT NULL
);
```

- Schema version goes from 1 to 2 with migration `1.sqm`. This is the first migration on a shipped
  database; existing playlists, channels, and favorites must survive it.
- A row is written when playback of a channel reaches `Playing`, from either the phone or the car.
- At most 50 rows are kept; older rows are pruned on write.
- Rows are deleted with their playlist. Rows whose channel no longer exists after a refresh are
  excluded by the join and pruned on the next write.
- `PlaylistRepository` gains `observeRecents()` and `markWatched(channelId)`.

Recents are shown on the car display in 8a. A phone-side Recent section is not part of this phase.

### 5.5 `CarPlayBrowser` (Swift)

Builds and updates the templates.

- Root: `CPTabBarTemplate` with three `CPListTemplate` tabs — Channels, Favorites, Recent.
- Channels tab: playlists → categories → channels. With exactly one playlist, the tab opens directly
  on its categories.
- Each channel is a `CPListItem` with name, logo, and a `CPPlaybackConfiguration` whose preferred
  presentation is `.video` and action is `.play`.
- Selecting a channel calls `PlaybackSession.play(channelId, queue)` with the visible list as the
  queue, then completes the item handler.
- Lists longer than `CPListTemplate.maximumItemCount` are truncated; the section header reads
  "Showing first N of M".
- Logos load asynchronously with a placeholder and an in-memory cache; a failed logo keeps the
  placeholder.
- Empty states: no playlists → "Add a playlist on your iPhone"; no favorites / no recents → a
  one-line explanation.

### 5.6 Audio fallback and Now Playing (Swift)

- `MPNowPlayingInfoCenter` is updated with channel name, playlist name, and logo.
- `MPRemoteCommandCenter` handles play, pause, next, previous through `PlaybackSession`.
- When the session does not support video (`supportsVideoPlayback == false`) or the system withholds
  video, playback continues as audio and `CPNowPlayingTemplate.shared` is shown.

### 5.7 AirPlay button on the phone player

An `AVRoutePickerView` is added to the player chrome next to the PiP button, through an
`expect`/`actual` composable that renders nothing on Android. `allowsExternalPlayback` is set
explicitly on the AVPlayer. Apple requires CarPlay video apps to support AirPlay video.

### 5.8 Project configuration

- `iosApp/iosApp/iosApp.entitlements` with `com.apple.developer.carplay-video`, referenced from the
  build settings.
- `Info.plist`: `UIApplicationSupportsMultipleScenes = true` and a
  `CPTemplateApplicationSceneSessionRoleApplication` scene configuration pointing at
  `CarPlaySceneDelegate`. The phone scene keeps using the SwiftUI `WindowGroup`.
- Car-side strings live in an `iosApp` string catalog with EN and TR.

## 6. Data flow

1. Car connects → `CarPlaySceneDelegate` builds tabs → `CarPlayBrowser` subscribes to `CarCatalog`.
2. Repository changes (import, refresh, favorite toggle on the phone) → `CarCatalog` callback →
   the affected list template's sections are updated in place.
3. User selects a channel → `PlaybackSession.play` → shared AVPlayer starts → on `Playing`,
   `markWatched` runs → Recent updates.
4. Vehicle withdraws video → system switches to audio → Now Playing template is shown; playback
   does not restart.

## 7. Error handling

| Situation | Behaviour |
|-----------|-----------|
| Stream fails to start or errors mid-play | `CPAlertTemplate`: "Can't play this channel", with Retry and Close |
| No network | Same alert, with the existing user-facing network message |
| Car does not support video | Channels still play as audio; no error |
| Playlist deleted on phone while browsing it in the car | Car pops back to the Channels root |
| iOS below 26.4 | StreamBox does not appear on the car display; the phone app behaves as today |

Messages reuse `UserFacingErrors` wording where one exists.

## 8. Analytics

- `carplay_connected` (`video_supported`: bool)
- `carplay_play_started` (`source`: channels | favorites | recent)
- Existing `channel_play_succeeded` / `channel_play_failed` gain `surface`: phone | car

No URLs or credentials in any event.

## 9. Verification spike (first implementation step)

The SDK headers define `CPSessionConfiguration.supportsVideoPlayback` and
`CPPlaybackConfiguration`, but do not state how the app's video output reaches the car display.

Before building the browser, a throwaway spike in the CarPlay Simulator answers one question: after
a list item with `.video` presentation is selected and the app's AVPlayer starts, does the system
present the video on the car display by itself?

- If yes: proceed with this design unchanged.
- If an extra step is required (for example a specific player or route configuration): stop, update
  §5.2 and §5.6, and get the change reviewed before continuing.

The spike also confirms that CarPlay Simulator runs the video scene without the approved
entitlement profile.

## 9a. Verification results (2026-10-11, Xcode 26.5 simulator)

- The car scene, browser, Now Playing, remote commands, error alert, and live updates work with the
  audio entitlement on a car that reports no video support.
- Not answered: whether video appears on the car display with no extra code. The simulator's vehicle
  reports `supportsVideoPlayback == false`.
- Changes to this spec that follow from the findings:
  - §5.5: presentation is `.video` only when the session supports video; otherwise `.audio`, and the
    Now Playing template is pushed. This is required, not a fallback: video items are inert otherwise.
  - §5.8: the scene configuration needs `UISceneClassName`; the app delegate routes the CarPlay role.
    Simulator builds use a separate entitlements file (audio + multicast).
  - §7: the error alert shows Retry and Close only where two actions are allowed, otherwise Close;
    closing it leaves Now Playing.
  - The audio entitlement is requested in addition to video so the app appears in every CarPlay car.
  - A fourth tab, Cast, hosts the DLNA receiver (Phase 8c).

## 9b. Entitlement decision (2026-10-16)

Apple granted both CarPlay entitlements and stated that combining them in one app is not supported;
the Audio entitlement covers apps that mix audio and video. StreamBox therefore ships with
`com.apple.developer.carplay-audio` only. This supersedes §1 and §3 where they name
`com.apple.developer.carplay-video`. Item presentation is unchanged: video where the session supports
it, audio otherwise.

## 9c. Car window decision (2026-10-16)

Supersedes §9b. The product owner chose to ship both entitlements, accepting that Apple called the
combination unsupported. With both, iOS connects a `UIWindowScene` (role
`UIWindowSceneSessionRoleCarPlay`) to the car display, and StreamBox draws its own interface there,
including video on cars that report no video support. Video is shown only while `ParkGate` reports
the car parked (see ARCHITECTURE.md, "Car window"); otherwise audio only. The template scene stays
declared as a fallback. The App Review note describes this plainly and does not claim Apple approval.

## 10. Testing

- **Unit (commonTest):** recents write / cap at 50 / prune / delete-with-playlist; `PlaybackSession`
  next and previous at queue boundaries; "Other" category grouping.
- **Migration:** a version-1 database with playlists and favorites opens under version 2 with all
  rows intact and an empty `recent_channel`.
- **Regression (manual, phone and Android):** play, PiP, favorites, and playlist refresh behave as
  before the `PlaybackSession` refactor.
- **CarPlay Simulator (manual):** connect, browse all three tabs, play, next/previous, truncation
  header on a large playlist, empty states, error alert, video-unavailable fallback to Now Playing,
  live update when a favorite is toggled on the phone.
- **Real vehicle:** after Apple approves the entitlement.

## 11. Documentation changes

- `docs/ROADMAP.md`: add Phase 8 with 8a, 8b, 8c and move "Current focus" to 8a.
- `docs/PRD.md`: add CarPlay video to the feature matrix and record the paywall model from §2.
- `docs/ARCHITECTURE.md`: add `PlaybackSession`, `CarCatalog`, and the `iosApp/CarPlay` layer.
- `docs/MIGRATIONS.md`: schema version 2.

## 12. Not in this phase

Phone-as-remote UI (8b), DLNA receiver and cast counter (8c), RevenueCat activation (8c), search on
the car display, a phone-side Recent section, software decoding, in-car browser, screen mirroring.
