# DLNA Receiver (Phase 8c) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let another app on the local network discover "StreamBox (Car)" over DLNA and play a video URL through the shared playback session, with a 10-cast free quota.

**Architecture:** UPnP/DLNA protocol logic (SSDP messages, descriptions, SOAP routing, renderer state, quota) is pure shared Kotlin under `commonMain/dlna`, unit-tested. Swift owns the sockets with `Network.framework` and forwards bytes through a small iosMain bridge. Playback goes through the existing `PlaybackSession`.

**Tech Stack:** Kotlin Multiplatform, SQLDelight settings table, Koin, Swift `Network.framework` (`NWConnectionGroup`, `NWListener`), Python 3 standard library for the test control point.

**Spec:** `docs/superpowers/specs/2026-10-11-dlna-receiver-design.md`

## Global Constraints

- iOS only; no Android receiver. Android must still build.
- Only `http` and `https` media URLs are accepted.
- Never log received URLs or titles; never put them in analytics.
- Friendly name is exactly `StreamBox (Car)`.
- `FREE_CASTS = 10`; the 10th cast is never interrupted; the 11th is refused unless premium.
- Every new user-facing string exists in EN and TR.
- The receiver must never run in a release build outside the car Cast tab; the phone debug screen exists in debug builds only.
- `com.apple.developer.networking.multicast` is applied to simulator builds only (same conditional setting already used for the CarPlay entitlement).
- New Swift files must be added to `iosApp/iosApp.xcodeproj/project.pbxproj` by hand.
- Kotlin tests: `./gradlew :shared:iosSimulatorArm64Test`. iOS build: `xcodebuild -project iosApp/iosApp.xcodeproj -scheme iosApp -sdk iphonesimulator -destination 'id=B364EEE4-7458-41B8-8637-2A6F2FD5ACC5' -derivedDataPath build/ios-dd build`.
- Single branch `main`.

## Review Focus

1. **Sender sends a URL with XML-escaped characters (`&amp;` in a query string):** the played URL is unescaped exactly once. (Task 4)
2. **Header names arrive in any case and with extra spaces (`soapaction`, `SOAPACTION : "…"`):** routing still works. (Tasks 3, 5)
3. **`Play` arrives before any `SetAVTransportURI`:** UPnP error, no crash, nothing plays. (Task 4)
4. **A second `SetAVTransportURI` replaces the first while playing:** the new media plays and is counted separately. (Tasks 1, 4)
5. **Receiver stopped while a request is in flight, or started twice:** no crash, no duplicate sockets. (Task 6)

## File Structure

| File | Responsibility |
|------|----------------|
| `shared/src/commonMain/kotlin/com/alicious/streambox/dlna/CastQuota.kt` | Free-cast counter and gate |
| `.../dlna/DlnaDevice.kt` | Device identity and URLs |
| `.../dlna/SsdpMessages.kt` | M-SEARCH parsing, search responses, NOTIFY |
| `.../dlna/DlnaDescriptions.kt` | Device and service XML |
| `.../dlna/Soap.kt` | SOAP request parsing, response and fault building, XML escaping |
| `.../dlna/DlnaRenderer.kt` | Action handling and transport state |
| `.../dlna/DlnaHttpRouter.kt` | Path and method routing |
| `shared/src/iosMain/kotlin/com/alicious/streambox/dlna/DlnaBridge.kt` | Callback API for Swift, UDN persistence |
| `iosApp/iosApp/Dlna/SsdpSocket.swift`, `DlnaHttpListener.swift`, `DlnaReceiver.swift` | Sockets and lifecycle |
| `tools/dlna_send.py` | Test control point |

---

### Task 1: Settings key-value access and CastQuota

**Files:**
- Modify: `domain/repository/SettingsRepository.kt`, `data/repository/SqlDelightSettingsRepository.kt`, `commonTest/.../fakes/Fakes.kt`, `di/Koin.kt`
- Create: `dlna/CastQuota.kt`
- Test: `commonTest/.../dlna/CastQuotaTest.kt`

**Interfaces:**
- Produces on `SettingsRepository`: `suspend fun getValue(key: String): String?` and `suspend fun setValue(key: String, value: String)`.
- Produces:

```kotlin
class CastQuota(private val settings: SettingsRepository, private val isPremium: () -> Boolean) {
    suspend fun successCount(): Int
    suspend fun canStartCast(): Boolean
    suspend fun recordSuccess()
    companion object { const val FREE_CASTS = 10; const val KEY = "cast_success_count" }
}
```

- Koin: `single { CastQuota(get(), { get<BillingRepository>().canUsePremium() }) }`.

- [ ] **Step 1: Write failing tests** (`FakeSettingsRepository` gains an in-memory map):
  - `freshInstall_canStartCast`.
  - `nineSuccesses_stillAllowed` → `canStartCast()` true, `successCount() == 9`.
  - `tenSuccesses_blocksNext` → false.
  - `premium_neverBlocked` with 25 recorded successes → true.
  - `corruptStoredValue_isTreatedAsZero` (`"abc"` stored) → `successCount() == 0`, allowed.
- [ ] **Step 2:** Run tests. Expected: FAIL, `CastQuota` unresolved.
- [ ] **Step 3:** Implement the two settings methods and `CastQuota`; register in Koin.
- [ ] **Step 4:** Run tests. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(dlna): cast quota`.

---

### Task 2: PlaybackSession.playExternal

**Files:**
- Modify: `player/PlaybackSession.kt`, `analytics/Analytics.kt`
- Test: `commonTest/.../player/PlaybackSessionTest.kt` (add cases)

**Interfaces:**
- Produces:

```kotlin
data class ExternalMedia(val title: String?)
val external: StateFlow<ExternalMedia?>
fun playExternal(title: String?, url: String, onFirstPlaying: () -> Unit = {})
fun pause()
```

- Analytics constants: `CAST_RECEIVED = "cast_received"`, `CAST_PLAY_SUCCEEDED = "cast_play_succeeded"`, `CAST_PLAY_FAILED = "cast_play_failed"`, `CAST_BLOCKED_QUOTA = "cast_blocked_quota"`.

- [ ] **Step 1: Write failing tests:**
  - `playExternal_startsMediaAndExposesTitle`: fake player received the URL; `external.value?.title == "Movie"`; `current.value == null`.
  - `playExternal_disablesNextAndPrevious`.
  - `playExternal_doesNotMarkWatched`: reaching `Playing` leaves `repository.watched` empty.
  - `playExternal_callsOnFirstPlayingOnce`: `Playing`, `Paused`, `Playing` → callback count 1.
  - `playExternal_tracksCastEventsWithoutUrlOrTitle`: `cast_play_succeeded` tracked once; no analytics value contains the host or the title.
  - `playChannelAfterExternal_clearsExternal`.
  - `stop_clearsExternal`.
- [ ] **Step 2:** Run tests. Expected: FAIL, `playExternal` unresolved.
- [ ] **Step 3:** Implement. External playback uses the settings default User-Agent only.
- [ ] **Step 4:** Run tests. Expected: PASS, including all earlier `PlaybackSessionTest` cases.
- [ ] **Step 5:** Commit: `feat(player): external media playback in session`.

---

### Task 3: SSDP messages, device identity, descriptions

**Files:**
- Create: `dlna/DlnaDevice.kt`, `dlna/SsdpMessages.kt`, `dlna/DlnaDescriptions.kt`
- Test: `commonTest/.../dlna/SsdpMessagesTest.kt`, `DlnaDescriptionsTest.kt`

**Interfaces:**
- Produces:

```kotlin
data class DlnaDevice(val udn: String, val baseUrl: String, val friendlyName: String = "StreamBox (Car)") {
    val location: String  // "$baseUrl/device.xml"
}
data class SsdpSearch(val target: String)
object SsdpMessages {
    const val GROUP = "239.255.255.250"; const val PORT = 1900
    fun parseSearch(datagram: String): SsdpSearch?
    fun searchResponses(search: SsdpSearch, device: DlnaDevice): List<String>
    fun notifyAlive(device: DlnaDevice): List<String>
    fun notifyByeBye(device: DlnaDevice): List<String>
}
object DlnaDescriptions {
    fun device(device: DlnaDevice): String
    fun service(name: String): String?   // "avtransport" | "rendering" | "connection"
}
```

  Service paths: SCPD `/scpd/<name>.xml`, control `/control/<name>`, events `/event/<name>`. `udn` is stored and passed as `uuid:<value>`.

- [ ] **Step 1: Write failing tests:**
  - `parseSearch_acceptsMediaRendererSearch` and `_acceptsSsdpAll`.
  - `parseSearch_isCaseInsensitiveOnHeaderNamesAndTrimsValues` (`st :  ssdp:all `, `man: "ssdp:discover"`).
  - `parseSearch_rejectsNotify`, `_rejectsMissingOrWrongMan`, `_rejectsGarbage`, `_rejectsEmpty`.
  - `searchResponses_ssdpAll_returnsOnePerAdvertisedTarget` → 6 responses (root device, uuid, MediaRenderer, three services).
  - `searchResponses_specificTarget_returnsExactlyOneWithThatST`.
  - `searchResponses_unrelatedTarget_returnsNone` (`urn:schemas-upnp-org:device:MediaServer:1`).
  - `searchResponse_carriesLocationUsnAndMaxAge1800`.
  - `notifyByeBye_usesNtsByebye`; `notifyAlive_usesNtsAliveAndLocation`.
  - `deviceXml_containsUdnFriendlyNameAndThreeServices` with their control URLs.
  - `deviceXml_escapesFriendlyName` (device named `A & B`).
  - `service_unknownName_isNull`; `service_avtransport_listsSetAVTransportURIAndPlay`.
- [ ] **Step 2:** Run tests. Expected: FAIL.
- [ ] **Step 3:** Implement. All SSDP messages end with a blank line and use CRLF.
- [ ] **Step 4:** Run tests. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(dlna): SSDP messages and device descriptions`.

---

### Task 4: SOAP and DlnaRenderer

**Files:**
- Create: `dlna/Soap.kt`, `dlna/DlnaRenderer.kt`
- Test: `commonTest/.../dlna/SoapTest.kt`, `DlnaRendererTest.kt`

**Interfaces:**
- Produces:

```kotlin
data class SoapRequest(val service: String, val action: String, val args: Map<String, String>)
data class SoapResult(val httpStatus: Int, val body: String)
object Soap {
    fun parse(soapActionHeader: String?, body: String): SoapRequest?
    fun response(service: String, action: String, values: Map<String, String>): SoapResult   // 200
    fun fault(code: Int, description: String): SoapResult                                   // 500
    fun unescape(text: String): String
    fun escape(text: String): String
}
class DlnaRenderer(
    private val session: PlaybackSession,
    private val quota: CastQuota,
    private val analytics: Analytics,
) {
    val status: StateFlow<DlnaStatus>
    suspend fun handle(request: SoapRequest): SoapResult
    fun reset()
}
sealed interface DlnaStatus {
    data object Waiting : DlnaStatus
    data class Receiving(val title: String?) : DlnaStatus
    data object QuotaExceeded : DlnaStatus
}
```

  `service` is `avtransport`, `rendering`, or `connection`, derived from the action URN. Title comes from `<dc:title>` inside `CurrentURIMetaData`, which arrives XML-escaped.

- [ ] **Step 1: Write failing tests** (`SoapTest`):
  - `parse_readsServiceActionAndArguments` for a `SetAVTransportURI` envelope.
  - `parse_unescapesArgumentValuesOnce`: `http://h/a?x=1&amp;y=2` → `http://h/a?x=1&y=2`; `&amp;amp;` → `&amp;`.
  - `parse_acceptsQuotedAndUnquotedSoapActionHeader`.
  - `parse_missingHeaderOrMalformedBody_isNull`.
  - `fault_containsUpnpErrorCodeAndStatus500`.
  - `response_escapesValues`.
- [ ] **Step 2: Write failing tests** (`DlnaRendererTest`, using `FakeStreamPlayer` through a real `PlaybackSession`):
  - `setUri_thenPlay_startsExternalPlayback` with the unescaped URL.
  - `play_withoutUri_returnsFault701_andPlaysNothing`.
  - `setUri_nonHttpScheme_returnsFault714` (`rtsp://`, `file://`, empty).
  - `setUri_quotaExhausted_returnsFault801_andStatusQuotaExceeded`.
  - `reachingPlaying_recordsOneQuotaSuccessPerSetUri`: play, pause, play → 1; a second `SetAVTransportURI` + play → 2.
  - `failedStream_isNotCounted`.
  - `tenthCastIsAccepted_eleventhIsRefused`.
  - `transportInfo_mapsEveryPlaybackState`: no media → `NO_MEDIA_PRESENT`; after set → `STOPPED`; `Buffering` → `TRANSITIONING`; `Playing` → `PLAYING`; `Paused` → `PAUSED_PLAYBACK`; `Error` → `STOPPED`.
  - `pause_and_stop_driveTheSession`.
  - `seek_returnsFault710`.
  - `setMute_mapsToPlayerMute`; `getVolume_reports100`; `setVolume_isAcceptedAndIgnored`.
  - `getProtocolInfo_listsHlsMp4AndMpegTs`.
  - `unknownAction_returnsFault401`.
  - `titleFromDidlMetadata_isExposedInStatus`; `missingMetadata_givesNullTitle`.
  - `noAnalyticsEventContainsUrlOrTitle`.
- [ ] **Step 3:** Run tests. Expected: FAIL.
- [ ] **Step 4:** Implement `Soap` (string-based extraction; no XML library) and `DlnaRenderer`.
- [ ] **Step 5:** Run tests. Expected: PASS.
- [ ] **Step 6:** Commit: `feat(dlna): SOAP handling and renderer`.

---

### Task 5: HTTP router and Swift bridge

**Files:**
- Create: `dlna/DlnaHttpRouter.kt`, `iosMain/.../dlna/DlnaBridge.kt`
- Modify: `di/Koin.kt`
- Test: `commonTest/.../dlna/DlnaHttpRouterTest.kt`

**Interfaces:**
- Produces:

```kotlin
data class DlnaHttpRequest(val method: String, val path: String, val headers: Map<String, String>, val body: String)
data class DlnaHttpResponse(val status: Int, val headers: Map<String, String>, val body: String)
class DlnaHttpRouter(private val renderer: DlnaRenderer, private val device: () -> DlnaDevice) {
    suspend fun handle(request: DlnaHttpRequest): DlnaHttpResponse
}
// iosMain
object DlnaBridge {
    fun configure(baseUrl: String)                       // builds DlnaDevice with the persisted UDN
    fun handleSearch(datagram: String): List<String>
    fun aliveMessages(): List<String>
    fun byeByeMessages(): List<String>
    fun handleHttp(method: String, path: String, headers: Map<String, String>, body: String,
                   completion: (Int, Map<String, String>, String) -> Unit)
    fun observeStatus(onChange: (DlnaStatus) -> Unit): Cancellable
    fun reset()
}
```

  The UDN is read from settings key `dlna_udn`, generated with `randomId()` and stored if absent. `handleHttp` runs on the main dispatcher and always calls `completion` exactly once.

- [ ] **Step 1: Write failing tests:**
  - `getDeviceXml_returns200Xml`; `getScpd_knownAndUnknown` → 200 / 404.
  - `postControl_dispatchesToRenderer` → 200 for `GetTransportInfo`.
  - `postControl_headerNameCaseInsensitive` (`soapaction`).
  - `postControl_malformedSoap_returnsFault402`.
  - `subscribe_returnsSidAndTimeout`; `unsubscribe_returns200`.
  - `unknownPath_returns404`; `getOnControlPath_returns405`.
  - `xmlResponses_haveContentTypeTextXmlUtf8`.
- [ ] **Step 2:** Run tests. Expected: FAIL.
- [ ] **Step 3:** Implement the router, register `DlnaRenderer` and the router in Koin, implement `DlnaBridge`.
- [ ] **Step 4:** Run tests and the iOS build. Expected: PASS, BUILD SUCCEEDED.
- [ ] **Step 5:** Commit: `feat(dlna): HTTP router and Swift bridge`.

---

### Task 6: Swift transport, debug screen, and simulator integration

**Files:**
- Create: `iosApp/iosApp/Dlna/SsdpSocket.swift`, `DlnaHttpListener.swift`, `DlnaReceiver.swift`, `tools/dlna_send.py`
- Create: `shared/src/commonMain/kotlin/com/alicious/streambox/platform/DebugBuild.kt` (+ `.ios.kt`, `.android.kt`), `platform/CastReceiverControl.kt` (+ actuals)
- Modify: `iosApp/iosApp/Info.plist`, `iosApp/iosApp/iosApp.entitlements`, `project.pbxproj`, `iosApp/iosApp/iOSApp.swift`, `presentation/screens/settings/SettingsScreen.kt`, both `strings.xml`

**Interfaces:**
- Consumes: `DlnaBridge` (Task 5).
- Produces (Swift): `final class DlnaReceiver { static let shared; func start(); func stop(); var isRunning: Bool }`.
- Produces (Kotlin): `expect val isDebugBuild: Boolean`; `object CastReceiverControl { var start: (() -> Unit)?; var stop: (() -> Unit)?; val status: StateFlow<String> }`, assigned from Swift at launch so the Compose debug row can drive the Swift receiver.

Strings: `NSLocalNetworkUsageDescription` — EN "StreamBox uses the local network so other apps can send video to it while the Cast screen is open." / TR "StreamBox, Cast ekranı açıkken diğer uygulamaların video gönderebilmesi için yerel ağı kullanır." Debug row label "Cast receiver (debug)" is not localized and not shown in release.

- [ ] **Step 1:** Add `com.apple.developer.networking.multicast = true` to `iosApp.entitlements` and the localized usage description (via `InfoPlist.strings` for `en` and `tr`, added to the project).
- [ ] **Step 2:** Implement `DlnaHttpListener`: `NWListener` on port 0; per connection read until `\r\n\r\n`, then `Content-Length` bytes (cap 64 KB, else `400`); lowercase header names; call `DlnaBridge.handleHttp`; write status line, headers, `Content-Length`, `Connection: close`, body; close.
- [ ] **Step 3:** Implement `SsdpSocket`: `NWConnectionGroup` with `NWMulticastGroup` for `239.255.255.250:1900`; on each message call `DlnaBridge.handleSearch` and `message.reply` each response; send `aliveMessages()` on start and every 60 s; send `byeByeMessages()` on stop.
- [ ] **Step 4:** Implement `DlnaReceiver`: resolve the local IPv4 (`getifaddrs`, first non-loopback `en*` / `bridge*`), start the listener, call `DlnaBridge.configure("http://<ip>:<port>")`, start SSDP. `start()` while running and `stop()` while stopped are no-ops. `stop()` cancels in-flight connections and calls `DlnaBridge.reset()`.
- [ ] **Step 5:** Add `isDebugBuild` and `CastReceiverControl`; wire them in `iOSApp.swift` under `#if DEBUG`; add the Settings row, shown only when `isDebugBuild` and `CastReceiverControl.start != null`, displaying the status text and toggling start/stop.
- [ ] **Step 6:** Write `tools/dlna_send.py` (standard library only): `discover` (M-SEARCH for MediaRenderer, print location and friendly name), `play <url> [--title T]` (SetAVTransportURI then Play, then poll `GetTransportInfo` until `PLAYING` or 20 s), `pause`, `stop`, `info`. Exit code non-zero on any SOAP fault, printing the UPnP error code.
- [ ] **Step 7:** Build and launch on the iOS 27 simulator; in Settings start the receiver. Expected status: waiting.
- [ ] **Step 8:** Run `python3 tools/dlna_send.py discover`. Expected: one device, `StreamBox (Car)`.
- [ ] **Step 9:** Run `python3 tools/dlna_send.py play <a playable HLS URL> --title Test`. Expected: prints `PLAYING`; the phone shows the video; Settings status shows receiving. Then `pause` → `info` prints `PAUSED_PLAYBACK`; `stop` → `STOPPED`.
- [ ] **Step 10:** Run `play rtsp://example.test/x`. Expected: exit non-zero, UPnP error `714`.
- [ ] **Step 11:** Stop the receiver in Settings; `discover` finds nothing. Start, stop, start again; `discover` finds exactly one device.
- [ ] **Step 12:** Build a Release configuration for the simulator and confirm the Settings row is absent.
- [ ] **Step 13:** Commit: `feat(dlna): socket transport, debug receiver screen, test control point`.

---

### Task 7: Favorites paywall removal and documentation

**Files:**
- Modify: `presentation/screens/channels/ChannelsViewModel.kt`, `ChannelsScreen.kt`, `favorites/FavoritesViewModel.kt`, `FavoritesScreen.kt`, `di/Koin.kt`, `docs/ROADMAP.md`, `docs/PRD.md`, `docs/ARCHITECTURE.md`, `docs/STORE.md`
- Test: `commonTest/.../presentation/screens/favorites/FavoriteGateTest.kt`

**Interfaces:**
- `ChannelsViewModel` and `FavoritesViewModel` no longer take `BillingRepository`; `consumePaywallRequest` and `onOpenPaywall` are removed from these two screens.

- [ ] **Step 1: Write failing test** `toggleFavorite_worksWhenNotPremium`: build `ChannelsViewModel` with the fake repository (no billing argument), toggle a favorite, assert the repository shows it favorited.
- [ ] **Step 2:** Run tests. Expected: FAIL (constructor still requires billing).
- [ ] **Step 3:** Remove the gate from both view models and screens; update Koin and the navigation call sites.
- [ ] **Step 4:** Run tests and both platform builds. Expected: PASS, both green.
- [ ] **Step 5:** Docs: under ROADMAP 8c list this plan's tasks, check the finished ones, and leave open "Car Cast tab (after 8a car browser)", "Real senders on device (after multicast entitlement)", and "RevenueCat activation". Record the multicast entitlement and the quota behaviour in `STORE.md` and `PRD.md`; add the `dlna` package and Swift transport to `ARCHITECTURE.md`.
- [ ] **Step 6:** Commit: `feat: favorites are free; docs for DLNA receiver`.

---

## Deferred (not in this plan)

- **Car Cast tab** (spec §5.8): needs the Phase 8a car browser, which waits for a testable CarPlay display.
- **RevenueCat activation** (spec §9).
