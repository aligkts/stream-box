# CarTV Parity P1.8 — Android Parity Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Android gets My videos (import from Files / Photos into app storage, phone list, ExoPlayer playback with resume, delete) and QR scanning for the M3U URL field. The Cast tab stays iOS-only, because Android has no car target and no DLNA receiver.

**Architecture:** The shared parts are already platform-neutral: `LocalVideoRepository` (`local_video`, stores a file *name*), `VideosScreen`/`VideosViewModel`, `PlaybackSession.playLocalVideo` (resume, position saving) and the phone player all run unchanged. Phone playback of local videos is not gated on iOS: `App.kt` only checks `LocalVideoFiles.isSupported`, and `PlayerViewModel` calls `playLocalVideo(id, PlaybackSurface.PHONE)` with no car check. Android needs four things:
1. A real `LocalVideoFiles` actual backed by `filesDir/Videos`.
2. A copy pipeline: `LocalVideoAndroidBridge` in shared `androidMain`, the Android twin of iOS `LocalVideoBridge`. It runs on a new pure, tested `LocalVideoImportRunner` in `commonMain` that owns the `ImportStatus` reporting and the IO dispatcher.
3. `MainActivity` registers its activity-result launchers and installs the `LocalVideoImport` / `QrCodeScanner` hooks through a guard that knows which Activity owns them.
4. A small `QrScanActivity` (CameraX preview + bundled ML Kit QR analyzer) that returns text through a process-scoped, tested `QrScanRelay`.

One real Android bug is fixed along the way. `AndroidStreamPlayer.setMedia` always builds a `DefaultHttpDataSource`, which cannot open `file://`. It has to become `DefaultDataSource.Factory(context, httpFactory)`.

**Tech Stack:** Kotlin Multiplatform (commonMain/commonTest/androidMain), Compose Multiplatform 1.11.0, Koin 4.2.1, SQLDelight 2.3.2, AndroidX Activity 1.13.0 (`ActivityResultContracts.OpenMultipleDocuments`, `PickMultipleVisualMedia`), Media3 1.8.0, CameraX 1.4.2 (`camera-camera2`, `camera-lifecycle`, `camera-view`), ML Kit `com.google.mlkit:barcode-scanning:17.3.0` (bundled model). iOS is untouched apart from doc comments.

**Spec:** `docs/superpowers/plans/2026-10-17-cartv-parity.md`, row P1.8 (`p1-android-parity`).

## Global Constraints

Verbatim from the master plan:

- Package `com.alicious.streambox`; single branch `main`; commit per task.
- Never log XTREAM passwords, stream URLs with credentials, media-server tokens, or anything typed in the browser.
- Car video only while `ParkGate.videoAllowed` is true; every new car renderer (VLC, mirroring, browser) uses the same gate and hides already-drawn frames at once.
- Build iOS with Xcode 26.5 (`DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer"`) until P1.6 removes the SDK 27 focus crash.
- New strings English only; the language pass is P3.6.
- Store copy and App Review notes never promise viewing while driving and never claim Apple approved the car window.
- AGENTS.md: EPG, VOD/series, backend and cloud sync stay closed unless ROADMAP opens them. Phases P2.3 (Xtream VOD/series) and anything needing a server must open a ROADMAP item first.

Binding for this plan:

- No `READ_MEDIA_*` / `READ_EXTERNAL_STORAGE` permission. The only new permission is `CAMERA`, requested at runtime inside the scanner, and declared with `<uses-feature android:name="android.hardware.camera.any" android:required="false"/>`.
- Imported files live in `filesDir/Videos`, under generated names (`<uuid>.<ext>`), excluded from Android backup and device transfer.
- Scanned QR text and picked file names/URIs are never logged and never sent to analytics or Crashlytics, because M3U URLs often carry Xtream username/password. New Android files contain no `Log.*` or `println`.
- QR has to work without Google Play services: bundled ML Kit (`com.google.mlkit:barcode-scanning`), never `play-services-code-scanner` or the unbundled `play-services-mlkit-barcode-scanning`.
- The Cast tab stays iOS-only. `CastReceiverControl` gets no Android actual or hook.
- New dependencies go only into `androidApp` (QR) or the existing `shared` `androidMain` set (none needed there). Nothing is added to `commonMain`.
- Commands:
  - Shared tests: `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`. Checked 2026-10-18: `:shared:testDebugUnitTest` (and any Android host-test task) **does not exist**, because the `androidLibrary {}` block configures no host tests. Android-only code is therefore verified by compiling plus the emulator check below, and every testable rule lives in `commonMain`.
  - Android: `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
  - iOS (must not regress): `DEVELOPER_DIR="/Applications/Xcode 26.5.app/Contents/Developer" xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator -destination 'id=F520B1B3-FDE5-48FD-92AC-C15A6EA7FD37' -derivedDataPath build/ios-dd build` → `** BUILD SUCCEEDED **`.
  - Android emulator. AVDs on this Mac, from `~/Library/Android/sdk/emulator/emulator -list-avds`: `Medium_Phone_API_36.1` (API 36.1, Play image, back camera `virtualscene`), `Pixel_10_Pro` (API 37.1, **16 KB page size** image), `Pixel_Tablet` (API 35). `adb` is not on PATH, so use `~/Library/Android/sdk/platform-tools/adb` (below `$ADB`). There is no `ffmpeg`.
    - Start: `~/Library/Android/sdk/emulator/emulator -avd Medium_Phone_API_36.1 -no-snapshot-save -no-boot-anim` (Bash `run_in_background`).
    - Wait for boot: `$ADB wait-for-device shell 'while [ -z "$(getprop sys.boot_completed)" ]; do sleep 1; done'`.
    - Install: `./gradlew :androidApp:installDebug`.
    - Launch: `$ADB shell am start -n com.alicious.streambox/.MainActivity`.
    - Drive the UI with `$ADB shell uiautomator dump /sdcard/ui.xml && $ADB pull /sdcard/ui.xml` plus `$ADB shell input tap X Y`.
    - Screenshots: `$ADB exec-out screencap -p > <scratchpad>/shot.png`, then read the PNG.
    - App files: `$ADB shell run-as com.alicious.streambox ls -l files/Videos`.
    - Test video: record 15–20 s with the emulator Camera app (it lands in MediaStore, so Photos sees it), or `$ADB push <any .mp4 found under ~/Movies or ~/Downloads> /sdcard/Movies/` (Files sees it at once through the SAF Movies root).
- Every commit message ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Decisions

| Decision | Choice | Reason |
|---|---|---|
| Android import picker | `OpenMultipleDocuments()` with `arrayOf("video/*")` for "From Files", `PickMultipleVisualMedia()` with `PickVisualMediaRequest(PickVisualMedia.VideoOnly)` for "From Photos" | Matches iOS multi-select in both pickers (`allowsMultipleSelection`, `selectionLimit = 0`), and the system grants read access per URI, so no media permission is needed (the Photo Picker falls back to `ACTION_OPEN_DOCUMENT` on old devices). |
| Storage | Copy right away into `filesDir/Videos/<uuid>.<ext>` through a `.part` temp file and rename; never persist URI grants | Temporary grants end with the receiving task. The repository already stores names, not paths, so the iOS rule (paths change, names do not) carries over. |
| Duration / size | `MediaMetadataRetriever.setDataSource(file.path)` → `METADATA_KEY_DURATION` (0 when unreadable), `file.length()` | Same fallback as iOS (`0` when not finite). Reading the copied file avoids a second URI read. |
| Copy thread | `LocalVideoImportRunner` runs each `copy` in `withContext(ioDispatcher)` (`Dispatchers.IO` on Android), one item at a time under a `Mutex`, and reports `ImportStatus` on the caller scope (`Dispatchers.Main`) | Keeps multi-GB copies off the main thread and keeps the existing `IMPORTING`/`FAILED` UI, and the logic is unit-testable in `commonTest`. |
| Disk space | Skip an item (count it as failed) when `OpenableColumns.SIZE` is known and greater than `dir.usableSpace - 64 MiB`. Delete the `.part` on any failure or cancel. Delete stale `*.part` files before each batch | A full disk must never leave half files or crash the app. |
| Hooks from the Activity | Launchers are registered as `MainActivity` property initializers (so before `STARTED`). In `onCreate`, before `setContent`, `AndroidPlatformHooks.install(owner = this, …)`. In `onDestroy`, `AndroidPlatformHooks.clear(this)` nulls the hooks only if `this` is still the owner (the same pattern as `AndroidActivityHolder`) | The global hook objects never keep a destroyed Activity alive. A recreated Activity (theme/locale; rotation is already in `configChanges`) installs fresh hooks before the shared UI reads `QrCodeScanner.scan`. |
| Where results go | Picker results → `LocalVideoAndroidBridge.import(applicationContext, uris)` (process-scoped). QR result → process-scoped `QrScanRelay` | Results delivered to a recreated Activity still finish, and copying survives the Activity being destroyed. |
| QR engine | CameraX 1.4.2 (`camera-camera2`, `camera-lifecycle`, `camera-view`) + bundled ML Kit `barcode-scanning:17.3.0`, QR format only, in a dedicated `QrScanActivity` in `androidApp` | Rejected Google Code Scanner (`play-services-code-scanner`): it is tiny and needs no permission, but it does not work without Play services, which the master plan rules out. With the bundled path there is one code path and no fallback to keep in sync. Cost is about 2.4 MB per ABI for the bundled model plus under 1 MB for CameraX. That is acceptable for a Play AAB with ABI splits, and it stays inside `androidApp`. |
| QR fallback if 16 KB alignment fails | If `barcode-scanning:17.3.0`'s native lib fails `zipalign -c -P 16` (Task 4), first try the newest `barcode-scanning` that Gradle resolves. If that also fails, swap the analyzer to ZXing `com.google.zxing:core:3.5.3` (pure Java, ~560 KB) and keep CameraX | Google Play requires 16 KB page support for targetSdk 35+. `Pixel_10_Pro` (ps16k) is the check device. |
| Local playback on Android | `LocalVideoFiles.url` returns `Uri.fromFile(file).toString()` (`file:///data/user/0/…/files/Videos/x.mp4`). `AndroidStreamPlayer` wraps its HTTP factory in `DefaultDataSource.Factory(context, http)`. Resume and seek reuse `PlaybackSession`'s existing pending seek plus `StreamPlayer.positionMillis`/`seekTo` | Today's `DefaultHttpDataSource` cannot open `file://`, and `DefaultDataSource` handles both `file` and `http(s)` with no behavior change for streams. |
| EOF on Android | No code change, but pinned by a test. ExoPlayer reports `Ended` (AVPlayer reports `Paused`), and `isLocalVideoFinished` already accepts both | Reopening or pressing Play on a finished video must restart from 0 on Android too. |
| Car on Android | None. `VideosUiState.carConnected` stays false, so My videos is phone-only and fully usable | Android has no CarPlay. |
| Home entry text | Leave `videos_entry_body` ("…on your phone or car") unchanged in this plan | Rewording changes an existing EN+TR string, which belongs to the P3.6 language pass. Flagged to the owner. |

## Review Focus

1. The picker returns 3 videos and the 2nd is unreadable or the disk is full. The other two are registered in pick order, status ends `FAILED`, and the failed one leaves no row and no file. Pinned by `oneFailingItem_registersOthersAndReportsFailed` (Task 1), plus the emulator `run-as ls files/Videos` check for no `.part` files (Task 3).
2. A multi-GB copy never runs on the main thread, and status never sticks: a cancelled picker reports `IDLE`, and an overlapping second import keeps `IMPORTING` until both finish. Pinned by `copyRunsOnIoDispatcher`, `emptySelection_reportsIdleAndAddsNothing`, `emptySelectionWhileImporting_staysImporting`, `secondImportWhileFirstRuns_keepsImportingUntilBothFinish` (Task 1).
3. The Activity is recreated or destroyed while a picker or the scanner is open. No Activity leaks through the global hooks, and a result lands at most once. Pinned by `QrScanRelayTest.cancel_leavesFieldUntouched`, `result_deliveredOnceTrimmed`, `newScanReplacesOldCallback` (Task 1), plus the owner-guarded `AndroidPlatformHooks.clear` and an emulator `cmd uimode night yes` toggle while the picker is open (Task 3).
4. ExoPlayer plays `file://` from `filesDir`, resumes at the saved spot, and restarts from 0 after EOF (`Ended`). Pinned by `endedLocalVideo_playRestartsFromZero` (Task 1), the existing `resumesWhereItWasLeftOnceReady`, and the emulator resume check (Task 3).
5. Scanned text (often an M3U URL with Xtream credentials) is never logged, and the ML Kit native lib loads on a 16 KB page device. Pinned by the `git diff` grep for `Log\.|println` in new Android files, `zipalign -c -P 16`, and opening the scanner on `Pixel_10_Pro` (Task 4).

---

### Task 1: Shared import runner, QR relay and Android EOF test (pure, commonMain)

**Files:**
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/LocalVideoImportRunner.kt`
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/QrCodeScanner.kt` (add `QrScanRelay`, update KDoc: "a platform app assigns [scan]")
- Modify: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/LocalVideoFiles.kt` (KDoc only: drop "Only iOS keeps them" and "The iOS app assigns", say "the platform app")
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/platform/LocalVideoImportRunnerTest.kt`
- Test: `shared/src/commonTest/kotlin/com/alicious/streambox/platform/QrScanRelayTest.kt`
- Modify test: `shared/src/commonTest/kotlin/com/alicious/streambox/player/LocalVideoPlaybackTest.kt`
- Modify fake: `shared/src/commonTest/kotlin/com/alicious/streambox/fakes/Fakes.kt` (`FakeStreamPlayer`: add `var duration: Long? = null` and `override fun durationMillis(): Long? = duration`, plus `fun end() { mutableState.value = PlaybackState.Ended }`)

**Interfaces (produces):**
```kotlin
// LocalVideoImportRunner.kt
data class ImportedVideo(val title: String, val fileName: String, val durationMillis: Long, val sizeBytes: Long)

/** Title shown in My videos: display name without a 1–5 char alphanumeric extension; blank → "Video". */
fun localVideoTitle(displayName: String?): String

/** "<id>.<ext>": ext from displayName if 1–5 alphanumerics, else mimeExtension (same rule), else "mp4"; lowercased; never contains '/'. */
fun localVideoFileName(id: String, displayName: String?, mimeExtension: String?): String

class LocalVideoImportRunner(
    private val repository: LocalVideoRepository,
    private val scope: CoroutineScope,          // status + repository.add run here (Main on Android)
    private val ioDispatcher: CoroutineDispatcher,
    private val report: (ImportStatus) -> Unit = LocalVideoImport::report,
) {
    /** Copies items one at a time on [ioDispatcher]; null or a thrown exception (not CancellationException) counts as a failure. */
    fun <T> import(items: List<T>, copy: suspend (T) -> ImportedVideo?)
}

// QrCodeScanner.kt
/** Holds the pending field callback across Activity recreation; delivers trimmed, non-blank text at most once. */
class QrScanRelay {
    fun begin(onResult: (String) -> Unit)
    fun deliver(text: String?)
}
```
Runner semantics, decided here:
- An `active` batch counter and a sticky `anyFailed` flag.
- Empty `items`: if `active == 0`, `report(IDLE)` (the user dismissed the picker, as on iOS). Otherwise do nothing.
- Non-empty: `active++` and `report(IMPORTING)` at once. Then, under a `Mutex`, for each item: `withContext(ioDispatcher) { copy(item) }`, and on success `repository.add(title, fileName, durationMillis, sizeBytes)`. After the batch, `active--`. When it reaches 0, `report(if (anyFailed) FAILED else IDLE)` and reset `anyFailed`.

- [ ] **Step 1: Write the failing tests**

`LocalVideoImportRunnerTest` (uses `FakeLocalVideoRepository`, `runTest`, `scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))`, `io = StandardTestDispatcher(testScheduler, "io")`, `statuses = mutableListOf<ImportStatus>()`, `report = statuses::add`):
```kotlin
@Test fun titleAndFileNameRules() {
    assertEquals("Holiday", localVideoTitle("Holiday.MP4"))
    assertEquals("a.b", localVideoTitle("a.b.mov"))
    assertEquals("My clip", localVideoTitle("My clip"))
    assertEquals("Video", localVideoTitle(null)); assertEquals("Video", localVideoTitle(".mp4")); assertEquals("Video", localVideoTitle("  "))
    assertEquals("u1.mov", localVideoFileName("u1", "VID.MOV", null))
    assertEquals("u1.webm", localVideoFileName("u1", "clip", "webm"))
    assertEquals("u1.mp4", localVideoFileName("u1", "x.mp4/evil", "../x"))
    assertFalse(localVideoFileName("u1", "a/b.c/d", null).contains('/'))
}
@Test fun emptySelection_reportsIdleAndAddsNothing()           // statuses == [IDLE], repo empty
@Test fun twoVideos_registeredInPickOrder_thenIdle()           // titles == ["A","B"]; statuses == [IMPORTING, IDLE]
@Test fun oneFailingItem_registersOthersAndReportsFailed()     // item 2 throws IOException-like Exception, item 3 returns null-free success:
                                                               // titles == ["A","C"]; statuses.last() == FAILED; statuses.count { it == IMPORTING } == 1
@Test fun copyRunsOnIoDispatcher()                             // inside copy: assertSame(io, currentCoroutineContext()[CoroutineDispatcher])
@Test fun emptySelectionWhileImporting_staysImporting()        // first copy awaits a CompletableDeferred; import(emptyList()) → statuses == [IMPORTING]; complete → last == IDLE
@Test fun secondImportWhileFirstRuns_keepsImportingUntilBothFinish()
    // first batch blocked on a deferred; second batch [X] started; IDLE not reported until both done;
    // after completing: titles == ["A","X"], statuses == [IMPORTING, IMPORTING, IDLE]
@Test fun failureInFirstBatch_reportedAfterOverlappingSecondSucceeds() // last == FAILED
```
`QrScanRelayTest`:
```kotlin
@Test fun cancel_leavesFieldUntouched()      // begin { got += it }; deliver(null); deliver("late") → got == []
@Test fun result_deliveredOnceTrimmed()      // deliver("  http://h/p.m3u?username=u&password=p \n") twice → got == ["http://h/p.m3u?username=u&password=p"]
@Test fun blank_isIgnored()                  // deliver("   ") → got == []
@Test fun newScanReplacesOldCallback()       // begin(a); begin(b); deliver("x") → a == [], b == ["x"]
```
`LocalVideoPlaybackTest` (Android reports EOF as `Ended`):
```kotlin
@Test fun endedLocalVideo_playRestartsFromZero() = runTest {
    val session = session()
    session.playLocalVideo("v1", PlaybackSurface.PHONE)
    player.play(); runCurrent()                      // resume seek to 120_000 applied
    player.duration = 600_000; player.position = 600_000; player.end(); runCurrent()
    assertTrue(session.isLocalVideoFinished())
    session.resume()
    assertEquals(0L, player.seeks.last())
}
```

- [ ] **Step 2: Run, expect failure**

Run: `./gradlew :shared:iosSimulatorArm64Test`
Expected: compilation fails (`LocalVideoImportRunner`, `localVideoTitle`, `QrScanRelay`, `FakeStreamPlayer.end` unresolved).

- [ ] **Step 3: Implement**

- `LocalVideoImportRunner.kt`: the helpers use `Regex("^[A-Za-z0-9]{1,5}$")` for extensions. The runner is implemented per the semantics above, with `Mutex` from `kotlinx.coroutines.sync`. Each item is caught with `catch (e: CancellationException) { throw e } catch (e: Exception) { failed }`. No logging.
- `QrScanRelay`: `private var pending: ((String) -> Unit)? = null`. `deliver` takes and clears `pending` first, then invokes it if `text?.trim()` is non-empty.
- `Fakes.kt`: the fake additions listed above.

- [ ] **Step 4: Run, expect pass**

Run: `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`, with the new tests listed in `shared/build/test-results/iosSimulatorArm64Test/`.

- [ ] **Step 5: Commit**

```
feat(videos): shared import runner and QR relay for platform pickers (P1.8)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```

---

### Task 2: Android storage, copy pipeline and file:// playback

**Files:**
- Modify: `shared/src/androidMain/kotlin/com/alicious/streambox/platform/LocalVideoFiles.android.kt`
- Create: `shared/src/androidMain/kotlin/com/alicious/streambox/platform/LocalVideoAndroidBridge.kt`
- Modify: `shared/src/androidMain/kotlin/com/alicious/streambox/player/StreamPlayer.android.kt`
- Create: `androidApp/src/main/res/xml/backup_rules.xml`, `androidApp/src/main/res/xml/data_extraction_rules.xml`
- Modify: `androidApp/src/main/AndroidManifest.xml` (`android:fullBackupContent="@xml/backup_rules"`, `android:dataExtractionRules="@xml/data_extraction_rules"` on `<application>`)

**Interfaces:**
- Consumes: `LocalVideoImportRunner`, `localVideoTitle`, `localVideoFileName`, `ImportedVideo` (Task 1). Also `AndroidAppContext.application` (`platform/AppVersion.android.kt`) and Koin `LocalVideoRepository` via `KoinPlatform.getKoin()`.
- Produces:
  ```kotlin
  // LocalVideoFiles.android.kt
  actual object LocalVideoFiles {
      actual val isSupported: Boolean = true
      actual fun url(fileName: String): String?   // Uri.fromFile(..).toString() when the file exists; null for "", names with '/', or missing
      actual fun delete(fileName: String)
  }
  internal fun localVideosDirectory(context: Context): File   // File(context.filesDir, "Videos")

  // LocalVideoAndroidBridge.kt
  object LocalVideoAndroidBridge {
      /** Copies picked videos into filesDir/Videos and registers them; safe to call from any Activity instance. */
      fun import(context: Context, uris: List<Uri>)
  }
  ```
- Approach for `LocalVideoAndroidBridge`:
  - `private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)`.
  - A lazy runner: `LocalVideoImportRunner(KoinPlatform.getKoin().get(), scope, Dispatchers.IO)`.
  - `import` keeps `context.applicationContext`. Before the batch, it deletes `*.part` files in the directory. Then it calls `runner.import(uris) { uri -> copy(appContext, uri) }`.
  - `private suspend fun copy(context, uri): ImportedVideo?`:
    - Query `OpenableColumns.DISPLAY_NAME` and `SIZE`.
    - Get the extension via `MimeTypeMap.getSingleton().getExtensionFromMimeType(contentResolver.getType(uri))`.
    - Build the file name with `localVideoFileName(UUID.randomUUID().toString(), name, ext)`.
    - Space check (see Decisions).
    - Stream copy into `"$fileName.part"` with a 1 MiB buffer, calling `currentCoroutineContext().ensureActive()` between chunks.
    - `renameTo(final)`.
    - Duration via `MediaMetadataRetriever` (`release()` in `finally`; `close()` on API 29+ is the same call).
    - Return `ImportedVideo(localVideoTitle(name), fileName, duration, final.length())`.
    - On any exception, delete the `.part` and the final file, then rethrow so the runner counts a failure.
- `StreamPlayer.android.kt`:
  - Keep `private val appContext = context`.
  - In `setMedia`, `val dataSourceFactory = DefaultDataSource.Factory(appContext, httpFactory)`, where `httpFactory` is today's configured `DefaultHttpDataSource.Factory`.
  - HLS and progressive selection stay unchanged.
- Backup XML: `<full-backup-content><exclude domain="file" path="Videos/"/></full-backup-content>`, and `<data-extraction-rules>` with the same exclude in both `<cloud-backup>` and `<device-transfer>`.

- [ ] **Step 1: No unit test possible.** There is no Android host-test task, and the rules this code relies on are pinned in Task 1. Before editing, record the baseline: `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
- [ ] **Step 2: Implement** the files above. `LocalVideoFiles.android` reads `AndroidAppContext.application`; when it is null, `url` returns null and `delete` does nothing.
- [ ] **Step 3: Verify**
  - `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
  - `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`.
  - `grep -nE "Log\.|println" shared/src/androidMain/kotlin/com/alicious/streambox/platform/LocalVideoAndroidBridge.kt` → no output.
- [ ] **Step 4: Commit**

```
feat(android): store and play My videos from app storage (P1.8)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```

---

### Task 3: MainActivity hooks for import + emulator check of My videos

**Files:**
- Create: `androidApp/src/main/kotlin/com/alicious/streambox/AndroidPlatformHooks.kt`
- Modify: `androidApp/src/main/kotlin/com/alicious/streambox/MainActivity.kt`

**Interfaces:**
```kotlin
internal object AndroidPlatformHooks {
    /** Points the shared hooks at [owner]'s launchers. Call in onCreate before setContent. */
    fun install(owner: ComponentActivity, pickFromFiles: () -> Unit, pickFromPhotos: () -> Unit, scan: ((onResult: (String) -> Unit) -> Unit)?)
    /** Clears the hooks only if [owner] installed the current ones (a newer Activity may already own them). */
    fun clear(owner: ComponentActivity)
}
internal val qrScanRelay = QrScanRelay()   // process-scoped; used in Task 4
```
`install` keeps `WeakReference(owner)` and assigns `LocalVideoImport.pickFromFiles`, `LocalVideoImport.pickFromPhotos` and `QrCodeScanner.scan`. `clear` nulls all three when the stored owner is `owner`.

`MainActivity`:
- Property initializers:
  - `private val pickFiles = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { LocalVideoAndroidBridge.import(applicationContext, it) }`
  - `private val pickPhotos = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { LocalVideoAndroidBridge.import(applicationContext, it) }`
- `onCreate`, before `setContent`: `AndroidPlatformHooks.install(this, { pickFiles.launch(arrayOf("video/*")) }, { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }, scan = null)`. Task 4 fills `scan`.
- `onDestroy`: `AndroidPlatformHooks.clear(this)` next to the existing `AndroidActivityHolder` cleanup.
- A dismissed picker returns an empty list, which the runner reports as `IDLE`.

- [x] **Step 1: Build:** `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
- [x] **Step 2: Emulator check (`Medium_Phone_API_36.1`, commands in Global Constraints).** Record pass/fail for each item:
  1. Home shows the My videos entry, and Videos shows "From Files" and "From Photos".
  2. From Files: pick a pushed `/sdcard/Movies/*.mp4`. The "Copying video…" note shows, then the row appears with title = file name without extension and a non-zero duration. `run-as … ls -l files/Videos` shows exactly one `<uuid>.mp4` and no `.part`.
  3. From Photos: pick a Camera-recorded clip. A second row appears.
  4. Dismiss either picker without choosing. No note stays visible.
  5. Tap a row. The phone player plays it. Seek to ~50 %, go back, stop from the mini player, and reopen. Playback resumes near the saved spot (±5 s, the save interval).
  6. Play to the end, then tap the row or Play. It restarts from 0.
  7. Airplane mode on (`$ADB shell cmd connectivity airplane-mode enable`): the video still plays. Turn airplane mode off again.
  8. While a picker is open, `$ADB shell cmd uimode night yes` (recreates the Activity), then pick. The import still completes once (one new row). Reset with `night no`.
  9. Delete a row. The file disappears from `files/Videos`.
  10. No Cast tab appears anywhere on Android.
- [x] **Step 3: Commit**

```
feat(android): open Files and Photos pickers for My videos (P1.8)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```

---

### Task 4: QR scanning on Android (CameraX + bundled ML Kit)

**Files:**
- Modify: `gradle/libs.versions.toml`:
  - `camerax = "1.4.2"`, `mlkit-barcode = "17.3.0"`.
  - Libraries `androidx-camera-camera2`, `androidx-camera-lifecycle`, `androidx-camera-view` (version.ref `camerax`) and `mlkit-barcode-scanning = { module = "com.google.mlkit:barcode-scanning", version.ref = "mlkit-barcode" }`.
- Modify: `androidApp/build.gradle.kts` (the four `implementation(libs.…)` lines)
- Create: `androidApp/src/main/kotlin/com/alicious/streambox/QrScanActivity.kt`
- Modify: `androidApp/src/main/kotlin/com/alicious/streambox/MainActivity.kt` (scan launcher + hook)
- Modify: `androidApp/src/main/AndroidManifest.xml`:
  - `<uses-permission android:name="android.permission.CAMERA"/>`
  - `<uses-feature android:name="android.hardware.camera.any" android:required="false"/>`
  - `<activity android:name=".QrScanActivity" android:exported="false" android:screenOrientation="unspecified"/>`
- Modify: `androidApp/src/main/res/values/strings.xml`. New strings are EN only:
  - `qr_scan_hint` "Point the camera at the QR code"
  - `qr_camera_denied` "Camera access is off. Allow it in Settings to scan QR codes."
  - `qr_close` "Close"

**Interfaces:**
```kotlin
class ScanQrCode : ActivityResultContract<Unit, String?>() {   // in QrScanActivity.kt
    override fun createIntent(context: Context, input: Unit): Intent
    override fun parseResult(resultCode: Int, intent: Intent?): String?   // RESULT_OK → getStringExtra(EXTRA_TEXT), else null
}
class QrScanActivity : ComponentActivity() { companion object { const val EXTRA_TEXT = "qr_text" } }
```
- `MainActivity`:
  - Property initializer: `private val scanQr = registerForActivityResult(ScanQrCode()) { qrScanRelay.deliver(it) }`.
  - `scan` hook = `{ onResult -> qrScanRelay.begin(onResult); scanQr.launch(Unit) }`, installed only when `packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)`, otherwise `null` (the button stays hidden).
- `QrScanActivity`:
  - Compose content. A full-screen `AndroidView { PreviewView(it) }` with the hint text and a Close button (compose foundation only; `androidApp` already has `compose.foundation`).
  - Camera permission via `registerForActivityResult(RequestPermission())`. If denied, show `qr_camera_denied` and Close, with no Settings deep link in this plan.
  - `ProcessCameraProvider.getInstance(this)` → `bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)`.
  - `ImageAnalysis` uses `STRATEGY_KEEP_ONLY_LATEST` on a single-thread executor (shut down in `onDestroy`). It feeds `InputImage.fromMediaImage(proxy.image!!, proxy.imageInfo.rotationDegrees)` to `BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())`, and closes the proxy in `addOnCompleteListener`.
  - The first non-blank `rawValue`, guarded by an `AtomicBoolean`, does `setResult(RESULT_OK, Intent().putExtra(EXTRA_TEXT, it))` and `finish()`. Back or Close leads to `RESULT_CANCELED`.
  - Never log or toast the value.

- [x] **Step 1: Verify the versions resolve before writing code**
  - Run: `./gradlew :androidApp:dependencies --configuration debugRuntimeClasspath | grep -E "androidx.camera|com.google.mlkit|code-scanner|play-services-mlkit"`.
  - Expected: `androidx.camera:camera-camera2:1.4.2`, `camera-lifecycle:1.4.2`, `camera-view:1.4.2` and `com.google.mlkit:barcode-scanning:17.3.0`, with no `FAILED` or `->` downgrade/upgrade arrows. **No** `play-services-code-scanner` and **no** `play-services-mlkit-barcode-scanning`. *Reality (controller ruling, accepted):* bundled `barcode-scanning:17.3.0` transitively pulls the Java-only client AAR `com.google.android.gms:play-services-mlkit-barcode-scanning` (no model, no native code; the bundled model loads from the APK), so that artifact does appear in the tree.
  - If a version fails to resolve, pick the newest stable that does, and record it in this plan and the commit.
- [x] **Step 2: Implement** the files above.
- [x] **Step 3: Build and alignment check**
  - `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
  - `~/Library/Android/sdk/build-tools/36.1.0/zipalign -c -P 16 -v 4 androidApp/build/outputs/apk/debug/androidApp-debug.apk | grep -E "lib/arm64-v8a/.*\.so|Verification"` → every `.so` reports OK and `Verification successful`. If not, apply the 16 KB fallback from Decisions and re-run.
  - `git diff HEAD --stat` plus `grep -nE "Log\.|println" androidApp/src/main/kotlin/com/alicious/streambox/*.kt` → no output.
- [x] **Step 4: Emulator check**
  1. On `Medium_Phone_API_36.1`: Add source › M3U shows the scan icon. Tapping it shows the camera permission prompt. "Don't allow" shows the denied text, and Close returns with the field unchanged.
  2. Allow, then Back. The field is unchanged.
  3. Decode: generate a QR PNG of `http://example.test/list.m3u` on the Mac with a CoreImage Swift script in the scratchpad (`CIFilter(name: "CIQRCodeGenerator")`). Set it as the virtual-scene wall poster (Emulator › Extended controls › Camera › Virtual scene images › Wall), walk the scene camera to the wall, and confirm the field fills with exactly that text. This needs the emulator GUI. If it cannot be done headlessly, record "QR decode not verified on emulator" and leave it for P1.9.
  4. On `Pixel_10_Pro` (16 KB pages): open the scanner, check that the preview shows and there is no crash, and check `$ADB logcat -d | grep -iE "UnsatisfiedLinkError|barhopper"` → no output.
- [x] **Step 5: Commit**

```
feat(android): scan the M3U URL from a QR code with CameraX and ML Kit (P1.8)

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```

---

### Task 5: Verification and docs

**Files:**
- Modify: `docs/ROADMAP.md` (8d — Ideas from CarTV)
- Modify: `docs/ARCHITECTURE.md` (§ "My videos (Phase 8d)", § "Phone Cast screen (Phase 8d)" last sentence stays)
- Modify: `docs/superpowers/plans/2026-10-17-cartv-parity.md` (row P1.8 status)

- [ ] **Step 1: Full verification, run fresh and record the outputs**
  - `./gradlew :shared:iosSimulatorArm64Test` → `BUILD SUCCESSFUL`. Record the test count from `shared/build/test-results/iosSimulatorArm64Test/*.xml`.
  - `./gradlew :androidApp:assembleDebug` → `BUILD SUCCESSFUL`.
  - The iOS Xcode 26.5 simulator build command from Global Constraints → `** BUILD SUCCEEDED **`.
  - Re-run the Task 3 emulator items 2, 5 and 6 on a fresh install (`$ADB uninstall com.alicious.streambox` first) as the final smoke test.
  - Grep for logs: `git diff 1e25697 -- androidApp shared/src/androidMain | grep -nE "^\+.*(Log\.|println)"` → no output.
- [ ] **Step 2: Docs**
  - ROADMAP 8d:
    - Change the QR line to "QR code for the M3U URL (iOS camera; Android CameraX + ML Kit, no Play services needed)".
    - Add `- [x] My videos and QR on Android (P1.8): …` stating exactly what was verified: unit tests (count), assemble, iOS build, and which emulator items passed on which AVD. Name what was **not** verified: QR decode if item 3 was skipped, physical Android device, a multi-GB file, a full disk.
    - Say the Cast tab stays iOS-only.
  - ARCHITECTURE § My videos: replace "Android has none and hides the entry" with the Android flow: `OpenMultipleDocuments` / `PickMultipleVisualMedia`, `LocalVideoAndroidBridge` → `LocalVideoImportRunner` (IO dispatcher, `ImportStatus`), `filesDir/Videos` excluded from backup, `DefaultDataSource` for `file://`, and hooks installed and cleared per owning Activity. Add one QR sentence (CameraX + bundled ML Kit in `QrScanActivity`, result via `QrScanRelay`, never logged).
  - Master plan row P1.8: append `— **implemented 2026-10-18; <what was verified>; <what was not>**` in the style of P1.4/P1.5/P1.7.
- [ ] **Step 3: Commit**

```
docs: record P1.8 Android My videos and QR parity

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>
```
