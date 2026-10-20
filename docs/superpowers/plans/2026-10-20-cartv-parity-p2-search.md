# P2.4 Search Everywhere Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let the user find a channel or one of their own videos by name, across every playlist, from the phone and from the car window. Typing in the car is allowed only while parked. If the CarPlay template UI is allowed to use `CPSearchTemplate`, that UI gets search too.

**Architecture:**
- **Normalized name column.** Each channel gets a stored `search_name` (lower-cased, Turkish-aware, diacritics folded), filled on import and backfilled once for existing rows. One shared `SearchCatalog` queries it with `LIKE` across all playlists and also matches own-video titles.
- **One logic, three surfaces.** The phone search screen and the car window's letter-grid search use the same `SearchCatalog`. The template UI uses it too, but only if the SDK allows the template for this app's category.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, Koin, SQLDelight (schema v7 → v8), SwiftUI car window, CarPlay templates.

**Spec:** `docs/superpowers/plans/2026-10-17-cartv-parity.md` row P2.4: "Car window search (on-screen letter grid, parked only), template UI search via `CPSearchTemplate`, cross-playlist search on phone".

## Global Constraints

From the master plan:
- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video plays only while `ParkGate.videoAllowed` is true. Every new car renderer uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`).
- New strings are English only; the language pass is P3.6.

For this plan:
- **Privacy:** never log, print or send to analytics what the user types into search. Analytics may carry only `surface` and a result-count bucket (`0`, `1-10`, `>10`).
- **Data scope:** search covers channel names and own-video titles only. It does not search Jellyfin/Emby or Xtream movies and series (that would mean pulling whole remote catalogs). There is no EPG and no network call.
- **Car typing:** the car search letter grid accepts input only while `CarGate.videoAllowed` is true. Otherwise the search entry shows "Search is available when parked" and takes no input. Results already shown stay readable, as lists do on other tabs.
- **Strings:** new phone strings go in `shared/src/commonMain/composeResources/values/strings.xml` only. Car-window Swift strings are literals. Template-UI strings go through the existing `carString` keys in `iosApp/iosApp/en.lproj` (EN only; add no `tr.lproj` entries).
- **Swift:** new Swift code goes into existing files (`CarWindowModel.swift`, `CarWindowViews.swift`, `CarPlayBrowser.swift`). `project.pbxproj` stays unchanged.
- **Commands (same as P2.3):**
  - Shared tests: `./gradlew :shared:iosSimulatorArm64Test`
  - Android: `./gradlew :androidApp:assembleDebug`
  - iOS: Debug and Release simulator builds with Xcode 26.5
  - Packaging and inspection: `python3 tools/test_vlc_packaging.py`, `python3 tools/test_mirror_packaging.py`, `python3 tools/inspect_release_app.py <Release .app>`
  - Simulator: `F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37`
- **Commits:** messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Decisions (each with its reason)

1. **Normalization `searchKey(s: String): String`** (commonMain):
   - Turkish-aware lower-casing: `I`→`ı`, `İ`→`i`, then everything else is lower-cased.
   - Fold `ı`→`i`, `ç`→`c`, `ğ`→`g`, `ö`→`o`, `ş`→`s`, `ü`→`u`, plus common Latin accents (`á à â ä ã å`→`a`, `é è ê ë`→`e`, `í ì î ï`→`i`, `ó ò ô õ`→`o`, `ú ù û`→`u`, `ñ`→`n`).
   - Every run of non-letters/digits collapses to one space; the result is trimmed.
   - Reason: users type "ntv spor" or "NTV-Spor" or "şov" without diacritics, and SQLite `LIKE` only folds ASCII case.
2. **Storage.** Add `channel.search_name TEXT` in migration `7.sqm` (nullable).
   - Insert fills it.
   - `ChannelSearchBackfill` runs once at app start in the background. It fills NULL rows in batches of 500 inside transactions and makes no UI wait.
   - Reason: SQL cannot express the Turkish folding, and large playlists (100k channels) need an indexed-free but cheap `LIKE` on a precomputed column rather than in-memory scans.
3. **Matching.** The query is normalized with `searchKey` and split on spaces. Every token must appear in `search_name` (AND of `LIKE '%'||token||'%'`), with at most 4 tokens.
   - Results are ordered: prefix match first, then favorites, then name.
   - Limits: 200 on the phone and 50 in the car.
   - Health-hidden channels are left out when "Hide unavailable" is on, as in channel lists.
   - The minimum query is 2 characters after normalization; below that, results are empty.
   - Reason: predictable, fast, and matches how channel names are written.
4. **Own videos** match on `searchKey(title)` in memory. The list is small.
5. **Phone UI.**
   - A search icon in Home's top bar opens `SearchDestination`.
   - The field is focused, the query is debounced by 250 ms, and results come in two sections, "Channels" (with the playlist name as the subtitle) and "My videos".
   - Tapping a channel plays it. Its queue is the visible channel results from the same playlist, in result order.
   - Tapping a video plays it the way My videos does.
   - The query is kept in view-model state only and is not saved.
6. **Car window.**
   - A "Search" button at the top of the Channels tab opens a search view: the current query, a results list (large rows, max 50), and a letter grid.
   - The grid has A–Z, then Ç Ğ İ Ö Ş Ü, then 0–9, plus Space, ⌫ and Clear. Keys are at least 56 pt.
   - The grid is shown and accepts taps only while `gate.videoAllowed`. Otherwise "Search is available when parked" replaces it.
   - Playing a result uses the existing `play(_:in:source:)` path with `source: "search"`.
7. **Template UI (`CarPlayBrowser`).**
   - Check the Xcode 26.5 SDK headers and Apple's CarPlay template table for whether `CPSearchTemplate` is permitted for `carplay-video`/`carplay-audio` apps.
   - **If it is not permitted,** do not use it, because an unsupported template throws at runtime. Record "template search not available for this app category" in ROADMAP and in this plan's execution record.
   - **If it is permitted,** add a search entry to the Channels tab using `CPSearchTemplate`. It uses `SearchCatalog` with a limit of 12 (the template list limit) and `source: "search"`.
   - Reason: the spec names `CPSearchTemplate`, but a crash in the car is worse than a missing feature.

## Review Focus

- **Turkish names typed without diacritics, or with the dotted/dotless i** ("istanbul" vs "İSTANBUL", "sov" vs "Şov"). Expected: they match. Covered by `SearchKeyTest.turkishFolding` (Task 1).
- **A huge library (100k channels) on first launch after the update.** Expected: the backfill runs in the background in batches; search works during the backfill for rows already filled; nothing blocks the main thread. Covered by `ChannelSearchBackfillTest.batchesAndResumes` (Task 1).
- **SQL wildcard characters in the query** (`%`, `_`, `'`). Expected: they are treated as literal text or dropped by normalization, with no SQL error and no match-all. Covered by `SearchCatalogTest.wildcardsAreLiteral` (Task 1).
- **Typing in the car while moving.** Expected: no input is accepted and the grid is hidden. Becoming parked shows it again; moving mid-typing hides it at once and keeps the query. Covered by `CarSearchModelTest` (Task 3, a shared search-state test) plus the Swift gate wiring.
- **A playlist re-imported or refreshed after the backfill.** Expected: the new rows get `search_name` on insert, and no stale NULLs remain. Covered by `SearchCatalogTest.reimportFillsSearchName` (Task 1).

---

### Task 1: Search key, storage and `SearchCatalog`

**Files:**
- Create:
  - `shared/src/commonMain/kotlin/com/alicious/streambox/domain/search/SearchKey.kt`
  - `domain/search/SearchCatalog.kt`
  - `domain/search/ChannelSearchBackfill.kt`
  - `shared/src/commonMain/sqldelight/com/alicious/streambox/db/migrations/7.sqm`
- Modify:
  - `db/Channel.sq` (column in insert, `searchAll`, `selectMissingSearchName`, `setSearchName`)
  - `db/StreamBoxSchema.sq` (if it defines the table)
  - `data/repository/SqlDelightPlaylistRepository.kt` (fill on insert, search method)
  - `domain/repository/PlaylistRepository.kt`
  - `di/Koin.kt`
  - app start wiring that launches the backfill (where `ChannelHealthMonitor` or similar is started)
- Test:
  - commonTest `domain/search/SearchKeyTest.kt`
  - iosTest `SearchCatalogTest.kt` and `ChannelSearchBackfillTest.kt` (in-memory DB)
  - the migration test (`migrate7to8`)

**Interfaces:**
- Produces:
  - `fun searchKey(s: String): String`
  - `data class SearchResults(val channels: List<ChannelHit>, val videos: List<LocalVideo>)`
  - `data class ChannelHit(val channel: Channel, val playlistName: String)`
  - `class SearchCatalog(repository: PlaylistRepository, localVideos: LocalVideoRepository, health: ChannelHealthRepository, settings: SettingsRepository)` with `suspend fun search(query: String, channelLimit: Int): SearchResults`
  - `class ChannelSearchBackfill(database/queries, io)` with `suspend fun run()`
  - `PlaylistRepository.searchChannels(tokens: List<String>, limit: Int): List<Channel>`

- [ ] **Step 1: Write the failing tests.**
  - `SearchKeyTest.turkishFolding`:
    - `searchKey("İSTANBUL") == "istanbul"`
    - `searchKey("Işık TV") == "isik tv"`
    - `searchKey("Şov-TV  HD") == "sov tv hd"`
    - `searchKey("Télé Café") == "tele cafe"`
    - `searchKey("  ") == ""`
  - `SearchCatalogTest`:
    - `matchesAcrossPlaylists`: "spor" finds channels in two playlists, each with its `playlistName`.
    - `allTokensMustMatch`: "ntv spor" matches "NTV Spor HD" but not "NTV".
    - `prefixThenFavoriteOrder`.
    - `minimumTwoChars`: "a" gives empty results.
    - `respectsLimit`.
    - `hidesUnavailableWhenSettingOn`.
    - `matchesOwnVideoTitles`.
    - `wildcardsAreLiteral`: "%" and "_" return empty with no exception.
    - `reimportFillsSearchName`.
  - `ChannelSearchBackfillTest.batchesAndResumes`: 1,200 NULL rows are all filled; a second run does nothing; a run interrupted after one batch fills the rest the next time.
  - `migrate7to8_addsSearchName`: existing channels survive and `search_name` is NULL until the backfill runs.
- [ ] **Step 2: Run them.**
  - Command: `./gradlew :shared:iosSimulatorArm64Test --tests '*SearchKey*' --tests '*SearchCatalog*' --tests '*Backfill*' --tests '*Migration*'`
  - Expected: FAIL (compile).
- [ ] **Step 3: Implement.**
  - Build the `LIKE` with the tokens as bound parameters; never concatenate them into SQL.
  - Tokens come from `searchKey`, so `%` and `_` are already removed.
  - For a variable token count, write fixed SQLDelight queries for 1–4 tokens. That is the simplest way to stay safe.
- [ ] **Step 4: Run the full suite and the Android build.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(search): normalized channel names, backfill and cross-playlist search catalog (P2.4)`.

### Task 2: Phone search screen

**Files:**
- Create: `presentation/screens/search/SearchScreen.kt`, `search/SearchViewModel.kt`
- Modify:
  - `App.kt` (`data object SearchDestination`; Home top-bar icon)
  - `presentation/screens/home/HomeScreen.kt`
  - `di/Koin.kt` (explicit `viewModel { }`)
  - `strings.xml`
  - `KoinGraphTest`
- Test: commonTest `presentation/screens/search/SearchViewModelTest.kt`

**Interfaces:**
- Consumes: `SearchCatalog.search`, `PlaybackSession.play(channelId, queue, surface)`, `PlaybackSession.playLocalVideo(id, surface)`.
- Produces:
  - `SearchViewModel(catalog, session, analytics)`
  - `data class SearchUi(val query: String, val channels: List<ChannelHit>, val videos: List<LocalVideo>, val searching: Boolean)`
  - `fun onQuery(q: String)` (250 ms debounce; a newer query cancels the older search)
  - `fun playChannel(hit: ChannelHit)` (queue = visible hits of the same playlist)
  - `fun playVideo(v: LocalVideo)`
  - Strings: `search_title` = "Search", `search_hint` = "Channels and your videos", `search_channels` = "Channels", `search_videos` = "My videos", `search_empty` = "No matches", `search_too_short` = "Type at least 2 letters"

- [ ] **Step 1: Write the failing tests.**
  - `debounceAndCancel`: typing "sp", then "spo", then "spor" within 250 ms makes one search, for "spor".
  - `queueIsSamePlaylistHits`.
  - `analyticsCarryNoQuery`: tracked params contain only `surface` and the count bucket.
  - `tooShortShowsHint`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.** Use existing list-row components. Tapping a channel opens `PlayerDestination(channelId)` in the existing way; tapping a video opens `PlayerDestination(localVideoId = id)`.
- [ ] **Step 4: Run the full suite, the Android build and the iOS Debug build.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(search): phone search across playlists and own videos (P2.4)`.

### Task 3: Car window search (parked only)

**Files:**
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarSearch.kt`
- Modify:
  - `carplay/CarPlayBridge.kt` (expose `search`)
  - `iosApp/iosApp/CarWindow/CarWindowModel.swift`
  - `CarWindowViews.swift`
- Test: iosTest `carplay/CarSearchTest.kt`

**Interfaces:**
- Produces:
  - `class CarSearch(catalog: SearchCatalog, scope)` with `fun search(query: String, onResult: (List<Channel>, List<LocalVideo>) -> Unit): Cancellable`. It uses a limit of 50, a 250 ms debounce, and callbacks on main.
  - `object CarSearchKeys { val rows: List<List<String>> }` for the grid layout from Decision 6, so Swift renders it and Kotlin tests it.
  - `fun applyKey(query: String, key: String): String`. Space is the key `"␣"`, backspace is `"⌫"` and clear is `"Clear"`. Letters are appended as typed (upper case shown). The query is capped at 40 characters.
- Swift:
  - `CarWindowModel`: `@Published var searchQuery`, `searchChannels`, `searchVideos`, `searchVisible`; `func press(_ key: String)`.
  - Views: the search view, with the grid only inside `if gate.videoAllowed` and otherwise the text "Search is available when parked".

- [ ] **Step 1: Write the failing tests.**
  - `CarSearchTest`:
    - `applyKeyAppendsDeletesClears`.
    - `capsAt40`.
    - `gridHasTurkishLettersAndDigits`.
    - `searchUsesLimit50AndDebounces`.
    - `cancelStopsCallback`.
- [ ] **Step 2: Run them.** Expected: FAIL.
- [ ] **Step 3: Implement.**
  - The grid never renders outside `if gate.videoAllowed`.
  - On a gate change mid-typing, the grid disappears and the query stays.
  - Playing a result uses `play(_:in:source: "search")` and `play(_ video:)`.
- [ ] **Step 4: Run the shared suite and the iOS Debug build.** Expected: PASS.
- [ ] **Step 5: Commit:** `feat(car): parked-only letter-grid search in the car window (P2.4)`.

### Task 4: Template UI search (conditional) and verification and docs

**Files:**
- Modify (only if Decision 7 allows): `iosApp/iosApp/CarPlay/CarPlayBrowser.swift`, `iosApp/iosApp/en.lproj/<car strings file>`
- Modify: `docs/ROADMAP.md`, `docs/ARCHITECTURE.md`, the master plan P2.4 cell, `docs/STORE.md` (privacy: search text stays on the device and is not stored)

- [ ] **Step 1: Check whether `CPSearchTemplate` is permitted.** Check the SDK (`CPSearchTemplate.h` availability and documentation comments in the Xcode 26.5 iOS SDK) and Apple's CarPlay App Programming Guide template table for audio/video apps. Write the evidence in the report.
  - **If not permitted:** skip Step 2 and record the reason in the docs.
  - **If permitted:**
    - Add a search template pushed from a leading bar button on the Channels list template.
    - `updatedSearchText` calls `CarPlayBridge.shared.search` with a limit of 12.
    - `selectedResult` plays the channel with `source: "search"`.
- [ ] **Step 2: Build iOS Debug.** Expected: `** BUILD SUCCEEDED **`.
- [ ] **Step 3: Verify on the iOS simulator** (Debug), with an M3U test playlist that contains Turkish names. Use a local fixture file under `build/` served by `python3 -m http.server --bind 127.0.0.1` or added via the existing file import; never the owner's gist.
  1. Home → search: typing "sov" finds "Şov TV" and "istanbul" finds "İSTANBUL HD".
  2. Results show the playlist name; tap one and it plays; Next follows the result queue.
  3. "My videos" results appear for a video title.
  4. Typing "%" shows "No matches".
- [ ] **Step 4: Verify on the Android emulator.** Repeat 1 and 2.
- [ ] **Step 5: Record the car window and template UI as "not verified, owner check"** unless StreamBox is already open on the CarPlay display.
- [ ] **Step 6: Run all the gates:**
  - full shared suite;
  - Android build;
  - iOS Debug and Release builds;
  - both packaging checks;
  - Release inspection;
  - logging grep: no query text in logs or analytics.
- [ ] **Step 7: Write the docs.** Mark only what was observed as verified, and list the rest under "not verified".
- [ ] **Step 8: Commit:** `docs: P2.4 verification record; template search <added|not available> (P2.4)`.
