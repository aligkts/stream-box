# P2.2 Jellyfin & Emby Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a Jellyfin or Emby server as a source, so the user can browse it, play its movies and episodes in order, and have resume points synced, on the phone and in the car window.

**Architecture:**
- **Source type.** A new source type `MEDIA_SERVER` is stored in the existing `playlist` table (new nullable columns). Only the server's access token is kept, in the Keychain on iOS and the Android Keystore on Android. The password is never stored.
- **Client.** One commonMain Ktor client (`MediaServerApi`) speaks the API that Jellyfin and Emby share. The two servers differ only in their auth header names and the stream URL's key parameter.
- **Playback.** Playback goes through `PlaybackSession` like the user's own videos: a direct-play URL, then the compatibility engine, then an HLS transcode URL as the last candidate. Resume starts from the server's position, and progress is reported back while playing.

**Tech Stack:**
- Kotlin Multiplatform, Compose Multiplatform, Koin, SQLDelight (schema v5 → v6)
- Ktor 3.4.3 (+ `ktor-client-mock` for tests)
- iOS Security framework (Keychain) via Kotlin/Native
- Android Keystore (AES/GCM)
- SwiftUI car window

**Spec:** `docs/superpowers/plans/2026-10-17-cartv-parity.md`, row P2.2: "New source type `MEDIA_SERVER`: login (server URL, user, password → access token in Keychain), libraries → series → seasons → episodes, ordered episodes, resume position synced to the server, direct play with transcode fallback URL."

## Global Constraints

Copied from the master plan:

- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video only while `ParkGate.videoAllowed` is true; every new car renderer uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`).
- New strings English only; the language pass is P3.6.

For this plan:

- **Credentials and logging:**
  - Never log, print, add to analytics or put in an error message any of the following: the media-server password, access token, user id, server URL, or a stream URL (stream URLs carry the token).
  - Analytics may carry only `source_type = media_server`.
  - The password lives only in the add-source and sign-in-again form state. It is cleared after each attempt and never written to the database, settings or secret storage.
  - Only the access token is stored, under the secret key `media_server_token:<playlistId>`. It is removed when the source is removed.
- **Accounts:** no account creation. StreamBox only signs in to accounts that already exist.
- **Testing:** use only the repo's own fake server (`tools/fake_media_server.py`, Task 8) on `127.0.0.1`. Use its fixture user (`demo` / the password in that file). Never sign in to a real or public Jellyfin/Emby server, including demo servers.
- **Strings:** new user-facing strings go in `shared/src/commonMain/composeResources/values/strings.xml` only, with no `values-tr` entry. Car-window Swift strings are literals, as in `CarWindowViews.swift`.
- **Swift and Xcode project:** new Swift code goes into the existing `CarWindowViews.swift` and `CarWindowModel.swift`, so `project.pbxproj` stays unchanged. New Kotlin files are fine.
- **Commands:**
  - Shared tests: `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`. There is no Android host-test task.
  - Android: `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
  - iOS Debug: `DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator -destination 'id=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37' -derivedDataPath build/ios-dd build` → `** BUILD SUCCEEDED **`.
  - iOS Release: the same with `-configuration Release -derivedDataPath build/ios-dd-release`.
  - Packaging and inspection (must stay green): `python3 tools/test_vlc_packaging.py`, `python3 tools/test_mirror_packaging.py`, `python3 tools/inspect_release_app.py <Release .app>`.
  - Simulator UDID `F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37`; Android emulator AVD `Medium_Phone_API_36.1`, with `adb reverse tcp:8096 tcp:8096` so the app reaches the fake server at `http://127.0.0.1:8096`.
- **Commits:** messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Decisions (each with its reason)

1. **One client for both servers.**
   - Both servers answer `GET /System/Info/Public`. `ProductName` containing "Jellyfin" means `JELLYFIN`, "Emby" means `EMBY`; anything else is "not a media server".
   - The server type is detected, not chosen by the user. Reason: users often do not know which server they run, and one form is simpler.
2. **Auth headers.**
   - Every request sends both `Authorization` and `X-Emby-Authorization`, with the same value: `MediaBrowser Client="StreamBox", Device="<platform model>", DeviceId="<installId>", Version="<app version>"`.
   - Once signed in, the value gets `, Token="<token>"` appended and `X-Emby-Token: <token>` is added as well.
   - Reason: Jellyfin 10.11 prefers `Authorization`, while Emby reads the `X-Emby-*` headers. Sending both keeps one code path.
   - `installId` is a random id stored once in settings under `media_server_device_id`.
3. **Stream URLs carry the token as a query parameter:** `ApiKey` for Jellyfin, `api_key` for Emby. Reason: AVPlayer, VLC and Media3 cannot be relied on to send custom headers.
   - Direct: `{base}/Videos/{id}/stream?static=true&{key}={token}`.
   - Transcode: `{base}/Videos/{id}/master.m3u8?MediaSourceId={id}&VideoCodec=h264&AudioCodec=aac&TranscodingMaxAudioChannels=2&SegmentContainer=ts&DeviceId={installId}&PlaySessionId={psid}&{key}={token}`.
   - Unverified against real servers until the owner checks; this is recorded in the docs.
4. **Browsing uses one call:**
   - `GET /Users/{userId}/Items?ParentId={id}&Fields=UserData,RunTimeTicks&EnableImages=false&StartIndex={n}&Limit=100`.
   - `SortBy` is `ParentIndexNumber,IndexNumber,SortName` for a season and `SortName` otherwise.
   - The root list is `GET /Users/{userId}/Views`. "Continue watching" is `GET /Users/{userId}/Items/Resume?Limit=20&Fields=UserData,RunTimeTicks`.
   - Reason: series → seasons and season → episodes are plain parent/child lists on both servers, so one call covers libraries, folders, series and seasons.
   - Episodes are also sorted on the client by (season number, episode number, name), so the order stays right even if a server ignores `SortBy`.
5. **Time units.** The server uses ticks: 10,000 ticks = 1 ms.
6. **Playback reuses the local-video path.**
   - `ExternalMedia` gains `serverItemId`. A server item resumes like an own video, with the same `pendingSeekMillis` and `resumeFrom` rules.
   - Its candidates are `[direct, transcode]`, and recovery treats it like a channel with two candidates: native, then compatibility on direct, then transcode.
   - Next and previous move through the list the item was started from (the season's episodes, or a library's playable items).
   - Reason: no new engine logic, and the candidate and compatibility rules are already tested.
7. **Progress reporting.** The session reports through a small interface (`ServerProgressReporter`) that makes no network calls itself.
   - `POST /Sessions/Playing` at start, `/Sessions/Playing/Progress` every 10 s and on pause, `/Sessions/Playing/Stopped` on leave.
   - Each body carries `ItemId`, `PositionTicks`, `IsPaused` and `PlaySessionId`.
   - Failures are dropped silently, and nothing is logged.
   - Reason: playback must never wait for the server or fail because of it.
8. **Expired token.** A 401 while browsing shows "Sign in again" with a password field for the same source. Signing in again replaces the token. Reason: users should not have to remove and re-add a server.
9. **Remove.**
   - Removing the source (the existing delete on Home) calls `POST /Sessions/Logout` (best effort, 5 s timeout).
   - It then deletes the secret and the playlist row, in that order: the token is never left behind.
10. **Media-server sources hold no channels.**
    - They are left out of channel browsing: the Home channel counts, the car window Channels tab, the CarPlay template browser, refresh-all and the health check.
    - They open the new Library screen instead.
11. **Car window.**
    - A "Library" tab appears only when at least one media-server source exists. It drills down server → (Continue watching | libraries) → … → playable items, using the existing large car rows.
    - Video only plays inside the existing `if gate.videoAllowed` player.
    - The CarPlay template UI (`CarPlayBrowser`) is not extended; that is for P3.1.
12. **http warning.** If the URL is `http://`, the add form shows "This connection isn't encrypted. Use it only on your home network." Reason: the password travels in clear.

## Review Focus

- **Token leaking into logs or errors.** A stream URL or request URL ends up in an exception message, for example a Ktor error shown in the UI. Expected: user-facing errors are fixed texts. Covered by the `MediaServerErrorTextTest` (Task 3) and the grep gate (Task 8).
- **Password kept after a failed sign-in.** The user goes back and re-opens the form. Expected: the field is empty and nothing is persisted. Covered by `AddMediaServerUseCaseTest.passwordNeverStored` and `AddSourceViewModel` test (Task 5).
- **Server URL typed loosely.** For example ` 192.168.1.5:8096/ `, `http://host:8096/web/index.html` or `https://host/jellyfin/`. Expected: whitespace and a trailing `/web…` are trimmed, a path base such as `/jellyfin` is kept, and a missing scheme becomes `http://`. Covered by `MediaServerUrlsTest.normalizesBaseUrl` (Task 3).
- **Library larger than one page** (for example 1,500 movies). Expected: "Load more" appends the next 100 and no item is shown twice. Covered by `MediaLibraryViewModelTest.loadMoreAppendsNextPage` (Task 6).
- **Episode list out of order, or with specials (season 0) and missing numbers.** Expected: sorted by season, then episode, then name, with unnumbered items last; next/previous follow that order. Covered by `MediaNodeOrderTest` (Task 3) and `ServerPlaybackTest.nextFollowsEpisodeOrder` (Task 4).

---

### Task 1: Secret storage

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/SecretStore.kt`
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/platform/KeychainSecretStore.kt`
- Create: `shared/src/androidMain/kotlin/com/alicious/streambox/platform/KeystoreSecretStore.kt`
- Modify: the iOS and Android platform Koin modules (where `DatabaseDriverFactory` is bound) to bind `SecretStore`
- Modify: `shared/src/iosTest/kotlin/com/alicious/streambox/di/KoinGraphTest.kt` (bind `InMemorySecretStore` in the test module if the graph needs it)
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/platform/InMemorySecretStoreTest.kt`, `shared/src/iosTest/kotlin/com/alicious/streambox/platform/KeychainSecretStoreTest.kt`

**Interfaces:**
- Produces:
  - `interface SecretStore { fun get(key: String): String?; fun set(key: String, value: String); fun remove(key: String) }`
  - `class InMemorySecretStore : SecretStore` (commonMain; used by tests)
  - `fun mediaServerTokenKey(playlistId: String): String = "media_server_token:$playlistId"`

- [ ] **Step 1: Write the failing tests.**
  - `InMemorySecretStoreTest.setGetRemove`: after set, `get` returns the value; after remove, it is `null`.
  - `KeychainSecretStoreTest`:
    - `roundTrip`: set "a", get == "a"; set "b" on the same key, get == "b"; remove, get == null.
    - `keysAreIndependent`.
    - Use keys prefixed `test:` and remove them in `@AfterTest`.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*SecretStore*'`.** Expected: FAIL, because the classes do not exist yet.
- [ ] **Step 3: Implement the stores.**
  - **iOS:** `KeychainSecretStore(service = "com.alicious.streambox.secrets")` uses `kSecClassGenericPassword`, keyed by `kSecAttrAccount = key`, with `kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`. Set means delete, then add.
  - **Android:** `KeystoreSecretStore(context)` uses an AES-256 key `streambox_secrets` in the `AndroidKeyStore` and `AES/GCM/NoPadding` (12-byte IV prepended). Values are stored Base64-encoded in private SharedPreferences `streambox_secrets`. A value that fails to decrypt reads as `null` and is removed.
  - **Fallback:** if the simulator test binary gets `errSecMissingEntitlement` (-34018), keep the test but mark it with a clear skip that names that status. Verify the store in the app in Task 8, and say so in the report.
- [ ] **Step 4: Run the same command.** Expected: PASS, or the documented skip. Then run `./gradlew :androidApp:assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** with the message `feat(platform): secret storage in Keychain and Android Keystore (P2.2)`.

### Task 2: Media-server source in storage, kept out of channel browsing

**Files:**
- Create: `shared/src/commonMain/sqldelight/com/alicious/streambox/db/migrations/5.sqm`
- Modify:
  - `domain/model/SourceType.kt`, `domain/model/Playlist.kt`
  - `db/Playlist.sq`, `db/StreamBoxSchema.sq` (if the table is defined there)
  - `data/local/Mappers.kt`, `data/repository/SqlDelightPlaylistRepository.kt`
  - `domain/playlist/RefreshAllPlaylistsUseCase.kt`, `domain/playlist/ChannelHealthChecker.kt`
  - `presentation/components/StreamBoxUi.kt` (badge)
  - `shared/src/iosMain/.../carplay/CarCatalog.kt` (`observePlaylists`)
  - `iosApp/iosApp/CarPlay/CarPlayBrowser.swift` (only if it reads playlists other than through `CarCatalog.observePlaylists`)
- Test: `shared/src/commonTest/.../data/MediaServerPlaylistStorageTest.kt`; the existing migration test file (add `migrate5to6`)

**Interfaces:**
- Produces:
  - `enum class SourceType { M3U, XTREAM, MEDIA_SERVER }`
  - `enum class MediaServerKind { JELLYFIN, EMBY }`
  - `Playlist` gains `mediaServerKind: MediaServerKind? = null`, `mediaServerUrl: String? = null`, `mediaServerUserId: String? = null`, `mediaServerUserName: String? = null`
  - Columns: `media_server_kind TEXT`, `media_server_url TEXT`, `media_server_user_id TEXT`, `media_server_user_name TEXT` (all nullable)
  - `CarCatalog.observePlaylists` emits channel sources only. New: `CarCatalog.observeMediaServers(onChange: (List<Playlist>) -> Unit): Cancellable`

- [ ] **Step 1: Write the failing tests.**
  - `MediaServerPlaylistStorageTest.roundTrip`: upsert a `MEDIA_SERVER` playlist with kind `EMBY`, url, userId and userName; `getPlaylist` returns equal fields, and `xtreamPassword == null`.
  - `migrate5to6_keepsPlaylistsAndAddsMediaServerColumns`: insert an M3U playlist at v5, migrate, read it back unchanged, and check the new columns are null.
  - `refreshAllSkipsMediaServers`: the refresh use case makes no network call and leaves no error for a `MEDIA_SERVER` playlist.
  - `healthCheckSkipsMediaServers`.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*MediaServerPlaylist*' --tests '*Migration*' --tests '*RefreshAll*' --tests '*ChannelHealth*'`.** Expected: FAIL to compile, because `MEDIA_SERVER` is unknown.
- [ ] **Step 3: Implement the storage.**
  - Add the columns via `ALTER TABLE playlist ADD COLUMN …` (four statements) and extend the insert/update queries.
  - Refresh and health use `when` / filters that skip `MEDIA_SERVER`.
  - The badge text is "JELLYFIN" or "EMBY", from `mediaServerKind`.
  - `observePlaylists` in `CarCatalog` filters `sourceType != MEDIA_SERVER`; `observeMediaServers` is the complement.
- [ ] **Step 4: Run the same tests, then the full shared tests and the Android and iOS Debug builds.** Expected: all pass.
- [ ] **Step 5: Commit** with the message `feat(sources): media-server source type in storage, left out of channel browsing (P2.2)`.

### Task 3: Media-server API client

**Files:**
- Modify: `gradle/libs.versions.toml` (add `ktor-client-mock = { module = "io.ktor:ktor-client-mock", version.ref = "ktor" }`), `shared/build.gradle.kts` (commonTest dependency)
- Create:
  - `shared/src/commonMain/kotlin/com/alicious/streambox/data/mediaserver/MediaServerApi.kt`
  - `data/mediaserver/MediaServerDtos.kt`
  - `data/mediaserver/MediaServerUrls.kt`
  - `domain/mediaserver/MediaNode.kt`
- Test: `shared/src/commonTest/.../data/mediaserver/MediaServerApiTest.kt`, `MediaServerUrlsTest.kt`, `MediaNodeOrderTest.kt`, `MediaServerErrorTextTest.kt`

**Interfaces:**
- Produces:
  - Connection and node types:
    - `data class MediaServerConnection(val kind: MediaServerKind, val baseUrl: String, val userId: String, val token: String, val deviceId: String)`. Its `toString()` must not include the token; override it to show only the kind.
    - `enum class MediaNodeKind { LIBRARY, FOLDER, SERIES, SEASON, EPISODE, MOVIE, VIDEO }`
    - `data class MediaNode(val id: String, val name: String, val kind: MediaNodeKind, val playable: Boolean, val positionMillis: Long, val durationMillis: Long, val seasonNumber: Int?, val episodeNumber: Int?, val seriesName: String?)`
    - `val MediaNode.subtitle: String?`: "S1 · E3" for episodes with numbers, otherwise null.
  - `fun orderForPlayback(nodes: List<MediaNode>): List<MediaNode>`: playable items sorted by (season ?: MAX, episode ?: MAX, name).
  - `class MediaServerApi(httpClient: HttpClient, appVersion: String, deviceName: String)`:
    - `suspend fun publicInfo(baseUrl: String): MediaServerInfo` (`data class MediaServerInfo(val kind: MediaServerKind, val serverName: String)`); throws `NotAMediaServerException`.
    - `suspend fun authenticate(baseUrl: String, kind: MediaServerKind, deviceId: String, username: String, password: String): MediaServerAuth` (`data class MediaServerAuth(val userId: String, val userName: String, val token: String)`, `toString` without the token).
    - `suspend fun libraries(c: MediaServerConnection): List<MediaNode>`
    - `suspend fun continueWatching(c: MediaServerConnection): List<MediaNode>`
    - `suspend fun children(c: MediaServerConnection, parent: MediaNode, startIndex: Int): MediaPage` (`data class MediaPage(val items: List<MediaNode>, val total: Int)`)
    - `suspend fun reportStart(c, itemId: String, positionMillis: Long, playSessionId: String)`
    - `suspend fun reportProgress(c, itemId: String, positionMillis: Long, paused: Boolean, playSessionId: String)`
    - `suspend fun reportStopped(c, itemId: String, positionMillis: Long, playSessionId: String)`
    - `suspend fun logout(c)`
    - Errors: `MediaServerHttpException(code: Int)` (message `"Media server HTTP $code"` only), `NotAMediaServerException`.
  - `object MediaServerUrls`:
    - `fun normalizeBaseUrl(input: String): String?`: null when it cannot be a URL.
    - `fun direct(c: MediaServerConnection, itemId: String): String`
    - `fun transcode(c: MediaServerConnection, itemId: String, playSessionId: String): String`
  - `fun mediaServerErrorText(e: Throwable, duringSignIn: Boolean = false): MediaServerError`, with `enum class MediaServerError { WRONG_CREDENTIALS, NOT_A_SERVER, UNREACHABLE, SIGN_IN_AGAIN, FAILED }`. The UI maps these to fixed strings.
  - Item `Type` → kind: `CollectionFolder`/`UserView` → LIBRARY, `Folder`/`BoxSet` → FOLDER, `Series` → SERIES, `Season` → SEASON, `Episode` → EPISODE, `Movie` → MOVIE, `Video`/`MusicVideo` → VIDEO. Other types are dropped. EPISODE, MOVIE and VIDEO are playable.

- [ ] **Step 1: Write the failing tests** (use Ktor `MockEngine` capturing requests).
  - **`MediaServerApiTest`:**
    - `publicInfoDetectsJellyfinAndEmby`: ProductName "Jellyfin Server" → JELLYFIN; "Emby Server" → EMBY; "Plex" → `NotAMediaServerException`.
    - `authenticatePostsCredentialsInBodyOnly`: POST `/Users/AuthenticateByName`; body JSON has `Username` and `Pw`; the URL contains neither; both auth headers contain `Client="StreamBox"` and `DeviceId="dev1"`.
    - `signedInRequestsCarryToken`: `Authorization` ends with `Token="tok"` and `X-Emby-Token == "tok"`.
    - `childrenOfSeasonSortsByEpisode`: for a SEASON parent, `SortBy=ParentIndexNumber,IndexNumber,SortName`, `ParentId=<id>`, `StartIndex=100`, `Limit=100`.
    - `ticksBecomeMillis`: `RunTimeTicks=72_000_000_000` → 7_200_000 ms; `UserData.PlaybackPositionTicks=600_000_000` → 60_000.
    - `unknownTypesDropped`.
    - `http401Throws`: `MediaServerHttpException(401)`.
  - **`MediaServerUrlsTest`:**
    - `normalizesBaseUrl`: `" 192.168.1.5:8096/ "` → `http://192.168.1.5:8096`; `http://host:8096/web/index.html` → `http://host:8096`; `https://host/jellyfin/` → `https://host/jellyfin`; `""` → null; `"ftp://x"` → null.
    - `directUsesKindKeyName`: Jellyfin → `ApiKey=tok`, Emby → `api_key=tok`, and both contain `static=true`.
    - `transcodeIsHls`: path ends `/master.m3u8`, has `MediaSourceId=<id>`, `PlaySessionId=ps1`, `DeviceId=dev1`.
  - **`MediaNodeOrderTest.ordersSeasonsEpisodesAndUnnumberedLast`:** input S2E1, S1E2, S0E1, S1E1, unnumbered "Bonus" → S0E1, S1E1, S1E2, S2E1, Bonus.
  - **`MediaServerErrorTextTest`:** 401 from authenticate → WRONG_CREDENTIALS; 401 from browsing → SIGN_IN_AGAIN; `NotAMediaServerException` → NOT_A_SERVER; IO/timeout → UNREACHABLE. No mapped value carries the exception message.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*MediaServer*' --tests '*MediaNode*'`.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.**
  - `MediaServerApi` takes the shared `HttpClient`, with JSON `ignoreUnknownKeys`.
- [ ] **Step 4: Run the same tests, then the full shared tests.** Expected: PASS.
- [ ] **Step 5: Commit** with the message `feat(mediaserver): Jellyfin/Emby client, URLs and episode order (P2.2)`.

### Task 4: Server items in the playback session

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/player/ServerPlayback.kt`
- Modify: `player/PlaybackSession.kt` (constructor gets `serverProgress: ServerProgressReporter? = null`; new `playServerItem`; `ExternalMedia.serverItemId`; `step()`, `recover()`, `onExternalState()`, position job and leave handling), `player/EngineRecoveryPolicy.kt` (`RecoveryMedia.ServerItem` behaves like `Channel` for candidates and like `LocalVideo` for resume)
- Test: `shared/src/commonTest/.../player/ServerPlaybackTest.kt`

**Interfaces:**
- Consumes: none from Tasks 1–3 (URLs arrive pre-built in the entries).
- Produces:
  - `data class ServerEntry(val playlistId: String, val itemId: String, val title: String, val startMillis: Long, val durationMillis: Long, val playSessionId: String, val candidates: List<String>)`, with `toString` omitting the candidates. The caller generates `playSessionId` (`util/Ids.kt`) and builds `candidates = [MediaServerUrls.direct(c, id), MediaServerUrls.transcode(c, id, playSessionId)]`.
  - `interface ServerProgressReporter`:
    - `fun started(entry: ServerEntry, positionMillis: Long)`
    - `fun progress(entry: ServerEntry, positionMillis: Long, paused: Boolean)`
    - `fun stopped(entry: ServerEntry, positionMillis: Long)`
    - Calls are fire-and-forget; the implementation owns its scope.
  - `fun PlaybackSession.playServerItem(entries: List<ServerEntry>, index: Int, surface: PlaybackSurface)`
  - `ExternalMedia(title, localVideoId = null, serverItemId: String? = null)`

- [ ] **Step 1: Write the failing tests** (use the existing fakes in `fakes/Fakes.kt` and the patterns in `LocalVideoPlaybackTest`).
  - `resumesFromServerPosition`: entry `startMillis=60_000`, `durationMillis=7_200_000`; on Ready the fake player gets `seekTo(60_000)`.
  - `nearEndStartsFromBeginning`: follows `resumeFrom`.
  - `fallsBackToTranscodeAfterCompatibility`:
    - A Codec error on direct (native) switches to compatibility on the same URL.
    - A second error moves to `candidates[1]`.
    - A third error is shown.
  - `nextFollowsEpisodeOrder`: three entries, start at index 0; `next()` plays entries[1].candidates[0]; `hasPrevious` is true and `hasNext` is true; at the last entry `hasNext` is false.
  - `reportsStartProgressAndStop`:
    - `started` once with the start position.
    - `progress` after 10 s of virtual time.
    - `progress(paused=true)` on `pause()`.
    - `stopped` with the last position on `stop()` and when another channel is played.
  - `reporterFailureDoesNotStopPlayback`: a reporter that throws from every call leaves the state Playing.
  - `externalCarriesServerItemId`: `session.external.value?.serverItemId == itemId`, `localVideoId == null`.
  - `newPlayRequestResetsSubtitles`: subtitles follow the same rules as a new channel.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*ServerPlayback*'`.** Expected: FAIL to compile.
- [ ] **Step 3: Implement `playServerItem`.**
  - Mirror `playLocalVideo`'s structure: stop barrier, `leaveLocalVideo`/leave-server-item, reset, `ExternalMedia(title, serverItemId)`, `pendingSeekMillis = resumeFrom(...)`, `streamCandidates = entry.candidates`, `candidateIndex = 0`, `setMedia(candidates[0])`.
  - The progress loop runs every 10 s and catches every reporter exception.
  - Keep the server queue in its own private fields (`serverEntries`, `serverIndex`). `step()` uses them when `serverItemId != null`.
  - Keep `PlaybackSession.kt` growth small: helpers go into `ServerPlayback.kt` as internal functions or a small class the session owns.
- [ ] **Step 4: Run the same tests, then the full shared tests.** Expected: PASS, with all existing session tests unchanged.
- [ ] **Step 5: Commit** with the message `feat(player): play media-server items with resume, transcode fallback and progress reports (P2.2)`.

### Task 5: Accounts: add, sign in again, remove, progress reporter

**Files:**
- Create:
  - `shared/src/commonMain/kotlin/com/alicious/streambox/domain/mediaserver/MediaServerAccounts.kt`
  - `domain/mediaserver/MediaServerProgressReporter.kt`
- Modify:
  - `presentation/screens/addsource/AddSourceScreen.kt` and `AddSourceViewModel.kt`: third tab "Media server", `AddSourceTab.MEDIA_SERVER`, analytics `source_type = media_server`.
  - `App.kt`: `AddSourceDestination(tab = "media_server")`.
  - The Home delete path: removing a media server goes through `MediaServerAccounts.remove`.
  - `di/Koin.kt`: bind `MediaServerApi`, `MediaServerAccounts`, `MediaServerProgressReporter as ServerProgressReporter` into `PlaybackSession`.
  - `composeResources/values/strings.xml`
- Test: `shared/src/commonTest/.../domain/mediaserver/MediaServerAccountsTest.kt`, `MediaServerProgressReporterTest.kt`; the AddSource view model test (existing file or new `AddSourceMediaServerTest.kt`); `KoinGraphTest` must still pass.

**Interfaces:**
- Consumes: `SecretStore`, `mediaServerTokenKey` (Task 1); `Playlist` media fields (Task 2); `MediaServerApi`, `MediaServerUrls`, `mediaServerErrorText` (Task 3); `ServerProgressReporter`, `ServerEntry` (Task 4).
- Produces:
  - `class MediaServerAccounts(api, repository: PlaylistRepository, secrets: SecretStore, settings: SettingsRepository, clock: () -> Long)`:
    - `suspend fun add(url: String, username: String, password: String): AddResult`, where `sealed interface AddResult { data class Added(val playlistId: String); data class Failed(val error: MediaServerError) }`. The playlist name is the server name from `publicInfo`.
    - `suspend fun connection(playlistId: String): MediaServerConnection?`: null when the token or playlist is missing.
    - `suspend fun signInAgain(playlistId: String, password: String): MediaServerError?`: null on success.
    - `suspend fun remove(playlistId: String)`
    - `suspend fun deviceId(): String`: created once under `media_server_device_id`.
  - `class MediaServerProgressReporter(accounts, api, scope) : ServerProgressReporter`
  - Strings:
    - `add_source_media_server_tab` = "Media server"
    - `media_server_url_hint` = "Server address (e.g. http://192.168.1.5:8096)"
    - `media_server_http_warning` = "This connection isn't encrypted. Use it only on your home network."
    - `media_server_error_credentials` = "Wrong username or password."
    - `media_server_error_not_server` = "This isn't a Jellyfin or Emby server."
    - `media_server_error_unreachable` = "Can't reach the server. Check the address and your network."
    - `media_server_error_failed` = "Something went wrong. Try again."

- [ ] **Step 1: Write the failing tests** (MockEngine API, in-memory DB repository as in existing repository tests, `InMemorySecretStore`).
  - **`MediaServerAccountsTest`:**
    - `addStoresTokenOnly`: after `add`, the playlist has kind, url, userId and userName; the secret under `media_server_token:<id>` is the token; the playlist and settings contain no password value (scan every stored string for the password).
    - `passwordNeverStored`: also after a WRONG_CREDENTIALS result, nothing is stored and no playlist exists.
    - `addMapsErrors`: 401 → WRONG_CREDENTIALS; non-server → NOT_A_SERVER; unreachable → UNREACHABLE.
    - `signInAgainReplacesToken`.
    - `removeLogsOutThenDeletesSecretAndPlaylist`: order asserted; logout failure or timeout still deletes both.
    - `deviceIdStable`.
  - **`MediaServerProgressReporterTest`:** `started` → POST `/Sessions/Playing` with `PositionTicks = millis*10_000`; a missing connection makes no request; HTTP 500 is swallowed.
  - **AddSource test:**
    - `mediaServerSubmitClearsPassword`: the password is empty in the UI state after both success and failure.
    - `httpWarningShownForHttpUrl`.
    - `submitDisabledUntilUrlUserPasswordFilled`.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*MediaServerAccounts*' --tests '*MediaServerProgress*' --tests '*AddSource*' --tests '*KoinGraph*'`.** Expected: FAIL.
- [ ] **Step 3: Implement.**
  - The form is URL, username and password (masked, with a show toggle, matching the existing Xtream form).
  - On Added, navigate to the Library screen for the new id. Until Task 6 exists, navigate back to Home; Task 6 changes this.
- [ ] **Step 4: Run the same tests, then the full shared tests and the Android build.** Expected: PASS.
- [ ] **Step 5: Commit** with the message `feat(mediaserver): add, sign in again and remove servers; progress reporter (P2.2)`.

### Task 6: Library screen on the phone

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/library/MediaLibraryScreen.kt`, `library/MediaLibraryViewModel.kt`
- Modify:
  - `App.kt`: `data class MediaLibraryDestination(val playlistId: String)`. Home and the add flow route a `MEDIA_SERVER` playlist there.
  - `PlayerDestination` gains `val resumeSession: Boolean = false`. Player VM: when true, it starts nothing and adopts the session.
  - `presentation/screens/home/HomeScreen.kt`: the row shows "Library" instead of a channel count.
  - `di/Koin.kt` (explicit `viewModel { (id: String) -> … }`, not `viewModelOf`).
  - `strings.xml`
- Test: `shared/src/commonTest/.../presentation/library/MediaLibraryViewModelTest.kt`; `KoinGraphTest` (add the new view model with a parameter)

**Interfaces:**
- Consumes: `MediaServerAccounts.connection/signInAgain` (Task 5); `MediaServerApi.libraries/continueWatching/children`, `MediaServerUrls`, `orderForPlayback` (Task 3); `PlaybackSession.playServerItem`, `ServerEntry` (Task 4).
- Produces:
  - `MediaLibraryViewModel(playlistId: String, accounts, api, session)`
  - `data class MediaLibraryUi(val title: String, val path: List<MediaNode>, val continueWatching: List<MediaNode>, val items: List<MediaNode>, val total: Int, val loading: Boolean, val error: MediaServerError?, val signInRequired: Boolean, val password: String)`
  - `fun open(node: MediaNode)`; `fun back(): Boolean` (false at the root, so the screen pops); `fun loadMore()`; `fun retry()`; `fun onPasswordChange(v: String)`; `fun signInAgain()`
  - `fun play(node: MediaNode): Boolean`: builds `ServerEntry` for `orderForPlayback(current playable items)`, starting at `node`, calls `playServerItem(…, PlaybackSurface.PHONE)` and returns true so the screen opens `PlayerDestination(resumeSession = true)`.
  - Strings:
    - `media_library_continue` = "Continue watching"
    - `media_library_load_more` = "Load more"
    - `media_library_empty` = "Nothing here yet."
    - `media_library_sign_in_again` = "Sign in again"
    - `media_library_sign_in_hint` = "Your session on this server ended. Enter your password to continue."
    - `media_library_password` = "Password"
- Row content: the name, the `subtitle` (S1 · E3) and a thin progress bar when `positionMillis > 0`, using existing list-row components.

- [ ] **Step 1: Write the failing tests** (fake API).
  - `rootShowsContinueWatchingAndLibraries`.
  - `openSeriesThenSeasonShowsEpisodes`: `path` grows and `back()` pops.
  - `loadMoreAppendsNextPage`: total 250 → after `loadMore()` twice there are 250 unique ids; once all are loaded, `loadMore()` makes no further calls.
  - `playBuildsOrderedQueue`: tapping S1E2 in an unordered list passes entries ordered S1E1, S1E2, S1E3 with index 1. Each entry's candidates are `[direct, transcode]`, and `startMillis` comes from the node.
  - `http401ShowsSignInAgain`, then `signInAgain` → reloads, and the password is cleared.
  - `unreachableShowsRetry`: `retry()` reloads the same level.
  - `staleResponseIgnored`: open A, then quickly B; A's late response does not replace B's items.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*MediaLibrary*' --tests '*KoinGraph*'`.** Expected: FAIL.
- [ ] **Step 3: Implement the screen and routing.**
  - The system back gesture calls `back()` before it pops.
  - Replace Task 5's temporary "navigate back to Home" with navigation to `MediaLibraryDestination`.
- [ ] **Step 4: Run the full shared tests and the Android and iOS Debug builds.** Expected: PASS.
- [ ] **Step 5: Commit** with the message `feat(library): browse Jellyfin/Emby libraries and play in order on the phone (P2.2)`.

### Task 7: Library tab in the car window

**Files:**
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarLibrary.kt`
- Modify: `shared/src/iosMain/.../carplay/CarPlayBridge.kt` (expose `library`), `iosApp/iosApp/CarWindow/CarWindowModel.swift`, `iosApp/iosApp/CarWindow/CarWindowViews.swift`
- Test: `shared/src/iosTest/kotlin/com/alicious/streambox/carplay/CarLibraryTest.kt`

**Interfaces:**
- Consumes: `CarCatalog.observeMediaServers` (Task 2); `MediaServerAccounts`, `MediaServerApi`, `orderForPlayback`, `MediaServerUrls` (Tasks 3, 5); `playServerItem` (Task 4).
- Produces:
  - `class CarLibrary(accounts, api, session, scope)`. Callbacks run on main.
    - `fun load(playlistId: String, parent: MediaNode?, onResult: (CarLibraryResult) -> Unit): Cancellable`, where `parent == null` means the root, which lists Continue watching items first and then libraries.
    - `data class CarLibraryResult(val items: List<MediaNode>, val error: String?)`. `error` is one of the fixed English texts "Sign in again on your phone.", "Can't reach the server." and "Something went wrong."
    - `fun play(playlistId: String, items: List<MediaNode>, node: MediaNode)`: same queue rules as the phone, with `PlaybackSurface.CAR`.
  - Swift:
    - `CarWindowModel.Tab.library = "Library"`, shown only when `mediaServers` is non-empty.
    - `@Published private(set) var mediaServers: [Playlist]`
    - `@Published private(set) var libraryPath: [MediaNode]`
    - `@Published private(set) var libraryItems: [MediaNode]`
    - `@Published private(set) var libraryError: String?`
    - `func openLibrary(_ node: MediaNode)`, `func libraryBack()`, `func play(_ node: MediaNode)`
  - Views:
    - A server list when there is more than one server, otherwise the root directly.
    - A back row at the top of each level.
    - Episode rows show "S1 · E3"; a progress bar is optional.
    - Rows have a minimum height of 56 pt. The list is shown at most 200 items per level, and the car does not page.
    - Playing opens the existing player, whose video is gated.

- [ ] **Step 1: Write the failing tests** (`CarLibraryTest`, fake API, test dispatcher).
  - `rootListsContinueThenLibraries`.
  - `playOrdersEpisodesAndUsesCarSurface`.
  - `signInErrorIsFixedText`: a 401 → "Sign in again on your phone."; the result contains no URL, token or exception text.
  - `cancelStopsCallback`.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*CarLibrary*'`.** Expected: FAIL.
- [ ] **Step 3: Implement `CarLibrary` and the Swift tab.**
  - The tab never hides or bypasses the gate.
  - Playback goes through the existing `playerVisible` path, whose video stays inside `if gate.videoAllowed`.
- [ ] **Step 4: Run the shared tests and the iOS Debug build.** Expected: PASS.
- [ ] **Step 5: Commit** with the message `feat(car): Library tab for Jellyfin/Emby in the car window (P2.2)`.

### Task 8: Fake server, end-to-end check and docs

**Files:**
- Create: `tools/fake_media_server.py`
  - Python 3 standard library only, binding `127.0.0.1:8096`.
  - It implements the endpoints of Decisions 1–4, 7 and 9.
  - Its fixtures:
    - user `demo` with the password defined in the file;
    - one Movies library (2 movies, one with a resume position);
    - one Shows library (a series with season 1: 3 episodes, deliberately returned out of order, and a season 0 special).
  - `--kind jellyfin|emby` switches `ProductName` and the accepted key name.
  - `/Videos/{id}/stream` serves the clip from `tools/make_subtitle_clip.swift` output under `build/` (path given by `--video`).
  - `/master.m3u8` returns 404, so the transcode fallback can be observed failing cleanly.
  - It records every progress report to stdout as `item=<id> ticks=<n> paused=<b>`, printing no token.
- Modify:
  - `docs/ROADMAP.md`: P2.2 checkbox and verification record.
  - `docs/ARCHITECTURE.md`: a media-server section covering storage, token, URLs, progress and car tab.
  - `docs/superpowers/plans/2026-10-17-cartv-parity.md`: P2.2 status cell.
  - `docs/STORE.md`: a privacy note: the server address and token are stored on the device only, and the password is not stored.

- [ ] **Step 1: Self-check the tool.** `python3 tools/fake_media_server.py --selftest` asserts its own responses: auth, a 401 on a wrong password, and the item lists. Expected: `selftest OK`.
- [ ] **Step 2: Verify on the iOS simulator** (Debug build), driving the app with the iOS Simulator tool.
  1. Add `http://127.0.0.1:8096` as `demo`; the http warning is visible.
  2. Home shows the server with its badge.
  3. Open Shows → series → Season 1: the episodes are in order E1, E2, E3.
  4. Play E2: it plays, and the fake server logs a start and then progress.
  5. `next` plays E3. Leaving logs a stop.
  6. Reopen: Continue watching lists E3.
  7. Run the server with a wrong token (`--expire-tokens`): Library shows "Sign in again", and the password restores it.
  8. Remove the server: the fake server logs a logout, and adding it again signs in fresh (no stale token is used).
  9. Repeat steps 1–4 with `--kind emby`.
  Take screenshots into `build/`; they must not show the M3U gist.
- [ ] **Step 3: Verify on the Android emulator** with `adb reverse tcp:8096 tcp:8096`. Repeat steps 1, 3, 4 and 8. Kill and restart the app between 4 and 8 to prove the token survives in the Keystore.
- [ ] **Step 4: Car window (if the owner has StreamBox open on the CarPlay display).** The Library tab is visible; Season 1 plays E1; the video is hidden while moving (`xcrun simctl location … start --speed=15`). Otherwise record "car window not verified".
- [ ] **Step 5: Run all gates.**
  - Full shared tests; Android build; iOS Debug and Release with Xcode 26.5; both packaging checks; Release inspection.
  - Logging grep over the new code: `grep -rnE "println|NSLog|print\(|Log\.[dewiv]\(" <new files>` must find nothing. The tool's own stdout lines are allowed only in `tools/fake_media_server.py`.
- [ ] **Step 6: Write the docs.** Mark only what was verified, and list the rest as not verified:
  - real Jellyfin/Emby servers;
  - transcode playback, since the fake returns 404;
  - the Emby `api_key` stream parameter on a real server;
  - Jellyfin 10.11 header handling;
  - physical devices; the real car.
- [ ] **Step 7: Commit** with the message `docs+tools: fake media server, P2.2 verification record (P2.2)`.

## Execution record (2026-10-20)

All 8 tasks plus one final fix wave (191508f..d9e1052). Final review: with fixes; re-review: approved. 565 shared tests pass; Android, iOS Debug/Release (Xcode 26.5), packaging and Release inspection green. Verified against the repo fake server on the iOS simulator (Jellyfin and Emby) and Android emulator (Pixel_10_Pro).

Rulings:
- Ruling: Keychain round trip unverifiable in the simulator test process (-25291) — Task 8 makes the in-app Keychain round trip an explicit acceptance step (add, kill app, relaunch, still signed in) — cost if wrong: a Keychain bug surfaces only at Task 8.
- Ruling: header-encoding Minor promoted to Important — OkHttp's IllegalArgumentException message prints the header value (with token) and Turkish device names are the norm for this owner — cost if wrong: one small extra change.

Deferred minors (not fixed, low user impact):
- Task 1: minor (deferred): Android catch-all removes entry on transient Keystore failure; exclude streambox_secrets.xml from Auto Backup
- Task 1: minor (deferred): Keychain set discards final OSStatus (silent failed write); SecItemUpdate keeps old kSecAttrAccessible; Keystore doFinal outside lock vs resetKey race; get catch-all doesn't reset key
- Task 2: minor (deferred): refresh test asserts Empty||Success loosely; redundant pre-filter + no-op when branch
- Task 3: minor (deferred): normalizeBaseUrl cuts at first "web" segment anywhere; MediaServerErrorTextTest builds 401 directly; unused kind param (brief-mandated); 403 → FAILED
- Task 3: minor (deferred): exceptions not in guarded's list pass raw (UI maps to FAILED w/o message); IllegalArgumentException catches unresolved-address → FAILED not UNREACHABLE; redundant branches in mediaServerErrorText
- Task 4: minor (deferred): Retry stays on transcode (never re-tries direct); playServerItem near-duplicates playLocalVideo (+82 lines); no auto-advance at end
- Task 5: minor (deferred): no HomeViewModel test for media-server delete routing; connection() re-reads deviceId per call
- Task 6: minor (deferred): mini player shows no progress; Continue watching plays single item; deprecated BackHandler (ui-backhandler) — Release build + inspect at T8 gate
- Task 6: minor (deferred): refresh dropped while loading/cancelled by loadMore; quiet refresh doesn't clear old error/failedAppend; iOS nav resume lifecycle unverified (T8 check)
- Task 7: minor (deferred): car library plays send no analytics; car level not reloaded when player closes
- Task 8: minor (deferred): Android stopped position slightly past runtime
- Task 8: minor (deferred): fake server revoked set not under lock
- Final review: Playlist toString includes server URL/user id (nothing logs it); same item id across two accounts on one server; reporter has no per-send timeout; Keychain items survive uninstall; CarLibrary.play returns true before reading the connection; stopped vs logout order on the server; Keystore uses apply().

Owner checks still open: real Jellyfin/Emby servers (headers, api_key, URL-encoded header values, 10.11), transcode playback, car window Library tab, physical devices, iOS player title truncation (cosmetic).
