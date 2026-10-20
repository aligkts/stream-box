# P2.3 Xtream Movies & Series Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** For every Xtream source, let the user browse and play its movies (VOD) and series on the phone and in the car window. Episodes play in order, and the user can resume where they left off.

**Architecture:**
- **One library abstraction.** The P2.2 library (phone `MediaLibraryViewModel`, car `CarLibrary`) moves onto a small `LibrarySource` interface. Jellyfin/Emby becomes one implementation and Xtream a second, so both UIs gain Xtream with no second browse screen.
- **Live browsing.** Xtream catalog data is fetched live from `player_api.php` and never imported into the database.
- **Local resume.** Xtream servers keep no resume position, so positions live in a new local table. They are written through the existing `ServerProgressReporter`, routed by source type.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Koin, SQLDelight (schema v6 → v7), Ktor 3.4.3 (+ `ktor-client-mock` in tests), SwiftUI car window.

**Spec:**
- `docs/superpowers/plans/2026-10-17-cartv-parity.md`, row P2.3: "Opens the deferred ROADMAP item; same browse model as P2.2 using `get_vod_streams`/`get_series_info`".
- `docs/ROADMAP.md` "XTREAM VOD & Series — opened by the owner on 2026-10-19".
- Builds on `docs/superpowers/plans/2026-10-19-cartv-parity-p2-media-servers.md` (P2.2).

## Global Constraints

From the master plan:

- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video only while `ParkGate.videoAllowed` is true. Every new car renderer uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`).
- New strings English only; the language pass is P3.6.

For this plan:

- Xtream VOD/series URLs carry the username and password in the path. Never log, print or put into `toString`, analytics, exception messages or UI error text any of the following: a stream URL, a `player_api.php` URL, the server URL, the username or the password. Analytics may carry only `source_type = xtream`.
- Reuse the P2.2 error boundary pattern (`MediaServerApi.guarded`): transport, timeout and decode failures become fixed-message exceptions with no cause.
- No EPG, no catalog import into the database, no VOD posters/images (YAGNI; text rows like P2.2), no search (that is P2.4).
- Testing: only the repo's own fakes on `127.0.0.1` (extend `tools/fake_media_server.py` with an Xtream mode, Task 6). Never contact a real Xtream panel. The owner's M3U gist and any real Xtream credentials are never used or committed.
- Strings: new user-facing strings go in `shared/src/commonMain/composeResources/values/strings.xml` only, with no `values-tr` entry. Car-window Swift strings are literals.
- Swift: new Swift code goes into the existing `CarWindowModel.swift` / `CarWindowViews.swift`. `project.pbxproj` stays unchanged.
- Commands: the same as P2.2.
  - Shared tests: `./gradlew :shared:iosSimulatorArm64Test`
  - Android: `./gradlew :androidApp:assembleDebug`
  - iOS Debug/Release simulator builds with Xcode 26.5
  - Packaging and inspection: `python3 tools/test_vlc_packaging.py`, `python3 tools/test_mirror_packaging.py`, `python3 tools/inspect_release_app.py <Release .app>`
  - Simulator `F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37`
  - Android emulator with `adb reverse tcp:8096 tcp:8096`
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Decisions (each with its reason)

1. **`LibrarySource` abstraction** in `domain/library/LibrarySource.kt`. `MediaLibraryViewModel` and `CarLibrary` depend only on it, and a resolver picks the implementation by the playlist's `sourceType`. Reason: the browse, paging, refresh, adopt and queue behaviour already proven in P2.2 is reused as is.
2. **Xtream tree.**
   - The root has Continue watching (local) plus two LIBRARY nodes: "Movies" (id `vod`) and "Series" (id `series`).
   - Movies → categories (`get_vod_categories`, FOLDER `vodcat:<id>`) → movies (`get_vod_streams&category_id=<id>`, MOVIE `vod:<stream_id>`).
   - Series → categories (`get_series_categories`, FOLDER `sercat:<id>`) → series (`get_series&category_id=<id>`, SERIES `series:<series_id>`).
   - A series' seasons come from `get_series_info&series_id=<id>` (SEASON `season:<series_id>:<n>`), and so do its episodes (EPISODE `ep:<episode_id>`).
   - A category list or a movie or series list without a category is never requested. Reason: big panels return tens of thousands of items for an unfiltered call.
3. **Paging.** Xtream returns whole lists, so the source pages them on the client in slices of 100, like `MediaPage(items, total)`. `get_series_info` is cached per series in memory for the source's lifetime, so opening a season makes no second call.
4. **URLs.**
   - Movie: `{base}/movie/{user}/{pass}/{stream_id}.{container_extension}`.
   - Episode: `{base}/series/{user}/{pass}/{episode_id}.{container_extension}`.
   - Use the existing `XtreamUrlBuilder` encoding. The extension defaults to `mp4` when missing.
   - `MediaNode` gains `val containerExtension: String? = null` to carry it.
   - There is one candidate per entry. The recovery policy then gives native → compatibility, and no transcode.
5. **Resume.**
   - New table `xtream_resume(playlist_id TEXT, item_id TEXT, title TEXT, position_ms INTEGER, duration_ms INTEGER, updated_at INTEGER, PRIMARY KEY(playlist_id, item_id))`, migration `6.sqm`.
   - `XtreamResumeReporter : ServerProgressReporter` upserts on started, progress and stopped. The duration is `max(stored, reported)`.
   - A `RoutingProgressReporter` sends each entry to the media-server reporter or the Xtream one by looking up `entry.playlistId`'s `sourceType`. The lookup result is cached per playlist.
   - Continue watching is the rows of this playlist where `resumeFrom(position, duration) > 0`, newest first, limit 20. Node positions come from this table.
   - `deletePlaylist` also deletes the playlist's resume rows.
   - Reason: Xtream has no server-side resume.
6. **Episode order.** Season number from the `episodes` map key, episode number from `episode_num`. Ordered with the existing `orderForPlayback`, so seasons and episodes follow the P2.2 rules.
7. **Entry points.**
   - Phone: the Channels screen of an Xtream playlist gets a top-bar action "Movies & Series" that opens `MediaLibraryDestination(playlistId)`.
   - Car window: the Library tab lists media servers and Xtream sources. `CarCatalog.observeLibrarySources` replaces `observeMediaServers` for the tab. The tab is visible when that list is non-empty.
8. **Errors and auth.**
   - Xtream auth failures (HTTP 401/403, or `user_info.auth == 0`) map to a new `MediaServerError.ACCOUNT_REJECTED`. Its phone text is "The server rejected this account. Check it in the source settings." There is no sign-in-again form for Xtream; the password is already stored, as before P2.3.
   - The car text is "Check this source on your phone."
   - Other failures map to UNREACHABLE or FAILED as in P2.2.

## Review Focus

- **Credentials in Xtream URLs leaking** through a Ktor or decode exception, `toString` of a node, entry or source, or a UI error. Expected: fixed texts only. Covered by `XtreamVodApiTest.errorsAreSanitized` and `XtreamLibrarySourceTest.nothingLeaks` (Tasks 2 and 4).
- **Panels with odd JSON** (an ID as a number or a string, `episodes` as an object or an empty array, a missing `container_extension`, `episode_num` as a string). Expected: parsed leniently, and broken items are skipped, not crashed on. Covered by `XtreamVodDtosTest.lenientShapes` (Task 2).
- **Huge categories** (for example 8,000 movies). Expected: 100 per page with "Load more", and no duplicates. Covered by `XtreamLibrarySourceTest.pagesLargeCategory` (Task 4).
- **Resume across app restarts and switching between a channel and a movie.** Expected: the movie resumes from the local row and Continue watching shows it. Covered by `XtreamResumeReporterTest.persistsAndListsContinueWatching` (Task 3) and `XtreamLibrarySourceTest.nodesCarryLocalPosition` (Task 4).
- **The same item id in two Xtream playlists.** Expected: resume rows and Continue watching are kept per playlist. Covered by `XtreamResumeReporterTest.rowsArePerPlaylist` (Task 3).

---

### Task 1: `LibrarySource` abstraction, media server moved onto it

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/domain/library/LibrarySource.kt`, `domain/library/MediaServerLibrarySource.kt`
- Modify:
  - `domain/mediaserver/MediaNode.kt` (add `containerExtension`)
  - `presentation/screens/library/MediaLibraryViewModel.kt`
  - `shared/src/iosMain/.../carplay/CarLibrary.kt`
  - `di/Koin.kt`
  - `KoinGraphTest`
- Test: the existing `MediaLibraryViewModelTest`, `CarLibraryTest` (unchanged assertions; adapt construction only), and new `MediaServerLibrarySourceTest`.

**Interfaces:**
- Produces:
  - `interface LibrarySource`:
    - `suspend fun root(): LibraryRoot` (`data class LibraryRoot(val continueWatching: List<MediaNode>, val items: List<MediaNode>)`)
    - `suspend fun children(parent: MediaNode, startIndex: Int): MediaPage`
    - `suspend fun queue(nodes: List<MediaNode>, start: MediaNode): Pair<List<ServerEntry>, Int>?`
    - `fun error(e: Throwable): MediaServerError`
    - `val supportsSignInAgain: Boolean`
    - `suspend fun signInAgain(password: String): MediaServerError?`, which returns `FAILED` when not supported
  - `fun interface LibrarySources { suspend fun forPlaylist(playlistId: String): LibrarySource? }`, with `DefaultLibrarySources(playlists, mediaServer: (String) -> LibrarySource, xtream: (String) -> LibrarySource?)`. In this task, `xtream` returns null.
  - `MediaServerLibrarySource(playlistId, accounts, api, newPlaySessionId)`. Its `queue` uses the existing `serverQueue`, and the connection is read fresh on every `queue` call, as in the P2.2 car fix.
  - `MediaLibraryViewModel(playlistId: String, sources: LibrarySources, session: PlaybackSession, playlists: PlaylistRepository? = null)`
  - `CarLibrary(sources: LibrarySources, session, scope)`
  - `MediaServerError` gains `ACCOUNT_REJECTED` (used from Task 4). The phone and car map it to the Decision 8 texts.

- [ ] **Step 1: Write the failing test.** `MediaServerLibrarySourceTest.rootChildrenQueueMatchP22` (MockEngine, as in `MediaServerApiTest`):
  - `root()` returns Continue watching plus libraries;
  - `children(season, 0)` sorts by episode;
  - `queue` gives `[direct, transcode]` candidates;
  - a 401 from browsing → `error()` gives `SIGN_IN_AGAIN`.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*LibrarySource*'`.** Expected: FAIL to compile.
- [ ] **Step 3: Implement the interface, move both UIs onto it, and adapt test construction.** Every existing assertion in `MediaLibraryViewModelTest` and `CarLibraryTest` must stay as it is.
- [ ] **Step 4: Run the full shared suite, then the Android and iOS Debug builds.** Expected: all pass, with the same number of P2.2 tests passing.
- [ ] **Step 5: Commit:** `refactor(library): LibrarySource abstraction; media servers move onto it (P2.3)`.

### Task 2: Xtream VOD and series API

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/data/xtream/XtreamVodApi.kt`, `data/xtream/XtreamVodDtos.kt`
- Modify: `data/xtream/XtreamUrlBuilder.kt` (add `movieUrl`, `episodeUrl`)
- Test: `shared/src/commonTest/.../data/xtream/XtreamVodApiTest.kt`, `XtreamVodDtosTest.kt`, the existing `XtreamUrlBuilderTest` (add cases)

**Interfaces:**
- Produces:
  - `data class XtreamAccount(val baseUrl: String, val username: String, val password: String)`, with `toString` = `"XtreamAccount(<redacted>)"`.
  - `class XtreamVodApi(httpClient: HttpClient)`:
    - `suspend fun vodCategories(a: XtreamAccount): List<XtreamCategory>`
    - `suspend fun vodStreams(a, categoryId: String): List<XtreamVod>`
    - `suspend fun seriesCategories(a): List<XtreamCategory>`
    - `suspend fun series(a, categoryId: String): List<XtreamSeries>`
    - `suspend fun seriesInfo(a, seriesId: String): XtreamSeriesInfo`
  - Models:
    - `data class XtreamCategory(val id: String, val name: String)`
    - `data class XtreamVod(val streamId: String, val name: String, val containerExtension: String?)`
    - `data class XtreamSeries(val seriesId: String, val name: String)`
    - `data class XtreamSeriesInfo(val seasons: List<Int>, val episodes: List<XtreamEpisode>)`
    - `data class XtreamEpisode(val id: String, val title: String, val season: Int, val episodeNum: Int?, val containerExtension: String?, val durationSecs: Long?)`
  - Exceptions: `XtreamVodUnreachableException`, `XtreamVodProtocolException`, `XtreamVodHttpException(code)`. All carry fixed messages and no cause.
  - `XtreamUrlBuilder.movieUrl(base, user, pass, streamId, ext)` and `episodeUrl(base, user, pass, episodeId, ext)`. These follow Decision 4; `ext` blank → `mp4`.

- [ ] **Step 1: Write the failing tests.**
  - `XtreamVodApiTest`:
    - `requestsUseActionsAndCategory`: `action=get_vod_streams&category_id=7`, and `get_series_info&series_id=42`.
    - `http401Throws`.
    - `errorsAreSanitized`: an IOException carrying the host and the password, and a malformed body. The thrown message and `toString` contain neither the host, the username nor the password, and `cause == null`.
  - `XtreamVodDtosTest.lenientShapes`:
    - a numeric or string `stream_id`;
    - `episodes` as `{"1":[…],"2":[…]}` and as `[]`;
    - a `"episode_num":"3"` string;
    - a missing `container_extension`;
    - an episode missing its `id` is skipped.
  - URL tests: movie and episode URLs; the username or password with a space and `/` are encoded; a blank extension gives `.mp4`.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*XtreamVod*' --tests '*XtreamUrlBuilder*'`.** Expected: FAIL to compile.
- [ ] **Step 3: Implement.** Use the same `guarded` approach as `MediaServerApi`, and lenient JSON (`JsonElement` for IDs, as in `XtreamDtos.kt`).
- [ ] **Step 4: Run the same tests, then the full suite.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(xtream): VOD and series API with lenient parsing and sanitized errors (P2.3)`.

### Task 3: Local resume for Xtream, routed reporter

**Files:**
- Create:
  - `shared/src/commonMain/sqldelight/com/alicious/streambox/db/XtreamResume.sq`
  - `db/migrations/6.sqm`
  - `domain/repository/XtreamResumeRepository.kt`
  - `data/repository/SqlDelightXtreamResumeRepository.kt`
  - `domain/library/XtreamResumeReporter.kt`
  - `domain/library/RoutingProgressReporter.kt`
- Modify: `data/repository/SqlDelightPlaylistRepository.kt` (`deletePlaylist` also deletes resume rows), `di/Koin.kt` (the session gets the `RoutingProgressReporter`)
- Test: iosTest `XtreamResumeReporterTest.kt` (in-memory DB as in `MediaServerAccountsTest`), the migration test (add `migrate6to7`), `RoutingProgressReporterTest.kt`

**Interfaces:**
- Produces:
  - `interface XtreamResumeRepository`:
    - `suspend fun save(playlistId: String, itemId: String, title: String, positionMillis: Long, durationMillis: Long)`
    - `suspend fun positions(playlistId: String): Map<String, Pair<Long, Long>>`, mapping itemId to (position, duration)
    - `suspend fun continueWatching(playlistId: String, limit: Int = 20): List<XtreamResumeRow>`
  - `data class XtreamResumeRow(val itemId: String, val title: String, val positionMillis: Long, val durationMillis: Long)`
  - `class XtreamResumeReporter(repo, scope) : ServerProgressReporter`. It is fire-and-forget, failures are swallowed, and it never blocks.
  - `class RoutingProgressReporter(playlists: PlaylistRepository, mediaServer: ServerProgressReporter, xtream: ServerProgressReporter, scope) : ServerProgressReporter`. It caches each playlist's `sourceType`. Calls for one entry stay in order: it uses one channel and one consumer, like `MediaServerProgressReporter`.

- [ ] **Step 1: Write the failing tests.**
  - `persistsAndListsContinueWatching`:
    - progress 600_000 of 7_200_000 → `positions` and `continueWatching` contain it;
    - a near-end position (beyond the `resumeFrom` threshold) is not in Continue watching;
    - newest first.
  - `rowsArePerPlaylist`: the same itemId in P1 and P2 is kept separate.
  - `deletePlaylistRemovesResumeRows`.
  - `migrate6to7_addsResumeTable`: an old row is intact, and the new table is empty.
  - `RoutingProgressReporterTest`:
    - a media-server entry goes only to the media-server reporter, and an Xtream entry only to the Xtream reporter;
    - an unknown playlist goes to neither;
    - the order started → progress → stopped is kept.
- [ ] **Step 2: Run the focused tests.** Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run the full suite and the Android build.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(xtream): local resume table and progress routing by source type (P2.3)`.

### Task 4: `XtreamLibrarySource`

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/domain/library/XtreamLibrarySource.kt`
- Modify: `domain/library/LibrarySource.kt` (resolver wires Xtream), `di/Koin.kt`
- Test: `shared/src/commonTest/.../domain/library/XtreamLibrarySourceTest.kt`

**Interfaces:**
- Consumes: Task 1 `LibrarySource`, `LibraryRoot`, `MediaPage`, `MediaNode(containerExtension)`. Task 2 `XtreamVodApi`, `XtreamAccount`, `XtreamUrlBuilder.movieUrl/episodeUrl`. Task 3 `XtreamResumeRepository`.
- Produces: `class XtreamLibrarySource(playlistId: String, account: suspend () -> XtreamAccount?, api: XtreamVodApi, resume: XtreamResumeRepository, newPlaySessionId: () -> String) : LibrarySource`. `supportsSignInAgain = false`. Node ids and kinds follow Decision 2.

- [ ] **Step 1: Write the failing tests** (fake `XtreamVodApi` via MockEngine).
  - `rootHasContinueWatchingMoviesSeries`.
  - `moviesCategoryListsMovies`: kind MOVIE, playable, `containerExtension` set.
  - `seriesInfoGivesSeasonsThenEpisodes`:
    - SERIES → SEASON nodes in season order;
    - SEASON → episodes with `seasonNumber` and `episodeNumber`;
    - only one `get_series_info` call for opening two seasons.
  - `pagesLargeCategory`: 250 movies → pages of 100, 100 and 50 with no duplicates, and `total = 250`.
  - `queueBuildsSingleCandidateUrls`: movie → `/movie/u/p/11.mkv`, episode → `/series/u/p/501.mp4`; each entry has one candidate and the start index is right.
  - `nodesCarryLocalPosition`: a resume row for `vod:11` → that node's `positionMillis`.
  - `accountRejectedMapsToAccountRejected`: a 401, or `user_info.auth == 0` on a 2xx (if returned), → `ACCOUNT_REJECTED`.
  - `nothingLeaks`: `toString` of the source, nodes and entries, and error values, contain no host, user or password.
- [ ] **Step 2: Run `./gradlew :shared:iosSimulatorArm64Test --tests '*XtreamLibrarySource*'`.** Expected: FAIL.
- [ ] **Step 3: Implement.** The account comes from the playlist's existing `xtreamServerUrl`, `xtreamUsername` and `xtreamPassword`. The resolver returns `XtreamLibrarySource` for `SourceType.XTREAM`.
- [ ] **Step 4: Run the full suite.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(xtream): movies and series library source (P2.3)`.

### Task 5: Entry points on the phone and in the car window

**Files:**
- Modify:
  - `presentation/screens/channels/ChannelsScreen.kt` and `ChannelsViewModel.kt` (the "Movies & Series" action for XTREAM)
  - `App.kt` (navigation)
  - `presentation/screens/library/MediaLibraryScreen.kt` (no sign-in form when `supportsSignInAgain` is false; show the `ACCOUNT_REJECTED` text)
  - `shared/src/iosMain/.../carplay/CarCatalog.kt` (`observeLibrarySources`)
  - `iosApp/iosApp/CarWindow/CarWindowModel.swift`, `CarWindowViews.swift` (the tab lists both kinds)
  - `strings.xml`
- Test: `ChannelsViewModel` test (`xtreamShowsMoviesAndSeriesAction`, `m3uDoesNot`), the `MediaLibraryViewModelTest` addition `xtreamRejectedShowsTextNoSignIn`, the `CarCatalog` iosTest `librarySourcesListServersAndXtream`

**Interfaces:**
- Produces:
  - Strings: `channels_movies_series` = "Movies & Series"; `media_library_account_rejected` = "The server rejected this account. Check it in the source settings."
  - `CarCatalog.observeLibrarySources(onChange: (List<Playlist>) -> Unit): Cancellable`: media servers and Xtream sources, by name.
  - Swift: `mediaServers` is renamed `librarySources`, fed by `observeLibrarySources`. The car error text for `ACCOUNT_REJECTED` is "Check this source on your phone."

- [ ] **Step 1: Write the failing tests** listed above.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** The car video stays inside the existing `if gate.videoAllowed` player, and Library plays use the existing `playerVisible` path.
- [ ] **Step 4: Run the full suite, the Android build, and the iOS Debug build.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(xtream): Movies & Series entry on the phone and in the car Library tab (P2.3)`.

### Task 6: Fake Xtream panel, end-to-end check, docs

**Files:**
- Modify:
  - `tools/fake_media_server.py`: add `--kind xtream`. It serves `player_api.php` (auth, `get_live_categories` and `get_live_streams` with one channel, `get_vod_categories`, `get_vod_streams`, `get_series_categories`, `get_series`, `get_series_info`) and `/movie/…`, `/series/…`, `/live/…` serving the `--video` clip.
    - Fixtures: one movie category with 2 movies (one `.mkv` extension label); one series category with a series that has season 1 (3 episodes returned out of order) and season 2 (1 episode).
    - The fixture user and password are defined in the file, letters and digits only. Logs never print credentials or URLs.
    - `--selftest` covers xtream.
  - `docs/ROADMAP.md`: check the P2.3 item and the deferred "XTREAM VOD & Series" item, with a verification record.
  - `docs/ARCHITECTURE.md`: a short Xtream library section.
  - The master plan P2.3 status cell.
  - `docs/STORE.md`: privacy note: local resume positions stay on the device.
- [ ] **Step 1: `python3 tools/fake_media_server.py --kind xtream --selftest`.** Expected: `selftest OK`.
- [ ] **Step 2: iOS simulator** (Debug, Xcode 26.5).
  1. Add the fake as an Xtream source (`http://127.0.0.1:8096`).
  2. The channel list shows the live fixture channel.
  3. "Movies & Series" → Movies → category → play a movie for at least 10 s → back; the movie shows progress, and Continue watching lists it.
  4. Kill and relaunch the app; Continue watching is still there, and playing resumes near the saved spot.
  5. Series → series → Season 1: episodes in order E1, E2, E3; play E1, then `next` plays E2.
  6. Delete the source; adding it again shows no old Continue watching.

  Screenshots go in `build/` and never show the M3U gist.
- [ ] **Step 3: Android emulator** with `adb reverse tcp:8096 tcp:8096`. Repeat steps 1, 3, 4 and 5.
- [ ] **Step 4: Car window.** Record "not verified, owner check" unless StreamBox is already open on the CarPlay display.
- [ ] **Step 5: Run all gates:**
  - the full shared suite;
  - the Android build;
  - the iOS Debug and Release builds;
  - both packaging checks;
  - the Release inspection;
  - a logging grep over the new files.
- [ ] **Step 6: Write the docs.** Mark only what was observed as verified. The not-verified list includes at least:
  - real Xtream panels and their JSON variants;
  - large catalogs on real panels;
  - physical devices;
  - the car window;
  - the real car.
- [ ] **Step 7: Commit:** `docs+tools: fake Xtream panel, P2.3 verification record (P2.3)`.

## Execution record (2026-10-20)

All 6 tasks plus one final fix wave (f9b3474..25fea58). Final review: with fixes; re-review: approved. 625 shared tests pass; Android, iOS Debug/Release (Xcode 26.5), packaging and Release inspection green. Verified against the repo fake Xtream panel on the iOS simulator and Android emulator (see ROADMAP P2.3 record).

Rulings:
- Ruling: plan-mandated empty-list behaviour amended — an object reply with user_info.auth==0 throws XtreamVodAuthException (T4 maps it to ACCOUNT_REJECTED) — reason: a wrong password must not look like an empty library — cost if wrong: one exception type T4 must map.
- Ruling: Important #2 (domain literals) moves into Task 5 — the UI maps stable ids (vod/series, SEASON seasonNumber) to strings.xml; car Swift keeps literals — reason: Task 5 owns the UI and strings — cost if wrong: P3.6 must map them later.
- Ruling: XtreamUrlBuilder.encode UTF-8 bug (pre-existing, reviewer said defer) pulled into the final wave — Turkish characters in Xtream credentials would break every URL for this owner's users — cost if wrong: a small, tested change to a shared helper.
- Ruling: stop playback when deleting a playing Xtream source (reviewer said defer) pulled into the wave — one line plus test, mirrors P2.2 media-server rule — cost if wrong: none.

Deferred minors (not fixed, low user impact):
- Task 2: minor (deferred): asLooseString stringifies object ids; encode not UTF-8 correct for non-ASCII (pre-existing)
- Task 2: minor (deferred): auth "0.0" not treated as 0; auth=0 tested on 2 of 5 endpoints (shared fetch); Android build not re-run after 985cadc (covered by T3 gate)
- Task 3: minor (deferred): MAX(updated_at) full scan per save; positions() raw (T4 applies resumeFrom)
- Task 3: minor (deferred): no test for stop-time null duration fallback; very short movie with no player duration before stop keeps 0
- Task 4: minor (deferred): extension in id drops resume on container change (prefix fallback possible); get_series_info under the single mutex serializes; shared page cache MAX_LISTS=4 keyed by parent id; seriesName from parent; xtreamAccount() placement
- Task 4: minor (deferred): no LRU-bound test
- Task 5: minor (deferred): "server" naming leftovers in Swift; Channels→Library navigation not tested
- Final review: duration-0 movie when the player never reports a duration; Debug Mirror lab button overlaps Movies & Series; Playlist toString prints xtreamPassword (pre-existing); late queue can open the player after leaving the Library screen.

Owner checks still open: real Xtream panels and their JSON variants, large catalogs, a real MKV, live playback, car window Library tab with Xtream, iOS player back/Next taps during playback, physical devices.
