# CarTV Parity P1.4 / P1.5 / P1.7 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Automatic same-name backup streams after manual backups (P1.4), play/pause and stop buttons on the iOS 17+ Live Activity (P1.5), and an opt-in, one-at-a-time Xtream channel health check that stops at the first connection-limit answer (P1.7).

**Architecture:** P1.4 adds a pure name normalizer and candidate selector in `player/` and appends its result to `PlaybackSession.streamCandidates` after the manual backups, so the existing per-candidate engine recovery (`nextRecoveryStep`) applies unchanged. P1.7 widens `StreamProbe` with a classified `probe()` (default derived from `check()`), adds a pure response classifier, and gives `ChannelHealthChecker` a second, sequential pass over opted-in Xtream playlists that runs only while `PlaybackSession` is `Idle` and is cancelled the moment playback starts. P1.5 adds App Intents (`LiveActivityIntent`) compiled into both the app and the extension; their `perform()` calls a handler that only the app process installs, which drives `CarPlayBridge.shared.session`.

**Tech Stack:** Kotlin Multiplatform (commonMain/commonTest, kotlinx.coroutines, Ktor 3.4.3), Compose Multiplatform, Koin, Swift/SwiftUI, ActivityKit, WidgetKit, AppIntents (iOS 17).

**Spec:** `docs/superpowers/plans/2026-10-17-cartv-parity.md` — rows P1.4 (`p1-auto-backups`), P1.5 (`p1-live-activity-controls`), P1.7 (`p1-xtream-health`) and "Order and gates".

## Global Constraints

Verbatim from the master plan:

- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video only while `ParkGate.videoAllowed` is true; every new car renderer (VLC, mirroring, browser) uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`) until P1.6 removes the SDK 27 focus crash.
- New strings English only; the language pass is P3.6.
- Store copy and App Review notes never promise viewing while driving and never claim Apple approved the car window.
- AGENTS.md: EPG, VOD/series, backend and cloud sync stay closed unless ROADMAP opens them. Phases P2.3 (Xtream VOD/series) and anything needing a server must open a ROADMAP item first.
- Every phase ends with: shared tests green, Android assemble green, Xcode 26.5 simulator build green, ROADMAP updated with exactly what was and was not verified.

Binding for this plan:

- Automatic backups: same playlist only, never the channel itself, at most 3, after all manual backups; channels whose last health check failed are skipped; no URL (primary, manual or automatic) is logged or sent to analytics.
- Health check for M3U playlists behaves exactly as today ("skips nothing new"); Xtream is off by default per playlist.
- Live Activity on iOS 16.2–16.x stays display-only; extension deployment target stays 16.2.
- Commands:
  - Shared tests: `./gradlew :shared:iosSimulatorArm64Test`
  - Android: `./gradlew :androidApp:assembleDebug`
  - iOS: `DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator -destination 'id=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37' -derivedDataPath build/ios-dd build` → `** BUILD SUCCEEDED **`
- Every commit message ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. A fast error (e.g. immediate 404) arrives before the automatic-candidate lookup has finished: the user still gets the automatic candidates, not an error. Pinned by `fastErrorBeforeLookup_stillTriesAutomaticCandidate` (Task 2).
2. Names that normalize to empty ("HD", "[4K]") or a channel listed twice under the same URL: no candidate equals the channel itself or a URL already in the list, and an empty name yields no candidates. Pinned by `emptyNormalizedName_hasNoCandidates` and `duplicateUrls_areNotRetried` (Task 1).
3. User taps Play while an Xtream probe is in flight on a 1-connection account: the probe is cancelled at once and nothing from the cut-off probe is recorded. Pinned by `playbackStart_cancelsXtreamRunAndRecordsNothingFromCutProbe` (Task 4).
4. Wrong or expired Xtream credentials (401/403 for every channel): the run stops at the first answer and no channel is marked dead. Pinned by `limitOnFirstChannel_storesNothing` (Task 4).
5. Tap on the Live Activity pause button while the state is buffering (shown as playing): it pauses rather than calling resume. Pinned by intent parameter design (`PlayPauseIntent.shownPlaying`) and the Kotlin test `liveActivityPause_whileBuffering_pauses` (Task 6).

---

### Task 1: Same-name candidate selection (pure)

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/player/AutoBackupCandidates.kt`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/AutoBackupCandidatesTest.kt`

**Interfaces:**
- Produces:
  - `internal fun normalizedChannelName(name: String): String`
  - `internal fun autoBackupCandidates(channel: Channel, playlistChannels: List<Channel>, unavailableIds: Set<String>, excludeUrls: Set<String>, limit: Int = AUTO_BACKUP_LIMIT): List<String>` — returns stream URLs in playlist order.
  - `internal const val AUTO_BACKUP_LIMIT = 3`

Normalization rules (decided here, exact):
1. Fold diacritics with an explicit map (common code has no `Normalizer`): Turkish `ı İ ş Ş ğ Ğ ç Ç ö Ö ü Ü`, Latin-1 and Latin Extended-A vowels/consonants (`à-å`→a, `è-ë`→e, `ì-ï`→i, `ò-ö ø ő`→o, `ù-ü ű ů`→u, `ñ ń ň`→n, `ý ÿ`→y, `ß`→ss, `æ`→ae, `œ`→oe, `ł`→l, `đ`→d, `č ć`→c, `š ś ș`→s, `ž ź ż`→z, `ř`→r, `ě ę`→e, `ą ă â`→a, `ț ţ`→t); then `lowercase()`.
2. Replace runs of whitespace and `- _ | . :` with one space; keep all other characters (so `Kanal D+` ≠ `Kanal D`).
3. Repeatedly strip, from the end: a trailing `(...)` group, a trailing `[...]` group, or a trailing token in `{hd, fhd, uhd, 4k, sd}`; trim after each strip. Nothing else is stripped (no prefixes, no `1080p`).

Selection: same `playlistId` as `channel`, `id != channel.id`, `id !in unavailableIds`, non-empty equal normalized name, `streamUrl !in excludeUrls`, distinct by URL, first `limit`. Empty normalized name of `channel` → empty list.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun foldsCaseDiacriticsAndQualitySuffixes() {
    assertEquals("trt 1", normalizedChannelName("TRT 1 HD"))
    assertEquals("trt 1", normalizedChannelName("trt-1 (Backup) [FHD]"))
    assertEquals("show tv", normalizedChannelName("Show TV 4K"))
    assertEquals("cnn turk", normalizedChannelName("CNN Türk UHD"))
    assertEquals("kanal d+", normalizedChannelName("Kanal D+ SD"))
    assertEquals("hdtv", normalizedChannelName("HDTV")) // token, not substring
}
@Test fun emptyNormalizedName_hasNoCandidates() {
    val c = ch("a", "HD"); val other = ch("b", "[4K]")
    assertEquals(emptyList(), autoBackupCandidates(c, listOf(c, other), emptySet(), setOf(c.streamUrl)))
}
@Test fun picksSamePlaylistSameNameAtMostThreeInOrder() {
    val c = ch("a", "Fox HD")
    val list = listOf(c, ch("b", "FOX"), ch("x", "Fox", playlistId = "p2"), ch("d", "Fox SD"), ch("e", "fox (2)"), ch("f", "Fox FHD"), ch("g", "Fox News"))
    assertEquals(listOf(url("b"), url("d"), url("e")), autoBackupCandidates(c, list, emptySet(), setOf(c.streamUrl)))
}
@Test fun skipsHiddenChannels() {
    val c = ch("a", "Fox")
    assertEquals(listOf(url("d")), autoBackupCandidates(c, listOf(c, ch("b", "Fox"), ch("d", "Fox")), setOf("b"), setOf(c.streamUrl)))
}
@Test fun duplicateUrls_areNotRetried() {
    val c = ch("a", "Fox")
    val sameAsPrimary = ch("b", "Fox").copy(streamUrl = c.streamUrl)
    val sameAsManual = ch("d", "Fox").copy(streamUrl = "https://backup.test/one.m3u8")
    assertEquals(emptyList(), autoBackupCandidates(c, listOf(c, sameAsPrimary, sameAsManual), emptySet(), setOf(c.streamUrl, "https://backup.test/one.m3u8")))
}
```
(`ch(id, name, playlistId = "p1")` builds a `Channel` with `streamUrl = url(id) = "https://example.test/$id.m3u8"`.)

- [ ] **Step 2: Run** `./gradlew :shared:iosSimulatorArm64Test --tests '*AutoBackupCandidatesTest*'` — Expected: FAIL, unresolved reference `normalizedChannelName`.
- [ ] **Step 3: Implement** both functions in `AutoBackupCandidates.kt` per the rules above (diacritic map as a `Map<Char, String>`; suffix strip as a loop until no change).
- [ ] **Step 4: Run** the same command — Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/player/AutoBackupCandidates.kt shared/src/commonTest/kotlin/com/alicious/streambox/player/AutoBackupCandidatesTest.kt
git commit -m "feat(player): same-name automatic backup candidate selection

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 2: PlaybackSession tries automatic candidates after manual backups

**Files:**
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackSession.kt` (constructors, `start()`, `recover()`, `play/step/stop/playExternal/playLocalVideo` resets)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt` (pass `health = get()` to `PlaybackSession`)
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackSessionTest.kt`

**Interfaces:**
- Consumes: `autoBackupCandidates(...)`, `AUTO_BACKUP_LIMIT` (Task 1); `ChannelHealthRepository.observeUnavailableIds()`.
- Produces: `PlaybackSession` internal and public constructors gain `health: ChannelHealthRepository? = null` (internal, default null so existing tests compile) / `health: ChannelHealthRepository` (public). No public API change otherwise.

Approach (decided):
- In `start()`, keep setting `streamCandidates = (primary + manual).distinct()` and call `setMedia` first (no added start latency). Then, still inside the play job, look up `repository.observeChannels(channel.playlistId).first()` and `health?.observeUnavailableIds()?.first().orEmpty()`, compute automatic candidates with `excludeUrls = streamCandidates.toSet()`, and append them — only if the play generation is unchanged (same `_current.value?.id` and `recoveryArmed`; use a `candidateGeneration: Int` incremented wherever `streamCandidates` is reset).
- `autoLookupPending: Boolean` is true from `start()` until the append. In `recover()`, when the step would be `GiveUp` only because `candidateIndex + 1 >= streamCandidates.size` for a `Channel` with `autoLookupPending`, set `heldError = error`, `_state.value = Buffering`, return true. When the lookup finishes: if `heldError != null`, advance to the next candidate if one now exists (same body as the `NextCandidate` branch), else publish the held error through `onPlayerState` path (`_state.value = heldError` + failure analytics). Every reset point clears `heldError` and `autoLookupPending`.
- Automatic candidates are ordinary candidates: `autoCompatibilityCandidate` is per index, so the existing "compatibility engine at most once per candidate" rule applies to each.

- [ ] **Step 1: Write the failing tests** (add to `PlaybackSessionTest`; repository gains `channel("a2", name = "A HD")`, `channel("a3", name = "a")`, `channel("zz", name = "A", playlistId = "p2")`; `channel()` takes a `name` defaulting to `id`)

```kotlin
@Test fun afterManualBackups_triesSameNameChannelsInSamePlaylistOnly() = runTest {
    settings.setValue("channel_backup_urls:a", "https://backup.test/one.m3u8")
    val session = session(); session.play("a", queue, PlaybackSurface.PHONE)
    player.mutableState.value = PlaybackState.Error("unavailable")
    assertEquals("https://backup.test/one.m3u8", player.mediaCalls.last().first)
    player.mutableState.value = PlaybackState.Error("unavailable")
    assertEquals("https://example.test/a2.m3u8", player.mediaCalls.last().first)
    player.mutableState.value = PlaybackState.Error("unavailable")
    assertEquals("https://example.test/a3.m3u8", player.mediaCalls.last().first)
    player.mutableState.value = PlaybackState.Error("unavailable")
    assertEquals(4, player.mediaCalls.size) // never zz (p2)
    assertTrue(session.state.value is PlaybackState.Error)
    assertEquals("a", session.current.value?.id)
}
@Test fun hiddenSameNameChannel_isSkipped() = runTest {
    health.record(mapOf("a2" to false), 0)
    val session = session(health = health); session.play("a", queue, PlaybackSurface.PHONE)
    player.mutableState.value = PlaybackState.Error("unavailable")
    assertEquals("https://example.test/a3.m3u8", player.mediaCalls.last().first)
}
@Test fun fastErrorBeforeLookup_stillTriesAutomaticCandidate() = runTest {
    val gate = CompletableDeferred<Unit>()
    val slow = object : PlaylistRepository by repository {
        override fun observeChannels(playlistId: String, categoryId: String?, query: String?) =
            flow { gate.await(); emitAll(repository.observeChannels(playlistId, categoryId, query)) }
    }
    val session = session(source = slow); session.play("a", queue, PlaybackSurface.PHONE)
    player.mutableState.value = PlaybackState.Error("unavailable")
    assertEquals(PlaybackState.Buffering, session.state.value)
    gate.complete(Unit); runCurrent()
    assertEquals("https://example.test/a2.m3u8", player.mediaCalls.last().first)
}
@Test fun codecErrorOnAutomaticCandidate_triesCompatibilityOnceThenNext() = runTest {
    // FakeStreamPlayer with compatibilityEngineAvailable = true; codec-classified error kind
    // expect on a2: one useCompatibilityEngine(), then a3 on the second codec error
}
@Test fun channelChangeDuringLookup_doesNotAppendOldCandidates() = runTest {
    // gate as above; play("a"), next() to "b", gate.complete; error on b → Error shown, mediaCalls has no a2/a3
}
```

- [ ] **Step 2: Run** `./gradlew :shared:iosSimulatorArm64Test --tests '*PlaybackSessionTest*'` — Expected: FAIL (4th media call is not `a2`; `session(health=)` unresolved).
- [ ] **Step 3: Implement** in `PlaybackSession.kt` as described; update Koin `PlaybackSession(... health = get())`. Do not log any URL.
- [ ] **Step 4: Run** `./gradlew :shared:iosSimulatorArm64Test` — Expected: PASS, including existing `failedChannel_triesSavedBackupWithoutChangingChannel` (its repository has no same-name channels for "a" once names default to id — verify `a2`/`a3` names do not collide with existing assertions; if they do, give the existing test a channel without matches).
- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackSession.kt shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackSessionTest.kt
git commit -m "feat(player): try same-name channels after manual backups (P1.4)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3: Classified probe outcome and connection-limit detection

**Files:**
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/data/network/StreamProbe.kt`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/data/network/ProbeResponseTest.kt`

**Interfaces:**
- Produces:
  - `enum class ProbeOutcome { Available, Unavailable, ConnectionLimit, NotCheckable }`
  - `StreamProbe` (still a `fun interface`, `check()` stays the single abstract method) gains `suspend fun probe(url: String, userAgent: String?): ProbeOutcome` with default `true→Available, false→Unavailable, null→NotCheckable`.
  - `internal val CONNECTION_LIMIT_STATUSES = setOf(401, 403, 429, 509)`
  - `internal fun classifyProbeResponse(status: Int, contentType: String?, bodyHead: String?, manifest: Boolean): ProbeOutcome`

Decisions: limit = status in `{401, 403, 429, 509}` (401/403 because Xtream panels answer "max connections" and expired/wrong credentials with these and neither may mark a channel dead; 429 rate limit; 509 bandwidth/connection limit), or a `bodyHead` (first 2 KiB, case-insensitive) containing `max connections`, `maximum connections`, `max_connections` or `connection limit`. Body is read only when status is not 2xx, or `contentType` starts with `text/`, or `manifest`. Otherwise non-2xx → `Unavailable`; 2xx manifest → `Available` iff head starts with `#EXTM3U` (BOM/whitespace trimmed, as today); 2xx other → `Available`. `HttpStreamProbe` overrides `probe()` (timeout/exception → `Unavailable`, non-HTTP scheme → `NotCheckable`) and `check()` becomes `probe()` mapped `Available→true, NotCheckable→null, else→false` so M3U results are unchanged (403 still means dead for M3U).

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun limitStatuses() { for (s in listOf(401, 403, 429, 509)) assertEquals(ProbeOutcome.ConnectionLimit, classifyProbeResponse(s, null, null, false)) }
@Test fun otherErrorsAreUnavailable() { assertEquals(ProbeOutcome.Unavailable, classifyProbeResponse(404, "text/html", "Not found", false)); assertEquals(ProbeOutcome.Unavailable, classifyProbeResponse(503, null, null, true)) }
@Test fun limitTextInOkTextBody() { assertEquals(ProbeOutcome.ConnectionLimit, classifyProbeResponse(200, "text/plain", "Error: MAX CONNECTIONS reached", false)) }
@Test fun limitTextInErrorBody() { assertEquals(ProbeOutcome.ConnectionLimit, classifyProbeResponse(502, "text/html", "<b>connection limit</b>", false)) }
@Test fun binaryOkStreamIgnoresBody() { assertEquals(ProbeOutcome.Available, classifyProbeResponse(206, "video/mp2t", "max connections", false)) }
@Test fun manifestRules() { assertEquals(ProbeOutcome.Available, classifyProbeResponse(200, "application/vnd.apple.mpegurl", "﻿ #EXTM3U\n", true)); assertEquals(ProbeOutcome.Unavailable, classifyProbeResponse(200, null, "<html>", true)) }
@Test fun defaultProbeDerivesFromCheck() = runTest { assertEquals(ProbeOutcome.NotCheckable, StreamProbe { _, _ -> null }.probe("rtmp://x", null)) }
```

- [ ] **Step 2: Run** `./gradlew :shared:iosSimulatorArm64Test --tests '*ProbeResponseTest*'` — Expected: FAIL, unresolved `ProbeOutcome`.
- [ ] **Step 3: Implement** in `StreamProbe.kt` as decided; keep "never logs the URL" KDoc.
- [ ] **Step 4: Run** `./gradlew :shared:iosSimulatorArm64Test` — Expected: PASS (existing `ChannelHealthCheckerTest` unchanged and green).
- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/data/network/StreamProbe.kt shared/src/commonTest/kotlin/com/alicious/streambox/data/network/ProbeResponseTest.kt
git commit -m "feat(health): classify probe answers, detect connection-limit responses

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4: Opt-in Xtream pass in ChannelHealthChecker

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/domain/playlist/XtreamHealthOptIn.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/domain/playlist/ChannelHealthChecker.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/domain/playlist/ChannelHealthCheckerTest.kt`

**Interfaces:**
- Consumes: `ProbeOutcome`, `StreamProbe.probe()` (Task 3).
- Produces:
  - `class XtreamHealthOptIn(settings: SettingsRepository)` with `suspend fun isEnabled(playlistId: String): Boolean` and `suspend fun setEnabled(playlistId: String, enabled: Boolean)`; key `xtream_health_opt_in:<playlistId>`, value `"true"`/`"false"`, missing = false.
  - `ChannelHealthChecker` gains `optIn: XtreamHealthOptIn` and `playbackIdle: Flow<Boolean> = flowOf(true)`, `xtreamBatchSize: Int = 10`.
  - Koin: `single { XtreamHealthOptIn(get()) }`; checker gets `optIn = get()`, `playbackIdle = get<PlaybackSession>().state.map { it == PlaybackState.Idle }`.

Rules (decided): `checkAll()` keeps the M3U pass exactly as today (uses `check()`, concurrency 4). Then, under the same mutex and the same `observeHideUnavailable()` gate, it runs each opted-in `SourceType.XTREAM` playlist sequentially with concurrency 1 and `probe()`. The Xtream pass starts only if `playbackIdle.first()` is true and runs inside `coroutineScope` raced against `playbackIdle.first { !it }`, which cancels it (the in-flight probe included; its result is discarded). `ConnectionLimit` → stop the whole Xtream pass at once, record that channel nothing, keep results already stored. `NotCheckable` → not recorded. Same offline guard as M3U: nothing stored until some channel answered `Available`; batches of 10 recorded as they finish.

- [ ] **Step 1: Write the failing tests** (rename `xtreamPlaylistsAreNeverProbed` → `xtreamPlaylistNotOptedIn_isNeverProbed`; `probe` fake gains `outcomes: (String) -> ProbeOutcome` and a `maxInFlight` counter with a `delay(10)` inside)

```kotlin
@Test fun optedInXtream_probesOneAtATime() = runTest {
    optIn.setEnabled("x", true)
    checker(xtream("a", "b", "c")).checkAll()
    assertEquals(listOf("a", "b", "c"), probed); assertEquals(1, maxInFlight)
}
@Test fun optedInXtream_skippedWhilePlaying() = runTest {
    optIn.setEnabled("x", true); idle.value = false
    checker(xtream("a")).checkAll(); assertTrue(probed.isEmpty())
}
@Test fun connectionLimit_stopsRunWithoutMarkingChannel() = runTest {
    optIn.setEnabled("x", true); outcomes = { if (it == "b") ProbeOutcome.ConnectionLimit else ProbeOutcome.Available }
    checker(xtream("a", "b", "c"), xtreamBatchSize = 1).checkAll()
    assertEquals(listOf("a", "b"), probed); assertEquals(setOf("a"), health.rows.value.keys); assertTrue(unavailable().isEmpty())
}
@Test fun limitOnFirstChannel_storesNothing() = runTest {
    optIn.setEnabled("x", true); outcomes = { ProbeOutcome.ConnectionLimit }
    checker(xtream("a", "b")).checkAll(); assertEquals(listOf("a"), probed); assertTrue(health.rows.value.isEmpty())
}
@Test fun playbackStart_cancelsXtreamRunAndRecordsNothingFromCutProbe() = runTest {
    // probe for "b" suspends on a gate; flip idle.value = false while it is in flight
    // expect: checkAll returns, probed == [a, b], rows has only "a" (batch size 1), "c" never probed
}
@Test fun m3uStillUsesCheckAndConcurrencyFour() = runTest {
    // M3U playlist with 403-like check()=false → marked dead as before; probe() never called for M3U
}
@Test fun optInDefaultsOffAndPersists() = runTest {
    assertFalse(optIn.isEnabled("x")); optIn.setEnabled("x", true); assertTrue(XtreamHealthOptIn(settings).isEnabled("x"))
}
```

- [ ] **Step 2: Run** `./gradlew :shared:iosSimulatorArm64Test --tests '*ChannelHealthCheckerTest*'` — Expected: FAIL, unresolved `XtreamHealthOptIn`.
- [ ] **Step 3: Implement** `XtreamHealthOptIn` and the Xtream pass (`private suspend fun checkXtream(playlist: Playlist)`), update the class KDoc (Xtream opt-in, concurrency 1, idle only, stop on limit) and Koin wiring.
- [ ] **Step 4: Run** `./gradlew :shared:iosSimulatorArm64Test` — Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/domain/playlist/ shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt shared/src/commonTest/kotlin/com/alicious/streambox/domain/playlist/ChannelHealthCheckerTest.kt
git commit -m "feat(health): opt-in Xtream check, one at a time, idle only, stops at connection limit (P1.7)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5: Xtream health switch on the channels screen

Decision: the switch lives on the **channels screen** (not the playlist row): it is already the per-playlist screen, already shows the hidden-channels banner and already calls `requestHealthCheck()` on open, so the result of turning it on is visible where it was turned on; the playlist row has no room for an explanation of the connection-limit trade-off.

**Files:**
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/channels/ChannelsViewModel.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/channels/ChannelsScreen.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt` (pass `xtreamHealth = get()`)
- Modify: `shared/src/commonMain/composeResources/values/strings.xml`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/channels/HealthFilterTest.kt`

**Interfaces:**
- Consumes: `XtreamHealthOptIn` (Task 4).
- Produces: `ChannelsUiState.xtreamHealth: XtreamHealthToggle?` where `internal data class XtreamHealthToggle(val enabled: Boolean)`; `internal fun xtreamHealthToggle(playlist: Playlist?, hideUnavailable: Boolean, enabled: Boolean): XtreamHealthToggle?` (non-null only for `SourceType.XTREAM` and `hideUnavailable == true`); `ChannelsViewModel.setXtreamHealth(enabled: Boolean)` (persists, then calls `requestHealthCheck()` when enabled).
- New strings (EN only): `channels_xtream_health` = "Check channels in the background", `channels_xtream_health_body` = "Uses one connection at a time, only while nothing is playing, and stops if the provider reports a connection limit."; change `settings_hide_unavailable_body` to "Checks channels in the background every few hours. Xtream playlists are checked only if you turn it on in that playlist."

- [ ] **Step 1: Write the failing test**

```kotlin
@Test fun xtreamToggleOnlyForXtreamWithHidingOn() {
    assertEquals(XtreamHealthToggle(false), xtreamHealthToggle(playlist(SourceType.XTREAM), hideUnavailable = true, enabled = false))
    assertNull(xtreamHealthToggle(playlist(SourceType.XTREAM), hideUnavailable = false, enabled = true))
    assertNull(xtreamHealthToggle(playlist(SourceType.M3U), hideUnavailable = true, enabled = true))
    assertNull(xtreamHealthToggle(null, hideUnavailable = true, enabled = true))
}
```

- [ ] **Step 2: Run** `./gradlew :shared:iosSimulatorArm64Test --tests '*HealthFilterTest*'` — Expected: FAIL, unresolved `xtreamHealthToggle`.
- [ ] **Step 3: Implement** the pure function, a `MutableStateFlow<Boolean>` loaded from `XtreamHealthOptIn.isEnabled(playlistId)` in `init`, combined into `state`; in `ChannelsScreen` a `Switch` row with title/body under the search field when `state.xtreamHealth != null`.
- [ ] **Step 4: Run** `./gradlew :shared:iosSimulatorArm64Test && ./gradlew :androidApp:assembleDebug` — Expected: both `BUILD SUCCESSFUL`.
- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/channels/ shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt shared/src/commonMain/composeResources/values/strings.xml shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/channels/HealthFilterTest.kt
git commit -m "feat(channels): per-playlist Xtream health switch on the channels screen

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 6: Live Activity play/pause and stop (iOS 17+)

**Files:**
- Create: `iosApp/iosApp/LiveActivity/CarPlaybackIntents.swift` (member of **both** `iosApp` and `StreamBoxLiveActivity` Sources phases, like `CarPlaybackAttributes.swift`)
- Modify: `iosApp/iosApp.xcodeproj/project.pbxproj` (one PBXFileReference in group `LiveActivity`, two PBXBuildFile entries, one per Sources phase)
- Modify: `iosApp/StreamBoxLiveActivity/CarPlaybackLiveActivity.swift`
- Modify: `iosApp/iosApp/iOSApp.swift` (install handler in `AppDelegate.application(_:didFinishLaunchingWithOptions:)`)
- Modify: `shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarPlayBridge.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackSession.kt` (one method)
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackSessionTest.kt`

**Interfaces:**
- Kotlin: `fun PlaybackSession.setPlaying(playing: Boolean)` (member: `if (playing) resume() else pause()`); `CarPlayBridge.liveActivitySetPlaying(playing: Boolean)` and `CarPlayBridge.liveActivityStop()` (call `session.setPlaying` / `session.stop()`; main thread).
- Swift (in `CarPlaybackIntents.swift`):
  - `enum LiveActivityCommand { case setPlaying(Bool), stop }`
  - `enum LiveActivityControl { static var handler: ((LiveActivityCommand) -> Void)? }` — nil in the extension; the app sets it.
  - `@available(iOS 17.0, *) struct PlayPauseIntent: LiveActivityIntent` with `@Parameter var shownPlaying: Bool`, `init()`, `init(shownPlaying: Bool)`, `@MainActor func perform() async throws -> some IntentResult` → `handler?(.setPlaying(!shownPlaying))`.
  - `@available(iOS 17.0, *) struct StopPlaybackIntent: LiveActivityIntent` → `handler?(.stop)`.
  - Titles: "Play or pause", "Stop" (EN only).
- App: `LiveActivityControl.handler = { command in switch command { case .setPlaying(let p): CarPlayBridge.shared.liveActivitySetPlaying(playing: p); case .stop: CarPlayBridge.shared.liveActivityStop() } }`.
- Widget: inside `if #available(iOS 17.0, *)`, `Button(intent: PlayPauseIntent(shownPlaying: context.state.isPlaying))` (icon `pause.fill`/`play.fill`) and `Button(intent: StopPlaybackIntent())` (`stop.fill`) on the Lock Screen card (replacing the trailing car icon) and in `DynamicIslandExpandedRegion(.trailing)`; the iOS 16.2 branch keeps today's layout. The intent sends the target state, not "toggle", so a tap while buffering (shown as playing) pauses.

- [ ] **Step 1: Write the failing Kotlin test**

```kotlin
@Test fun liveActivityPause_whileBuffering_pauses() = runTest {
    val session = session(); session.play("a", queue, PlaybackSurface.CAR)
    player.mutableState.value = PlaybackState.Buffering
    session.setPlaying(false)
    assertEquals(PlaybackState.Paused, session.state.value) // togglePlayPause() would have resumed here
    session.setPlaying(true)
    assertEquals(PlaybackState.Playing, session.state.value)
}
```
(`FakeStreamPlayer.pause()/play()` set `Paused`/`Playing`, so state is the observable.)

- [ ] **Step 2: Run** `./gradlew :shared:iosSimulatorArm64Test --tests '*PlaybackSessionTest*'` — Expected: FAIL, unresolved `setPlaying`.
- [ ] **Step 3: Implement** `setPlaying`, the two `CarPlayBridge` functions, the Swift file, project entries, widget buttons and the handler install.
- [ ] **Step 4: Run** shared tests (PASS), then the iOS build command from Global Constraints — Expected: `** BUILD SUCCEEDED **`. Check with `grep -c CarPlaybackIntents.swift iosApp/iosApp.xcodeproj/project.pbxproj` → `4` (1 file ref, 1 group child, 2 build files) and that the extension's `IPHONEOS_DEPLOYMENT_TARGET` is still `16.2`.
- [ ] **Step 5: Manual simulator check** (Xcode 26.5 simulator, I/O → External Displays → CarPlay): play a channel from the car, lock the simulator, tap pause → car audio pauses and the card shows "Paused on car"; tap play → resumes; tap stop → playback stops and the card disappears. Record result (or "not verified") for Task 7.
- [ ] **Step 6: Commit**

```bash
git add iosApp/iosApp/LiveActivity/CarPlaybackIntents.swift iosApp/iosApp.xcodeproj/project.pbxproj iosApp/StreamBoxLiveActivity/CarPlaybackLiveActivity.swift iosApp/iosApp/iOSApp.swift shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarPlayBridge.kt shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackSession.kt shared/src/commonTest/kotlin/com/alicious/streambox/player/PlaybackSessionTest.kt
git commit -m "feat(ios): Live Activity play/pause and stop via LiveActivityIntent on iOS 17+ (P1.5)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 7: Docs and phase gate

**Files:**
- Modify: `docs/ROADMAP.md` (section "### 8d — Ideas from CarTV (opened 2026-10-16)")
- Modify: `docs/ARCHITECTURE.md` (sections "Backup streams and phone Car mode (Phase 8d)", "Live Activity (Phase 8d)", "Channel health (Phase 8d)")
- Modify: `docs/superpowers/plans/2026-10-17-cartv-parity.md` (tick P1.4, P1.5, P1.7 only if their checks passed)

- [ ] **Step 1: Run the gate** — `./gradlew :shared:iosSimulatorArm64Test` (note the test count), `./gradlew :androidApp:assembleDebug`, the iOS build command. Expected: all green.
- [ ] **Step 2: ROADMAP** — add three `- [x]` lines under 8d CarTV, each stating exactly what was verified and what was not, e.g. "Automatic backup streams (P1.4): after manual backups, up to 3 same-name channels in the same playlist (case/diacritics/HD-FHD-UHD-4K-SD/bracket suffixes folded), hidden channels skipped, engine recovery per candidate; N shared tests; not verified on a real failing provider"; "Live Activity controls (P1.5): iOS 17+ play/pause/stop via LiveActivityIntent, 16.2–16.x display only; simulator result from Task 6 Step 5; physical iPhone not verified"; "Xtream channel health (P1.7): opt-in per playlist on the channels screen, 1 connection, idle only, stops at 401/403/429/509 or 'max connections' text without marking; unit-tested; real Xtream account not verified". Also amend the existing "Hide channels that don't respond" line's "(not Xtream: …)" to "(Xtream opt-in, P1.7)".
- [ ] **Step 3: ARCHITECTURE** — Backup streams: add automatic same-name candidates, the held-error rule, and that they are ordinary candidates for `nextRecoveryStep`. Live Activity: replace "Display only; no buttons." with the intent/handler design and the 16.2 fallback. Channel health: replace the Xtream-skipped sentence with the opt-in pass, `ProbeOutcome`, the exact limit statuses/phrases and cancellation on playback start.
- [ ] **Step 4: Commit**

```bash
git add docs/ROADMAP.md docs/ARCHITECTURE.md docs/superpowers/plans/2026-10-17-cartv-parity.md
git commit -m "docs: record P1.4 auto backups, P1.5 Live Activity controls, P1.7 Xtream health

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```
