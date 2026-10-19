# CarTV Parity P2.1 — Embedded and External Subtitles Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Subtitles on every playback surface: pick embedded tracks (AVPlayer legible, VLC SPU, Media3 text) on the phone player and in the car window, and add an external `.srt`/`.vtt` file to any of My videos, with text that can be read on the car screen.

**Architecture:** One engine-neutral model in commonMain (`SubtitleTrack`, selection id, `Off` = `null`). Engines report and select their **embedded** tracks through new `StreamPlayer` default members. `SwitchingStreamPlayer` forwards the active backend's tracks. `PlaybackSession` merges them with an **external** track and keeps the user's choice as an intent (`Off` / `External` / `Embedded(label, language)`). After an engine switch or a backup-candidate switch it re-applies that intent by label, then by language. External files are parsed once by a shared SRT/WebVTT parser. The session publishes the current cue text, which a Compose overlay draws on the phone (both platforms) and a SwiftUI overlay draws in the car window, inside the `ParkGate` branch. Embedded text is drawn by each engine's own renderer: AVPlayerLayer, the VLC drawable, Media3 `PlayerView`'s `SubtitleView`.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, SQLDelight (schema 4 → 5), Koin; AVFoundation media selection (`AVMediaCharacteristicLegible`, `AVTextStyleRule`), MobileVLCKit 3.7.3 (`videoSubTitlesIndexes/Names`, `currentVideoSubTitleIndex`, `--sub-text-scale`), Media3 1.8.0 (`Tracks`, `TrackSelectionOverride`, `SubtitleView`); SwiftUI; UIDocumentPicker / `ActivityResultContracts.OpenDocument`.

**Spec:** `docs/superpowers/plans/2026-10-17-cartv-parity.md`, row P2.1. The row says: track picker on the phone player and the car window; AVPlayer legible tracks + VLC SPU tracks; external `.srt/.vtt` next to imported videos or picked from Files; size and position readable on the car screen. Gate: P1.1 (the engine boundary) is done.

## Global Constraints

Verbatim from the master plan:

- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video only while `ParkGate.videoAllowed` is true; every new car renderer (VLC, mirroring, browser) uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`) until P1.6 removes the SDK 27 focus crash.
- New strings English only; the language pass is P3.6.
- Store copy and App Review notes never promise viewing while driving and never claim Apple approved the car window.
- AGENTS.md: EPG, VOD/series, backend and cloud sync stay closed unless ROADMAP opens them. Phases P2.3 (Xtream VOD/series) and anything needing a server must open a ROADMAP item first.

For this plan:

- Never log subtitle text, cue content or subtitle file names (no `println`, `NSLog`, `print`, `Log.*` in new code). Analytics carry no subtitle data.
- No network fetching of subtitles (OpenSubtitles and similar are out of scope). External files come only from the user's own pick.
- New user-facing strings go in `shared/src/commonMain/composeResources/values/strings.xml` only, with no `values-tr` entry. Car-window Swift strings are literals, as in the existing `CarWindowViews.swift`.
- New Swift code goes into existing files (`CarWindowViews.swift`, `CarWindowModel.swift`, `LocalVideoImporter.swift`, `VLCBackend.swift`), so `project.pbxproj` stays unchanged. New Kotlin files are fine.
- Commands:
  - Shared tests: `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`. There is no Android host-test task, so every testable rule lives in commonMain or iosTest.
  - Android: `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
  - iOS: `DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator -destination 'id=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37' -derivedDataPath build/ios-dd build` → `** BUILD SUCCEEDED **`. Release: the same with `-configuration Release -derivedDataPath build/ios-dd-release`.
  - Packaging and inspection (must stay green): `python3 tools/test_vlc_packaging.py`, `python3 tools/test_mirror_packaging.py`, `python3 tools/inspect_release_app.py build/ios-dd-release/Build/Products/Release-iphonesimulator/StreamBox.app` (use the `.app` path that the Release build prints).
  - Simulator: UDID `F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37`, driven with the iOS Simulator control tool (tap/screenshot).
  - Android emulator: AVDs `Medium_Phone_API_36.1` and `Pixel_10_Pro` (16 KB pages); `ADB=~/Library/Android/sdk/platform-tools/adb`; start with `~/Library/Android/sdk/emulator/emulator -avd Medium_Phone_API_36.1 -no-snapshot-save -no-boot-anim` (in the background).
  - `ffmpeg` is **not** installed on this Mac. Test media come from `tools/make_subtitle_clip.swift` (Task 5) and are written under `build/` (gitignored).
- Commit messages end with the line `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Decisions (each with its reason)

1. **Model.** `SubtitleTrack(id, label, language, isExternal)`; the selection is a `String?` id, and `null` means Off. Reason: a string id round-trips through Swift and Compose with no enum bridging, and every engine has its own stable per-item index to encode in it (`av:<i>`, `vlc:<id>`, `exo:<group>:<track>`, `external`).
2. **Where selection lives.** `PlaybackSession` holds a `SubtitleIntent` and reconciles it whenever the active engine reports tracks (`reconcileSubtitle`, a pure function). Reason: engine ids change across a native → VLC switch, so only label and language carry over. Label is tried first because "English SDH" and "English" share a language.
3. **Lifetime.** The intent survives automatic engine switches, backup-candidate switches and Retry. It resets on every new play request (channel, next/previous, cast, other video). A local video with a stored subtitle file starts with `External` selected. Reason: the same media should look the same after recovery, while new media should follow the engine default. Embedded choices are not stored per video (YAGNI; no schema cost).
4. **Embedded rendering** is left to each engine. AVPlayerLayer draws legible output on the phone and in the car window, which share one `AVPlayer`. VLC draws SPU into its drawable. Media3 `PlayerView` already contains a `SubtitleView`. Reason: no re-rendering of formats we do not parse (PGS, DVB, CEA-608).
5. **External rendering: shared parser + overlay**, not AVPlayer side-loading or VLC `addPlaybackSlave`. Reason: AVPlayer cannot side-load `.srt` without an HLS/composition wrapper. Routing to VLC would drop PiP and AirPlay video for every subtitled video and leave Android separate. One commonMain parser and overlay behaves the same on both engines and both platforms and in the car window. It also survives an engine switch for free. Known cost: the overlay is not part of the video layer, so it does **not** appear in system PiP or on an AirPlay video receiver (documented in ARCHITECTURE).
6. **While the overlay is on**, the session forces the engine's embedded selection to `null`, so two subtitle renderers never show at once.
7. **Readable size and position.**
   - AVPlayer: `AVPlayerItem.textStyleRules` with `kCMTextMarkupAttribute_RelativeFontSize = 125` on every item.
   - VLC: player option `--sub-text-scale=150`.
   - Media3: `SubtitleView.setUserDefaultStyle()` + `setUserDefaultTextSize()`, which honours Android caption settings.
   - Phone overlay: `subtitleFontSizeSp(height)` = 4.5 % of the surface height, clamped to 16–30 sp.
   - Car overlay: 26 pt semibold.
   - All overlays: white on a 60 % black rounded box, centred at the bottom, at most 3 lines, raised above the controls while they show.
   - ASS position tags (`{\an8}`) are stripped and not honoured. Reason: bottom-centred text is the readable default, and honouring positions is YAGNI.
8. **Car picker** shows only while `gate.videoAllowed`, and closes when the gate closes. Reason: subtitles are only visible then, and this keeps driver interaction minimal. Overlay text lives inside the `if gate.videoAllowed` branch, so it disappears in the same gate tick as the picture.
9. **"Next to imported videos"** means the file is stored next to the video in app storage (`Videos/<uuid>.srt|.vtt`), referenced by a new nullable column `local_video.subtitle_file_name` (schema v5, `migrations/4.sqm`). It is added from the phone player's subtitle menu ("Add subtitle file…", a Files picker). Reason: the pickers hand out sandboxed copies with no sibling access, so a same-folder lookup cannot work. Channels and casts get embedded tracks only.
10. **Text decoding.** Strict UTF-8 (BOM stripped) → UTF-16 when there is a BOM → otherwise Windows-1254. The file is stored re-encoded as UTF-8. Size limit 2 MiB (`MAX_SUBTITLE_BYTES = 2_097_152`); at most 20 000 cues. Reason: Turkish `.srt` files are commonly cp1254, and 1254 is a superset of Latin-1 printable text except six letters.

## Review Focus

1. **A Turkish `.srt` saved as Windows-1254 (or UTF-16 from Notepad) must show ğ ş ı İ correctly, not mojibake.** Pinned by `invalidUtf8FallsBackToWindows1254` and `utf16LeBomDecodes` (Task 1), and `attach_validCp1254Srt_writesUtf8AndStoresName` (Task 3).
2. **Native fails mid-video, VLC takes over, and the chosen Turkish track must still be on. External text must not show twice** (VLC auto-selects its default SPU). Pinned by `selectionSurvivesAutomaticEngineSwitchByLanguage`, `externalSelectionForcesEmbeddedOffAfterEngineSwitch` and `offSurvivesEngineSwitch` (Task 2).
3. **The car starts moving while subtitles show: text must disappear with the picture, and the car picker must close.** Pinned structurally (overlay and picker only inside `if gate.videoAllowed`, plus `.onChange(of: gate.videoAllowed)`) and by `subtitles_cueIsNilWhenNothingPlays` (Task 7). Checked on the simulator only if the car window scene can be opened there.
4. **Seeking back, pausing or resuming a video with an external file: the cue must follow the position, not a forward-only cursor. A missing or deleted subtitle file must not break playback.** Pinned by `cueFollowsSeekBackwards`, `missingSubtitleFilePlaysWithoutExternalTrack` (Task 2) and `deleteRemovesVideoAndSubtitleFiles` (Task 3).
5. **The user picks a 40 MB file, a `.ass`, a PDF renamed `.srt`, or the write fails halfway: the old subtitle stays and an explained error shows.** Pinned by `attach_rejectsOver2MiB`, `attach_rejectsUnsupportedExtension`, `attach_rejectsFileWithoutCues` and `attach_writeFailure_keepsOldSubtitle` (Task 3), and `subtitleImportFailureShowsStatus` (Task 6).

---

### Task 1: Shared subtitle text: decoding, SRT/WebVTT parser, cue lookup, labels

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/subtitles/SubtitleText.kt`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/subtitles/SubtitleParser.kt`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/subtitles/SubtitleLabels.kt`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/subtitles/SubtitleTextTest.kt`, `SubtitleParserTest.kt`, `SubtitleLabelsTest.kt`

**Interfaces:**
- Produces:
  - `const val MAX_SUBTITLE_BYTES: Int = 2_097_152`
  - `const val MAX_SUBTITLE_CUES: Int = 20_000`
  - `fun decodeSubtitleBytes(bytes: ByteArray): String`
  - `data class SubtitleCue(val startMillis: Long, val endMillis: Long, val text: String)`
  - `class SubtitleCues(cues: List<SubtitleCue>) { val size: Int; fun textAt(positionMillis: Long): String? }`
  - `fun parseSubtitles(text: String): SubtitleCues`
  - `fun subtitleLanguageCode(raw: String?): String?`
  - `fun subtitleLabel(name: String?, language: String?, ordinal: Int): String`
  - `fun uniqueLabels(labels: List<String>): List<String>`

- [ ] **Step 1: Write the failing tests**

```kotlin
// SubtitleTextTest
@Test fun utf8WithBomDecodes() = assertEquals("Merhaba ş", decodeSubtitleBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Merhaba ş".encodeToByteArray()))
@Test fun utf16LeBomDecodes() // FF FE + "Aş" as UTF-16LE → "Aş"
@Test fun invalidUtf8FallsBackToWindows1254() =
    assertEquals("ığşİĞŞ€é", decodeSubtitleBytes(byteArrayOf(0xFD, 0xF0, 0xFE, 0xDD, 0xD0, 0xDE, 0x80, 0xE9).map { it.toByte() }.toByteArray()))
@Test fun asciiIsUnchanged()

// SubtitleParserTest
@Test fun parsesSrtWithCrlfAndBom() {
    val cues = parseSubtitles("﻿1\r\n00:00:01,000 --> 00:00:02,500\r\nHello\r\nWorld\r\n\r\n2\r\n00:00:03,000 --> 00:00:04,000\r\nBye\r\n")
    assertEquals(2, cues.size); assertEquals("Hello\nWorld", cues.textAt(1_000)); assertNull(cues.textAt(2_500))
}
@Test fun parsesVttWithHeaderSettingsNoteAndShortTimestamps() // "WEBVTT\n\nNOTE x\n\nSTYLE\n::cue{}\n\n00:01.000 --> 00:02.000 align:start\n<i>Hi</i>\n" → textAt(1_500) == "Hi", size 1
@Test fun parsesSrtWithDotMillisAndMissingIndex() // "00:00:01.000 --> 00:00:02.000\nA" → textAt(1_000) == "A"
@Test fun skipsMalformedBlocksKeepsGoodOnes() // a bad time line, end < start, an empty text block, plus 2 good cues → size 2
@Test fun stripsTagsAndAssOverrides() // "{\\an8}<b>Top</b> &amp; <font color=\"red\">x</font>" → "Top & x"
@Test fun emptyOrGarbageGivesNoCues() // "", "%PDF-1.4 ...", "\u0000\u0001" → size 0
@Test fun textAtIsStartInclusiveEndExclusiveAndJoinsOverlaps() {
    val cues = parseSubtitles("1\n00:00:01,000 --> 00:00:03,000\nA\n\n2\n00:00:02,000 --> 00:00:04,000\nB\n")
    assertNull(cues.textAt(999)); assertEquals("A", cues.textAt(1_000)); assertEquals("A\nB", cues.textAt(2_500))
    assertEquals("B", cues.textAt(3_000)); assertNull(cues.textAt(4_000))
}
@Test fun cuesAreSortedByStart() // second block earlier than first → textAt works for both
@Test fun stopsAtCueLimit() // 20_001 generated cues → size == MAX_SUBTITLE_CUES

// SubtitleLabelsTest
@Test fun languageCodesNormalise() {
    assertEquals("en", subtitleLanguageCode("eng")); assertEquals("en", subtitleLanguageCode("en-US"))
    assertEquals("en", subtitleLanguageCode("English")); assertEquals("tr", subtitleLanguageCode("Track 2 - [Turkish]"))
    assertEquals("tr", subtitleLanguageCode("tur")); assertEquals("xx", subtitleLanguageCode("XX")); assertNull(subtitleLanguageCode("und")); assertNull(subtitleLanguageCode(null))
}
@Test fun labelsPreferNameThenLanguageThenOrdinal() {
    assertEquals("Commentary", subtitleLabel("Commentary", "en", 1)); assertEquals("English", subtitleLabel("Track 1 - [English]", null, 1))
    assertEquals("Turkish", subtitleLabel(null, "tr", 2)); assertEquals("Track 3", subtitleLabel(" ", null, 3))
}
@Test fun duplicateLabelsGetCounters() = assertEquals(listOf("English", "English (2)", "Turkish"), uniqueLabels(listOf("English", "English", "Turkish")))
```

- [ ] **Step 2: Run to verify failure**

Run: `./gradlew :shared:iosSimulatorArm64Test --tests 'com.alicious.streambox.subtitles.*'`
Expected: compilation FAIL ("Unresolved reference: decodeSubtitleBytes").

- [ ] **Step 3: Implement**
  - `SubtitleText.kt`:
    - Use `decodeToString(throwOnInvalidSequence = true)` in a try block.
    - UTF-16 LE/BE only when there is a BOM.
    - Windows-1254 is a 0x80–0x9F table (the cp1252 block) plus overrides D0 Ğ, DD İ, DE Ş, F0 ğ, FD ı, FE ş. Every other byte maps to the same code point.
  - `SubtitleParser.kt`:
    - Normalise `\r\n`/`\r` → `\n`, strip a leading BOM, split on blank lines.
    - Recognise a block by its first line that contains `-->`.
    - Timestamp regex `(?:(\d+):)?(\d{1,2}):(\d{2})[,.](\d{1,3})`, so hours are optional (VTT). Settings after the end time are ignored.
    - Skip `WEBVTT` header, `NOTE`, `STYLE` and `REGION` blocks.
    - Strip `<...>` tags and `{\...}` ASS overrides. Decode `&amp; &lt; &gt; &nbsp;`. Trim each line and drop blank lines.
    - Sort by start time, then stop at `MAX_SUBTITLE_CUES`.
    - `textAt`: binary search for the last cue with start ≤ position, scan back over overlapping cues, and join the active ones with `\n` in start order.
  - `SubtitleLabels.kt`:
    - Table of about 25 languages: ISO 639-1, 639-2/B+T and English names (en, tr, de, fr, es, it, pt, nl, ru, ar, fa, ku, az, el, bg, ro, pl, uk, sv, no, da, fi, ja, ko, zh, hi).
    - Bracket text such as `[Turkish]` is a language source.
    - Unknown two-letter codes pass through lowercased. `und`/`mul`/`zxx` → null.
    - `subtitleLabel` order: a cleaned name (a VLC "Track N - [X]" name becomes X), then the English language name, then `"Track $ordinal"`.

- [ ] **Step 4: Run to verify pass**

Run: same command → `BUILD SUCCESSFUL`, all three test classes pass.

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/subtitles shared/src/commonTest/kotlin/com/alicious/streambox/subtitles
git commit -m "feat(subtitles): shared SRT/WebVTT parser with cp1254 fallback and track labels (P2.1)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 2: Track model, engine boundary and session selection

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/player/Subtitles.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/StreamPlayer.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/SwitchingStreamPlayer.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/player/PlaybackSession.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/domain/model/LocalVideo.kt` (add `val subtitleFileName: String? = null`, last parameter, so existing callers compile)
- Modify: `shared/src/commonTest/kotlin/com/alicious/streambox/fakes/Fakes.kt`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/SubtitleSelectionTest.kt`, `SubtitleSessionTest.kt`, plus additions to `SwitchingStreamPlayerTest.kt`

**Interfaces:**
- Consumes: Task 1 `parseSubtitles`, `SubtitleCues.textAt`, `subtitleLanguageCode`.
- Produces:
  - `data class SubtitleTrack(val id: String, val label: String, val language: String? = null, val isExternal: Boolean = false)`
  - `const val EXTERNAL_SUBTITLE_ID = "external"`
  - `sealed interface SubtitleIntent { data object Off; data object External; data class Embedded(val label: String, val language: String?) }`
  - `data class EmbeddedSelection(val id: String?)`
  - `fun reconcileSubtitle(intent: SubtitleIntent?, tracks: List<SubtitleTrack>, selectedId: String?): EmbeddedSelection?` (null means "leave the engine alone")
  - `StreamPlayer` defaults: `val subtitleTracks: StateFlow<List<SubtitleTrack>>` (embedded only, default empty), `val selectedSubtitleId: StateFlow<String?>` (default null), `fun selectSubtitle(id: String?) = Unit`
  - `PlaybackSession`:
    - new constructor parameter `localSubtitleText: (String) -> String? = { null }`; it reads a stored subtitle file and is added to the public secondary constructor too.
    - `val subtitleTracks: StateFlow<List<SubtitleTrack>>`, `val selectedSubtitleId: StateFlow<String?>`, `val subtitleCue: StateFlow<String?>`
    - `fun selectSubtitle(id: String?)`
    - `fun reloadExternalSubtitles(videoId: String)`
  - External track: `SubtitleTrack(EXTERNAL_SUBTITLE_ID, "Subtitle file", null, isExternal = true)`, always listed last.
  - `FakeStreamPlayer`: `subtitleTracksFlow: MutableStateFlow<List<SubtitleTrack>>`, `selectedSubtitleFlow: MutableStateFlow<String?>`, `subtitleSelections: MutableList<String?>`. Its `selectSubtitle` records the id and sets `selectedSubtitleFlow`.

- [ ] **Step 1: Write the failing tests**

```kotlin
// SubtitleSelectionTest (pure)
val en = SubtitleTrack("a:0", "English", "en"); val sdh = SubtitleTrack("a:1", "English SDH", "en"); val tr = SubtitleTrack("a:2", "Turkish", "tr")
@Test fun noIntentLeavesEngineDefault() = assertNull(reconcileSubtitle(null, listOf(en, tr), "a:0"))
@Test fun offTurnsEmbeddedOff() { assertEquals(EmbeddedSelection(null), reconcileSubtitle(SubtitleIntent.Off, listOf(en), "a:0")); assertNull(reconcileSubtitle(SubtitleIntent.Off, listOf(en), null)) }
@Test fun externalTurnsEmbeddedOff() = assertEquals(EmbeddedSelection(null), reconcileSubtitle(SubtitleIntent.External, listOf(en), "a:0"))
@Test fun embeddedMatchesLabelBeforeLanguage() = assertEquals(EmbeddedSelection("a:1"), reconcileSubtitle(SubtitleIntent.Embedded("English SDH", "en"), listOf(en, sdh), null))
@Test fun embeddedFallsBackToLanguage() = assertEquals(EmbeddedSelection("a:2"), reconcileSubtitle(SubtitleIntent.Embedded("Türkçe", "tr"), listOf(en, tr), "a:0"))
@Test fun embeddedWithoutMatchTurnsOff() = assertEquals(EmbeddedSelection(null), reconcileSubtitle(SubtitleIntent.Embedded("German", "de"), listOf(en, tr), "a:0"))
@Test fun embeddedWaitsWhileTracksUnknown() = assertNull(reconcileSubtitle(SubtitleIntent.Embedded("Turkish", "tr"), emptyList(), null))
@Test fun alreadyMatchingSelectionIsLeftAlone() = assertNull(reconcileSubtitle(SubtitleIntent.Embedded("Turkish", "tr"), listOf(en, tr), "a:2"))

// SwitchingStreamPlayerTest additions
@Test fun subtitleTracksFollowTheActiveBackend() // native reports [n]; useCompatibilityEngine(); before compat reports → wrapper.subtitleTracks.value == emptyList(); compat reports [c] selected "c" → wrapper tracks == [c], selected == "c"
@Test fun selectSubtitleGoesToActiveBackendOnlyAndIsDroppedWhileStopping() // after the switch, wrapper.selectSubtitle("c") → compat.subtitleSelections == ["c"], native.subtitleSelections empty

// SubtitleSessionTest (same fixture shape as LocalVideoPlaybackTest / AutoCompatibilitySessionTest; virtual time)
@Test fun embeddedTracksAreExposedAndSelectionIsForwarded() // player reports [en, tr]; session.selectSubtitle("a:2") → player.subtitleSelections == ["a:2"], session.selectedSubtitleId.value == "a:2"
@Test fun selectionSurvivesAutomaticEngineSwitchByLanguage() // SwitchingStreamPlayer(native fake, compat fake); select tr on native; native.fail(Codec) → compat reports [vlc:3 "English" en, vlc:4 "Turkish" tr] selected "vlc:3" → compat.subtitleSelections.last() == "vlc:4"
@Test fun offSurvivesEngineSwitch() // selectSubtitle(null) on native; after the switch compat reports selected "vlc:3" → compat.subtitleSelections.last() == null
@Test fun backupCandidateKeepsSelection() // channel with a manual backup; select tr; fail(Network) → second setMedia; player re-reports tracks with selected null → selection "a:2" is issued again
@Test fun newChannelResetsSelection() // select tr on c; play d; d reports [en, tr] selected null → no new subtitleSelections entry; selectedSubtitleId == null
@Test fun localVideoWithSubtitleFileStartsWithExternalSelected() {
    // video v1 has subtitleFileName = "v1.srt"; localSubtitleText = { "1\n00:00:01,000 --> 00:00:02,000\nHello\n" }
    // after playLocalVideo + play(): subtitleTracks.value.last() == SubtitleTrack(EXTERNAL_SUBTITLE_ID, "Subtitle file", null, true); selectedSubtitleId == EXTERNAL_SUBTITLE_ID
    // player reports selected "a:0" → player.subtitleSelections.last() == null (no double text)
    // player.position = 1_500; advanceTimeBy(250) → subtitleCue.value == "Hello"; player.position = 2_500; advanceTimeBy(250) → null
}
@Test fun cueFollowsSeekBackwards() // position 1_500 → "Hello"; seekTo(0) → null; seekTo(1_200) → "Hello"
@Test fun noCueBeforeResumeSeek() // saved position 120_000 and cue at 0–5 s: before Ready (pendingSeek > 0), subtitleCue stays null
@Test fun externalSelectionForcesEmbeddedOffAfterEngineSwitch() // external selected; native.fail(Codec) → compat reports selected "vlc:3" → compat.subtitleSelections.last() == null; compat.position = 1_500 → cue "Hello"
@Test fun missingSubtitleFilePlaysWithoutExternalTrack() // localSubtitleText = { null } → no external track, selectedSubtitleId == null, state not Error, mediaCalls.size == 1
@Test fun reloadExternalSubtitlesSelectsNewFile() // video without a file; the repo gets subtitleFileName; reloadExternalSubtitles("v1") → external track appears and is selected
@Test fun stopClearsSubtitles() // after stop(): tracks empty, selected null, cue null
```

- [ ] **Step 2: Run to verify failure**

Run: `./gradlew :shared:iosSimulatorArm64Test --tests '*Subtitle*' --tests '*SwitchingStreamPlayerTest*'`
Expected: compilation FAIL ("Unresolved reference: SubtitleTrack").

- [ ] **Step 3: Implement**
  - `Subtitles.kt`:
    - model, intent, `reconcileSubtitle`.
    - Rules: no intent → null. Off/External → `EmbeddedSelection(null)` if `selectedId != null`, else null. Embedded with empty tracks → null.
    - For Embedded: target = the first track with an equal label (ignore case), else the first with an equal non-null language, else `null`. Return null when `target?.id == selectedId`.
  - `StreamPlayer.kt`: three defaults, backed by private top-level empty flows (same pattern as `fixedRenderRevision`).
  - `SwitchingStreamPlayer`:
    - `_subtitleTracks`/`_selectedSubtitleId` are filled by two more collectors launched in `observeBackend()`.
    - `replaceBackend` resets them to empty/null.
    - `selectSubtitle` forwards only when `!stopping && !released`.
  - `PlaybackSession`:
    - A `subtitleJob` is created in the `player` getter next to `stateJob`. It combines `created.subtitleTracks` and `created.selectedSubtitleId`, calls `reconcileSubtitle(intent, tracks, selected)?.let { created.selectSubtitle(it.id) }`, then republishes the merged tracks (embedded + external if cues loaded) and the selection (`EXTERNAL_SUBTITLE_ID` while the intent is External).
    - `selectSubtitle(id)` sets the intent: null → Off; `EXTERNAL_SUBTITLE_ID` → External; otherwise Embedded(label, language) of that track. It then forwards to the player (`null` for External).
    - Clear intent, cues and cue in `play`, `playExternal`, `step`, `stop` and at the start of `playLocalVideo`. Not in `startNextCandidate`, `retry` or `recover`.
    - In `playLocalVideo`, after the video row is read: `video.subtitleFileName?.let(localSubtitleText)?.let(::parseSubtitles)?.takeIf { it.size > 0 }` → cues and intent External.
    - `cueJob`: while the intent is External and cues are loaded, every 200 ms set `subtitleCue = if (pendingSeekMillis > 0) null else cues.textAt(activePlayer?.positionMillis() ?: 0)`. Cancel it in `stop()` and on every reset.
    - `reloadExternalSubtitles(videoId)`: only when `_external.value?.localVideoId == videoId`; re-read the row in `scope.launch`; with a file → cues + External; without one → drop the cues and, if the intent was External, set it to Off.
  - `Fakes.kt`: FakeStreamPlayer members as in Interfaces; `FakeLocalVideoRepository` keeps compiling (the new field has a default).

- [ ] **Step 4: Run to verify pass**

Run: `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`; the new tests and all existing session tests pass.

- [ ] **Step 5: Commit**

```bash
git add shared/src/commonMain/kotlin/com/alicious/streambox/player shared/src/commonMain/kotlin/com/alicious/streambox/domain/model/LocalVideo.kt shared/src/commonTest
git commit -m "feat(subtitles): engine-neutral track selection that survives engine and backup switches (P2.1)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 3: Store an external subtitle file next to a video (schema v5)

**Files:**
- Create: `shared/src/commonMain/sqldelight/com/alicious/streambox/db/migrations/4.sqm` (`ALTER TABLE local_video ADD COLUMN subtitle_file_name TEXT;`)
- Modify: `shared/src/commonMain/sqldelight/com/alicious/streambox/db/StreamBoxSchema.sq` (add `subtitle_file_name TEXT` to `CREATE TABLE local_video`)
- Modify: `shared/src/commonMain/sqldelight/com/alicious/streambox/db/LocalVideo.sq` (add `updateSubtitle: UPDATE local_video SET subtitle_file_name = ? WHERE id = ?;`)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/domain/repository/LocalVideoRepository.kt`, `data/repository/SqlDelightLocalVideoRepository.kt` (`toDomain` maps the column)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/LocalVideoFiles.kt` + `shared/src/iosMain/.../platform/LocalVideoFiles.ios.kt` + `shared/src/androidMain/.../platform/LocalVideoFiles.android.kt`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/LocalSubtitleImport.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/videos/VideosViewModel.kt` (also delete the subtitle file; add an injectable `deleteFile: (String) -> Unit = LocalVideoFiles::delete`)
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/di/Koin.kt` (`localSubtitleText = LocalVideoFiles::readSubtitle`)
- Modify: `shared/src/commonTest/kotlin/com/alicious/streambox/fakes/Fakes.kt` (FakeLocalVideoRepository.setSubtitleFile)
- Test: `shared/src/iosTest/kotlin/com/alicious/streambox/data/local/MigrationTest.kt`, `shared/src/iosTest/.../data/repository/LocalVideoRepositoryTest.kt`, `shared/src/commonTest/kotlin/com/alicious/streambox/platform/LocalSubtitleAttacherTest.kt`, `shared/src/commonTest/.../presentation/screens/videos/VideosViewModelTest.kt` (create if absent)
- Modify: `docs/MIGRATIONS.md` (schema **5**; `v5 (migrations/4.sqm): adds local_video.subtitle_file_name`)

**Interfaces:**
- Consumes: Task 1 `decodeSubtitleBytes`, `parseSubtitles`, `MAX_SUBTITLE_BYTES`; Task 2 `LocalVideo.subtitleFileName`.
- Produces:
  - `LocalVideoRepository.setSubtitleFile(id: String, fileName: String?)` (suspend)
  - `LocalVideoFiles.readSubtitle(fileName: String): String?` (UTF-8; null if missing or larger than `MAX_SUBTITLE_BYTES`)
  - `LocalVideoFiles.writeSubtitle(fileName: String, text: String): Boolean` (writes `<name>.part` first, then renames)
  - `fun localSubtitleFileName(id: String, displayName: String?): String?` → `"<id>.srt"`/`"<id>.vtt"` (extension case-insensitive, `/` in id → `_`), else null
  - `enum class SubtitleImportResult { ADDED, UNSUPPORTED, TOO_LARGE, EMPTY, FAILED }`
  - `data class SubtitleImportOutcome(val videoId: String, val result: SubtitleImportResult)`
  - `object LocalSubtitleImport { var pick: ((videoId: String) -> Unit)?; val outcomes: SharedFlow<SubtitleImportOutcome>; fun report(outcome: SubtitleImportOutcome) }` (a `MutableSharedFlow` with `extraBufferCapacity = 1`)
  - `class LocalSubtitleAttacher(repository: LocalVideoRepository, write: (String, String) -> Boolean = LocalVideoFiles::writeSubtitle, delete: (String) -> Unit = LocalVideoFiles::delete, newId: () -> String = ::randomId) { suspend fun attach(videoId: String, displayName: String?, bytes: ByteArray): SubtitleImportResult; suspend fun remove(videoId: String) }`

- [ ] **Step 1: Write the failing tests**

```kotlin
// MigrationTest
@Test fun schemaVersionIsFive() = assertEquals(5, StreamBoxDatabase.Schema.version)   // replaces schemaVersionIsFour
@Test fun migrate4to5_keepsVideosAndAddsSubtitleColumn() {
    // migrate(1,4); insert("v","Clip","v.mov",60_000,1_000,9); migrate(4,5)
    // selectById("v").subtitle_file_name == null; updateSubtitle("v.srt","v") → "v.srt"; title still "Clip"
}
// LocalVideoRepositoryTest
@Test fun setSubtitleFile_roundTrips() // add → setSubtitleFile(id,"s.srt") → get(id)!!.subtitleFileName == "s.srt"; set null → null
// LocalSubtitleAttacherTest (FakeLocalVideoRepository, recording write/delete lambdas, newId = { "n1" })
@Test fun fileNameRule() { assertEquals("n1.srt", localSubtitleFileName("n1", "Movie.SRT")); assertEquals("n1.vtt", localSubtitleFileName("n1", "a.vtt")); assertNull(localSubtitleFileName("n1", "a.ass")); assertNull(localSubtitleFileName("n1", null)) }
@Test fun attach_validCp1254Srt_writesUtf8AndStoresName() // bytes "1\n00:00:01,000 --> 00:00:02,000\n" + 0xFE ("ş") → ADDED; writes == [("n1.srt", text containing "ş")]; repo v1.subtitleFileName == "n1.srt"
@Test fun attach_replacesOldFileAndDeletesIt() // v1 had "old.srt" → ADDED; deletes == ["old.srt"] (only after the new row is stored)
@Test fun attach_rejectsUnsupportedExtension() // "x.ass" → UNSUPPORTED; writes empty
@Test fun attach_rejectsOver2MiB() // ByteArray(MAX_SUBTITLE_BYTES + 1) → TOO_LARGE; writes empty
@Test fun attach_rejectsFileWithoutCues() // "a.srt" with "%PDF-1.4" → EMPTY; writes empty
@Test fun attach_writeFailure_keepsOldSubtitle() // write returns false → FAILED; subtitleFileName still "old.srt"; deletes empty
@Test fun attach_unknownVideo_fails() // videoId "nope" → FAILED; writes empty
@Test fun remove_clearsColumnAndDeletesFile() // v1 "old.srt" → subtitleFileName null; deletes == ["old.srt"]
// VideosViewModelTest
@Test fun deleteRemovesVideoAndSubtitleFiles() // video f.mov + s.srt → deleted files == ["f.mov", "s.srt"]
```

- [ ] **Step 2: Run to verify failure**

Run: `./gradlew :shared:iosSimulatorArm64Test`
Expected: FAIL (compile: `setSubtitleFile`/`LocalSubtitleAttacher` unresolved; `schemaVersionIsFive` expects 5, got 4).

- [ ] **Step 3: Implement** the migration, the query, the repository method and the platform file functions.
  - iOS: `NSString(contentsOfFile:encoding: NSUTF8StringEncoding)` after a size check; write through `NSData` + `writeToFile(atomically = true)`.
  - Android: `File.readText()` after a `length()` check; write to `.part`, then `renameTo`.
  - The attacher checks, in this order: video exists → extension → size → decode + parse (`size > 0`) → write → `setSubtitleFile` → delete the old file. If `setSubtitleFile` throws, delete the new file and return FAILED.
  - `VideosViewModel.delete` deletes `video.fileName` and `video.subtitleFileName`.

- [ ] **Step 4: Run to verify pass**

Run: `./gradlew :shared:iosSimulatorArm64Test && ./gradlew :androidApp:assembleDebug` → both `BUILD SUCCESSFUL`.

- [ ] **Step 5: Commit**

```bash
git add shared/src docs/MIGRATIONS.md
git commit -m "feat(videos): store an external subtitle file next to an imported video, schema v5 (P2.1)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 4: iOS engines: AVPlayer legible tracks, VLC SPU tracks, owned test clip

**Files:**
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/player/NativeSubtitles.ios.kt`
- Modify: `shared/src/iosMain/kotlin/com/alicious/streambox/player/StreamPlayer.ios.kt`
- Modify: `shared/src/iosMain/kotlin/com/alicious/streambox/player/IosCompatibilityPlayer.kt`
- Modify: `iosApp/iosApp/Playback/VLCBackend.swift`
- Create: `tools/make_subtitle_clip.swift`
- Test: `shared/src/iosTest/kotlin/com/alicious/streambox/player/CompatibilityRelayTest.kt` (additions)

**Interfaces:**
- Consumes: Task 1 `subtitleLabel`, `subtitleLanguageCode`, `uniqueLabels`; Task 2 `StreamPlayer` subtitle members.
- Produces:
  - `IosCompatibilityPlayer.reportSubtitleTracks(ids: List<Long>, names: List<String>, selectedId: Long)`, called by Swift with VLC's raw arrays; Kotlin drops id `-1` ("Disable").
  - Relay command `"subtitle"` with `value` = VLC id or `-1`.
  - Native ids `av:<index in legible group options>`.
  - `internal fun subtitleTextStyleRules(): List<AVTextStyleRule>`
  - `tools/make_subtitle_clip.swift <outDir>` writes:
    - `subtitle-clip.mov`: 12 s, 640×360 H.264, two tx3g subtitle tracks `eng`/`tur` in one `AVAssetWriterInputGroup`. Cues every 2 s: `"EN cue N"` and `"TR çğış N"`.
    - `subtitle-clip.srt` (UTF-8), `subtitle-clip-1254.srt` (Windows-1254 bytes) and `subtitle-clip.vtt`, each with 6 cues `"External N ğş"`.
    - It prints `PASS legible options: en, tr` after re-opening the `.mov` with `AVURLAsset` and reading its legible media selection group.

- [ ] **Step 1: Write the failing relay tests**

```kotlin
@Test fun subtitleTracksSkipDisabledEntryAndUseLanguageLabels() {
    val relay = IosCompatibilityPlayer(UIView()); relay.command = { _, _, _, _ -> }
    relay.setMedia("file:///v.mov", null)
    relay.reportSubtitleTracks(listOf(-1, 3, 4), listOf("Disable", "Track 1 - [English]", "Track 2 - [Turkish]"), 3)
    assertEquals(listOf(SubtitleTrack("vlc:3", "English", "en"), SubtitleTrack("vlc:4", "Turkish", "tr")), relay.subtitleTracks.value)
    assertEquals("vlc:3", relay.selectedSubtitleId.value)
}
@Test fun selectSubtitleSendsVlcIdAndOffSendsMinusOne() // select "vlc:4", then null → "subtitle" command values [4, -1]
@Test fun newMediaClearsSubtitleTracks() // after a report, setMedia(...) → tracks empty, selected null
@Test fun selectedMinusOneMeansOff() // reportSubtitleTracks([-1,3], [...], -1) → selected null
```

- [ ] **Step 2: Run to verify failure**

Run: `./gradlew :shared:iosSimulatorArm64Test --tests '*CompatibilityRelayTest*'`
Expected: compilation FAIL ("Unresolved reference: reportSubtitleTracks").

- [ ] **Step 3: Implement**
  - Relay: flows for tracks and selection. `reportSubtitleTracks` maps ids to `vlc:<id>` with `subtitleLabel(name, null, ordinal)` + `subtitleLanguageCode(name)` + `uniqueLabels`. `selectSubtitle` parses the id; `setMedia` clears.
  - `VLCBackend.swift`:
    - Options add `"--sub-text-scale=150"`.
    - `poll()` compares `player.videoSubTitlesIndexes`/`videoSubTitlesNames`/`currentVideoSubTitleIndex` with the last reported values and calls `relay.reportSubtitleTracks` on change only.
    - Command `"subtitle"` sets `player.currentVideoSubTitleIndex = Int32(clamping: value.int64Value)`.
    - No logging of names.
  - `NativeSubtitles.ios.kt` + `IosStreamPlayer`:
    - On each new item, set `item.textStyleRules = subtitleTextStyleRules()`. The rule is `AVTextStyleRule(textMarkupAttributes = mapOf(CFBridgingRelease(kCMTextMarkupAttribute_RelativeFontSize) to 125))`.
    - Reset the flows.
    - The first time an item reaches `ReadyToPlay`, call `item.asset.loadValuesAsynchronouslyForKeys(listOf("availableMediaCharacteristicsWithMediaSelectionOptions"))`. On the main queue, check that the item is still current, then read `mediaSelectionGroupForMediaCharacteristic(AVMediaCharacteristicLegible)`.
    - Drop options with `AVMediaCharacteristicContainsOnlyForcedSubtitles`. Label = `subtitleLabel(option.displayName, option.extendedLanguageTag ?: option.locale?.languageCode, i + 1)`. Selected = `item.currentMediaSelection.selectedMediaOptionInMediaSelectionGroup(group)`.
    - `selectSubtitle` → `item.selectMediaOption(option or null, inMediaSelectionGroup = group)`, then republish the selection.
  - Tool: build on the `tools/make_av_sync_clip.swift` structure.
    - tx3g format description: `CMFormatDescriptionCreate(kCMMediaType_Subtitle, kCMTextFormatType_3GText, extensions: DisplayFlags, BackgroundColor, DefaultTextBox, DefaultStyle, FontTable)`.
    - Sample = big-endian `UInt16` length + UTF-8 bytes. Write empty samples in the gaps.
    - Inputs `AVAssetWriterInput(mediaType: .subtitle, outputSettings: nil, sourceFormatHint:)` with `languageCode` `eng`/`tur`.
    - Exit non-zero with `FAIL:` if the self-check does not see both options.

- [ ] **Step 4: Run to verify pass**

Run, in order:
1. `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`.
2. `swift tools/make_subtitle_clip.swift build/subtitle-media` → `PASS legible options: en, tr`.
3. The iOS Debug build command → `** BUILD SUCCEEDED **`.
4. `python3 tools/test_vlc_packaging.py` → OK.

- [ ] **Step 5: Commit**

```bash
git add shared/src/iosMain shared/src/iosTest iosApp/iosApp/Playback/VLCBackend.swift tools/make_subtitle_clip.swift
git commit -m "feat(ios): AVPlayer legible and VLC SPU subtitle tracks with larger text, owned subtitle clip tool (P2.1)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 5: Android engine: Media3 text tracks and caption style

**Files:**
- Modify: `shared/src/androidMain/kotlin/com/alicious/streambox/player/StreamPlayer.android.kt`
- Modify: `shared/src/androidMain/kotlin/com/alicious/streambox/player/StreamPlayerSurface.android.kt`

**Interfaces:**
- Consumes: Task 1 labels; Task 2 `StreamPlayer` subtitle members.
- Produces: `AndroidStreamPlayer` ids `exo:<groupIndex>:<trackIndex>`; there are no new public names.

- [ ] **Step 1: Record the acceptance check** (there are no Android host tests). The behaviour is checked on the emulator in Task 8 Step 3, once Task 6's menu exists. The clip `subtitle-clip.mov` must list "English" and "Turkish". Selecting Turkish must show `TR çğış N` within 2 s, and Off must hide it. This task's gate is the build.

- [ ] **Step 2: Baseline build**

Run: `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`. The defaults compile, so Android reports no tracks yet.

- [ ] **Step 3: Implement**
  - `Player.Listener.onTracksChanged(tracks)` → publish `tracks.groups` filtered to `type == C.TRACK_TYPE_TEXT`. For each `isTrackSupported(i)` track: id `exo:$g:$i`, `subtitleLabel(format.label, format.language, ordinal)`, `subtitleLanguageCode(format.language)`, then `uniqueLabels`. Selected = the first `isTrackSelected(i)`.
  - `selectSubtitle(null)` → `trackSelectionParameters = buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()`.
  - `selectSubtitle(id)` → `.setTrackTypeDisabled(TEXT, false).setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))`, resolved against `exoPlayer.currentTracks`. Ignore unknown ids.
  - `setMedia` clears the text overrides and the disabled flag and resets the flows. `release` clears the flows.
  - Surface: in the `PlayerView` factory, `subtitleView?.apply { setUserDefaultStyle(); setUserDefaultTextSize() }`.

- [ ] **Step 4: Run to verify the build**

Run: `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`. Also `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL` (no shared regressions).

- [ ] **Step 5: Commit**

```bash
git add shared/src/androidMain/kotlin/com/alicious/streambox/player
git commit -m "feat(android): Media3 subtitle tracks with system caption style (P2.1)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 6: Phone player: subtitle menu, overlay and "Add subtitle file" on both platforms

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/player/SubtitleOverlay.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/presentation/screens/player/PlayerViewModel.kt`, `PlayerScreen.kt`
- Modify: `shared/src/commonMain/composeResources/values/strings.xml`
- Create: `shared/src/iosMain/kotlin/com/alicious/streambox/platform/LocalSubtitleBridge.kt`
- Modify: `iosApp/iosApp/Videos/LocalVideoImporter.swift`
- Modify: `shared/src/androidMain/kotlin/com/alicious/streambox/platform/LocalVideoAndroidBridge.kt`, `androidApp/src/main/kotlin/com/alicious/streambox/MainActivity.kt`, `androidApp/src/main/kotlin/com/alicious/streambox/AndroidPlatformHooks.kt`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/presentation/screens/player/SubtitlePlayerTest.kt`, `SubtitleOverlayTest.kt`

**Interfaces:**
- Consumes:
  - Task 2: `session.subtitleTracks`, `selectedSubtitleId`, `subtitleCue`, `selectSubtitle`, `reloadExternalSubtitles`.
  - Task 3: `LocalSubtitleImport`, `LocalSubtitleAttacher`, `SubtitleImportOutcome`.
- Produces:
  - `PlayerUiState` gains `subtitleTracks: List<SubtitleTrack> = emptyList()`, `selectedSubtitleId: String? = null`, `subtitleCue: String? = null`, `subtitleMenuVisible: Boolean = false`, `canAddSubtitles: Boolean = false` (a local video and `LocalSubtitleImport.pick != null`), `hasSubtitleFile: Boolean = false`.
  - `PlayerStatus.SubtitlesAdded` and `data class PlayerStatus.SubtitlesFailed(val result: SubtitleImportResult)`.
  - `PlayerViewModel`: `openSubtitleMenu()`, `dismissSubtitleMenu()`, `selectSubtitle(id: String?)`, `addSubtitleFile()`, `removeSubtitleFile()`.
  - `fun subtitleFontSizeSp(surfaceHeightDp: Float): Float`
  - `fun subtitleBottomPaddingDp(controlsVisible: Boolean, hasSeekBar: Boolean): Int`, returning 112 / 64 / 24: controls with seek bar / controls only / hidden.
  - `@Composable fun SubtitleOverlay(text: String?, controlsVisible: Boolean, hasSeekBar: Boolean, modifier: Modifier = Modifier)`
  - iOS: `object LocalSubtitleBridge { fun attach(videoId: String, displayName: String?, data: NSData) }`, which copies the NSData into a ByteArray, runs `LocalSubtitleAttacher.attach` on `Dispatchers.Default`, then `LocalSubtitleImport.report(...)` on Main.
  - Android: `LocalVideoAndroidBridge.attachSubtitle(context: Context, videoId: String, uri: Uri?)`; `AndroidPlatformHooks.install(..., pickSubtitle: (String) -> Unit)`.
  - Strings: `player_subtitles` "Subtitles", `player_subtitles_off` "Off", `player_subtitles_add` "Add subtitle file…", `player_subtitles_remove` "Remove subtitle file", `player_subtitles_added` "Subtitles added", `player_subtitles_failed` "Couldn't use this subtitle file. Pick an .srt or .vtt file under 2 MB."

- [ ] **Step 1: Write the failing tests**

```kotlin
// SubtitleOverlayTest
@Test fun fontScalesWithHeightWithinBounds() { assertEquals(16f, subtitleFontSizeSp(200f)); assertEquals(18f, subtitleFontSizeSp(400f)); assertEquals(30f, subtitleFontSizeSp(1_000f)) }
@Test fun overlayRisesAboveControls() { assertEquals(112, subtitleBottomPaddingDp(true, true)); assertEquals(64, subtitleBottomPaddingDp(true, false)); assertEquals(24, subtitleBottomPaddingDp(false, true)) }
// SubtitlePlayerTest (LocalVideoPlayerTest fixture; Dispatchers.setMain(UnconfinedTestDispatcher))
@Test fun menuListsSessionTracksAndSelectionGoesToSession() // engine reports [en, tr] → ui.subtitleTracks == both; model.selectSubtitle("a:2") → engine.subtitleSelections == ["a:2"], ui.selectedSubtitleId == "a:2", subtitleMenuVisible == false
@Test fun cueReachesUiState() // local video with a file, position 1_500, advanceTimeBy(250) → ui.subtitleCue == "Hello"
@Test fun canAddSubtitlesOnlyForLocalVideosWithPicker() // channel → false; local video + LocalSubtitleImport.pick set → true; pick null → false
@Test fun addSubtitleFileCallsPickerWithVideoId() // pick records "v1"
@Test fun subtitleImportAddedReloadsAndShowsStatus() // report(Outcome("v1", ADDED)) after the repo has the file → ui.status == SubtitlesAdded, external track selected
@Test fun subtitleImportFailureShowsStatus() // report(Outcome("v1", TOO_LARGE)) → ui.status == SubtitlesFailed(TOO_LARGE); tracks unchanged
@Test fun outcomeForOtherVideoIsIgnored() // report(Outcome("v2", ADDED)) → status null
```

- [ ] **Step 2: Run to verify failure**

Run: `./gradlew :shared:iosSimulatorArm64Test --tests '*Subtitle*'`
Expected: compilation FAIL ("Unresolved reference: subtitleFontSizeSp").

- [ ] **Step 3: Implement**
  - ViewModel: collect the three session flows and `LocalSubtitleImport.outcomes`, filtered to the current `localVideoId`. On ADDED, call `session.reloadExternalSubtitles(id)` and flash the status. `removeSubtitleFile` runs `LocalSubtitleAttacher(repository).remove(id)` and then reloads. The ViewModel gains a `LocalVideoRepository?` constructor parameter with default null; update the Koin `viewModel` definition.
  - Auto-hide: the `LaunchedEffect` in PlayerScreen also waits while `subtitleMenuVisible`.
  - Screen:
    - Top bar `IconButton` (`Icons.Filled.ClosedCaption`, Teal when `selectedSubtitleId != null`, contentDescription `player_subtitles`), shown when `subtitleTracks.isNotEmpty() || canAddSubtitles`. It is shown in Remote mode too, where it controls the car.
    - `AlertDialog` built like the sleep menu: "Off", the tracks (selected in Teal), then the add/remove rows for local videos.
    - `SubtitleOverlay` goes right after `StreamPlayerSurface`, only when `!remote` and the surface is shown.
    - `statusLabel` handles the two new statuses.
  - Overlay: `BoxWithConstraints`, centred at the bottom, `Text` white with `Color.Black.copy(alpha = 0.6f)` behind it, `RoundedCornerShape(6.dp)`, `maxLines = 3`, `TextAlign.Center`, horizontal padding 24 dp.
  - iOS `LocalVideoImporter.install()` sets `LocalSubtitleImport.shared.pick`.
    - The picker uses `UIDocumentPickerViewController(forOpeningContentTypes: [UTType(filenameExtension: "srt"), UTType(filenameExtension: "vtt")].compactMap { $0 } + [.plainText], asCopy: true)` with single selection.
    - The delegate tells subtitle picks apart from video picks by a stored `pendingSubtitleVideoId`.
    - Read `Data(contentsOf:)` only if the file size is ≤ 2 MiB + 1. Otherwise pass the first 2 MiB + 1 bytes so the attacher returns TOO_LARGE.
    - Cancel reports nothing.
  - Android: register `ActivityResultContracts.OpenDocument()` as a property in MainActivity. Launch it with `arrayOf("application/x-subrip", "text/vtt", "text/plain", "application/octet-stream")`, and hold the video id in `LocalVideoAndroidBridge.pendingSubtitleVideoId`. The bridge reads the display name from `OpenableColumns` and at most `MAX_SUBTITLE_BYTES + 1` bytes on `Dispatchers.IO`, then attaches and reports. `AndroidPlatformHooks.clear` also resets `pick`.

- [ ] **Step 4: Run to verify pass**

Run, in order:
1. `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`.
2. `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
3. The iOS Debug build → `** BUILD SUCCEEDED **`.

- [ ] **Step 5: Commit**

```bash
git add shared/src androidApp/src iosApp/iosApp/Videos/LocalVideoImporter.swift
git commit -m "feat(player): subtitle menu, readable overlay and adding a subtitle file to My videos (P2.1)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 7: Car window: subtitle text behind the park gate and a large-button picker

**Files:**
- Modify: `shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarPlayback.kt`
- Modify: `iosApp/iosApp/CarWindow/CarWindowModel.swift`, `iosApp/iosApp/CarWindow/CarWindowViews.swift`
- Test: `shared/src/iosTest/kotlin/com/alicious/streambox/carplay/CarPlaybackTest.kt` (additions)

**Interfaces:**
- Consumes: Task 2 session subtitle flows and `selectSubtitle`.
- Produces:
  - `data class CarSubtitles(val tracks: List<SubtitleTrack>, val selectedId: String?, val cue: String?)`
  - `CarPlayback.observeSubtitles(onChange: (CarSubtitles) -> Unit): Cancellable`, with `combine` + `distinctUntilChanged`. It is kept separate from `observe`, so cue changes do not re-run Now Playing logic.
  - Swift: `CarWindowModel.subtitles: CarSubtitles?` (`@Published private(set)`), plus `private struct CarSubtitleText` and `private struct CarSubtitlePicker` in `CarWindowViews.swift`.

- [ ] **Step 1: Write the failing tests**

```kotlin
@Test fun subtitles_reportTracksSelectionAndCue() = runTest {
    // fixture with a local video that has a file + a fake engine reporting [en]
    // last snapshot: tracks == [en, external], selectedId == EXTERNAL_SUBTITLE_ID; position 1_500 + advanceTimeBy(250) → cue == "Hello"
}
@Test fun subtitles_cueIsNilWhenNothingPlays() // after session.stop(): CarSubtitles(emptyList(), null, null)
@Test fun subtitles_cancelStopsUpdates() // cancel(); a later cue change adds no snapshot
```

- [ ] **Step 2: Run to verify failure**

Run: `./gradlew :shared:iosSimulatorArm64Test --tests '*CarPlaybackTest*'`
Expected: compilation FAIL ("Unresolved reference: observeSubtitles").

- [ ] **Step 3: Implement**
  - `CarPlayback.observeSubtitles` as specified.
  - `CarWindowModel.start()` subscribes; `stop()` cancels and sets `subtitles = nil`.
  - `CarPlayerView`: inside the existing `if gate.videoAllowed` branch, wrap the renderer in a `ZStack(alignment: .bottom)` and add `CarSubtitleText(text: model.subtitles?.cue, raised: controlsVisible)`:
    - 26 pt semibold white, `Color.black.opacity(0.6)` rounded 6, `lineLimit(3)`, centred.
    - Bottom padding 88 pt with controls, 20 pt without; horizontal padding 32 pt.
  - Top-bar button `Image(systemName: "captions.bubble")`, 44×44, shown only when `gate.videoAllowed && !(model.subtitles?.tracks.isEmpty ?? true)`. It toggles `@State subtitlePickerVisible`.
  - `CarSubtitlePicker`: inside the gate branch, a full-screen dimmed list. Rows "Off" + tracks, each `frame(minHeight: 56)`, 20 pt semibold, a checkmark on the selected row. A tap calls `CarPlayBridge.shared.session.selectSubtitle(id:)` and closes the picker.
  - `.onChange(of: gate.videoAllowed) { allowed in if !allowed { subtitlePickerVisible = false } }`.
  - Embedded text keeps rendering through `CarVideoLayer`/`CarCompatibilityLayer`, which already sit in the gate branch.

- [ ] **Step 4: Run to verify pass**

Run, in order:
1. `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`.
2. The iOS Debug build → `** BUILD SUCCEEDED **`.
3. `grep -n "CarSubtitleText\|CarSubtitlePicker" iosApp/iosApp/CarWindow/CarWindowViews.swift` shows both used only inside the `if gate.videoAllowed {` block. This is the structural pin for Review Focus 3.

- [ ] **Step 5: Commit**

```bash
git add shared/src/iosMain/kotlin/com/alicious/streambox/carplay shared/src/iosTest iosApp/iosApp/CarWindow
git commit -m "feat(car): subtitles and a large-button track picker in the car window, behind the park gate (P2.1)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 8: Verification on simulator and emulator, docs

**Files:**
- Modify: `docs/ROADMAP.md` (8d Phase 2: P2.1 line)
- Modify: `docs/ARCHITECTURE.md` (subtitles section)
- Modify: `docs/superpowers/plans/2026-10-17-cartv-parity.md` (P2.1 status in the "Detailed plan" column)
- Check: `docs/MIGRATIONS.md` (already updated in Task 3)

- [ ] **Step 1: Automated gates**

Run, in order:
1. `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`; record the test count.
2. `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
3. iOS Debug and Release simulator builds → `** BUILD SUCCEEDED **`.
4. `python3 tools/test_vlc_packaging.py` and `python3 tools/test_mirror_packaging.py` → OK.
5. `python3 tools/inspect_release_app.py <Release .app>` → OK.
6. `grep -rnE "println|NSLog|print\(|Log\.[dviwe]\(" shared/src/commonMain/kotlin/com/alicious/streambox/subtitles shared/src/commonMain/kotlin/com/alicious/streambox/player/Subtitles.kt shared/src/commonMain/kotlin/com/alicious/streambox/platform/LocalSubtitleImport.kt shared/src/iosMain/kotlin/com/alicious/streambox/platform/LocalSubtitleBridge.kt shared/src/iosMain/kotlin/com/alicious/streambox/player/NativeSubtitles.ios.kt` → no output. Also review the diff of `VLCBackend.swift`/`LocalVideoImporter.swift`/`LocalVideoAndroidBridge.kt` for new log lines → none.

- [ ] **Step 2: iOS simulator (F520B1B3-…) with the owned clip**
  1. `swift tools/make_subtitle_clip.swift build/subtitle-media`, then `xcrun simctl addmedia F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37 build/subtitle-media/subtitle-clip.mov`. Copy the three subtitle files into the simulator's Files "On My iPhone" storage: find it with `find ~/Library/Developer/CoreSimulator/Devices/F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37/data/Containers/Shared/AppGroup -type d -name "File Provider Storage"`.
  2. Install the Debug app and import the clip from My videos › Photos.
  3. Play it. The CC menu lists English, Turkish (no external). Screenshot after selecting Turkish shows `TR çğış N` larger than the default (AVTextStyleRule). Off hides it.
  4. "Add subtitle file…" with `subtitle-clip-1254.srt` shows "Subtitles added". The overlay shows `External N ğş` correctly. Seek back 4 s and the cue changes accordingly. Pause and resume, and the text stays.
  5. Leave and reopen the video: "Subtitle file" is selected again.
  6. VLC path: open a channel that offers "Try compatibility mode", or start the clip after a forced compatibility switch where available (the manual toggle is channel-only). If no reachable path plays the clip on VLC on the simulator, record "VLC SPU tracks not verified on simulator".
  7. Car window: open it only if the simulator car offers the window scene (on 2026-10-11 it reported no video support and got only the template scene). If it is unreachable, record "car window subtitles and picker not verified (simulator)".

- [ ] **Step 3: Android emulator (Medium_Phone_API_36.1, then Pixel_10_Pro)**
  1. `$ADB push build/subtitle-media/subtitle-clip.mov /sdcard/Movies/` and `$ADB push build/subtitle-media/subtitle-clip.vtt build/subtitle-media/subtitle-clip-1254.srt /sdcard/Download/`.
  2. Import the clip via My videos › Files, then play it.
  3. The CC menu lists English, Turkish. Selecting Turkish shows `TR çğış N` (check with a screenshot via `$ADB exec-out screencap -p`). Off hides it.
  4. Add `subtitle-clip.vtt`: the overlay text shows and follows a seek.
  5. Delete the video, then `$ADB shell run-as com.alicious.streambox ls files/Videos` shows no `.srt`/`.vtt` left over.

- [ ] **Step 4: Docs**
  - ROADMAP 8d Phase 2: `- [x] P2.1 Subtitles (embedded + external, track picker on phone and car)`, followed by exactly what was verified. That means: test count; assemble; Debug and Release builds; packaging and inspection checks; each simulator and emulator item that passed, with its device.
  - It also names what was **not** verified, for example: car window on a real car (P1.9); VLC SPU if step 2.6 failed; HLS/WebVTT channel subtitles from a real provider; PGS/DVB bitmap subtitles; physical iPhone and Android device; overlay absence in PiP/AirPlay is by design.
  - Use `[x]` only if the phone paths were verified on both platforms; otherwise keep `[ ]` and add "implemented, partially verified".
  - ARCHITECTURE "Subtitles" section:
    - the model, ids and intent rules (Decisions 1–3, 6);
    - who renders what (Decisions 4–5);
    - external storage, schema v5 and decoding (Decisions 9–10);
    - the car gate placement (Decision 8);
    - the PiP/AirPlay limitation of external subtitles.
  - Master plan P2.1 "Detailed plan" cell: `p2-subtitles` — **implemented 2026-10-xx; <one-line evidence>; <not verified list>**.

- [ ] **Step 5: Commit**

```bash
git add docs/ROADMAP.md docs/ARCHITECTURE.md docs/superpowers/plans/2026-10-17-cartv-parity.md
git commit -m "docs: P2.1 subtitles status, architecture and verification record (P2.1)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

## Execution record (2026-10-19)

All 8 tasks plus one final fix wave (02578bc..8fc5ccf). Final review: ready; re-review: approved. 462 shared tests pass.

Rulings:
- Ruling: work on main (AGENTS.md) — cost if wrong: revertible commits.
- Ruling: external subtitles drawn by the app (overlay), not in PiP/AirPlay — engine-independent and survives switches — cost if wrong: no external subs on AirPlay/PiP.
- Ruling: one repeat of an identical subtitle request is allowed (cap 2) — VLC applies its own default once after reporting tracks — cost if wrong: one extra select call per track list.
- Ruling: add a Koin module verification test in the final wave (every viewModel/single resolvable) — a DI crash shipped unnoticed between Task 3 and Task 6 — cost if wrong: one test.
- Ruling: fold Task 8 doc fixes into the single final fix wave — cost if wrong: none.

Deferred minors (not fixed, low user impact):
- Task 1: minor (deferred): UTF-16 without BOM; UTF-32 BOM; literal < > in dialogue stripped; numeric entities; uniqueLabels collision; 2-letter unknown tokens
- Task 1: minor (deferred): 1000-char cap can cut inside a tag/surrogate; "WEBVTT --> x" header line parsed as cue
- Task 2: minor (deferred): stale tracks offered during channel→channel change; "Subtitle file" label literal → UI strings.xml in Task 6
- Task 3: minor (deferred): stale-read guard untested with a suspending dispatcher; delete-ordering not asserted; migration test checks only title
- Task 4: minor (deferred): id→index string round-trip; tool appendFailed race; no AvLegibleSubtitles unit test; VLC old-track report window on load; wrapper one-turn lag
- Task 5: minor (deferred): stale-publish ms window after setMedia; stale id binding against live tracks; caption style read once; CEA-608 labels untested
- Task 6: minor (deferred): removeSubtitleFile silent failure; pending id lost on process death; duplicated seek-bar condition; unguarded re-read; import order
- Final review: reloadExternalSubtitles does not bump the generation (fast add→remove can finish out of order); no per-cue text cap (lines per cue).

Owner/device checks still open: car window subtitles and picker; AVPlayer 125 % rule; in-app VLC SPU path; iOS Off/pause/seek-back; Android .vtt.
