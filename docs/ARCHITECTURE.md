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
- Clear “user-provided content” disclaimer in onboarding + store listing
- HTTPS preferred; allow cleartext only if required for legacy IPTV hosts (Android network security config — deliberate, documented)

## Testing priority

1. `M3uParser` unit tests (commonTest)
2. XTREAM DTO mapping tests
3. Repository fake + use case tests
4. Manual playback on device/simulator

## Explicit exclusions

No EPG stack, no VOD modules, no remote config server unless ROADMAP adds them.
