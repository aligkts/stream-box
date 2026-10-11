# DLNA Receiver — Design (Phase 8c)

**Date:** 2026-10-11
**Status:** Awaiting review
**Scope:** Phase 8c — receiving casts from other apps, plus the cast quota. RevenueCat activation is a
separate follow-up step (§9).

## 1. Goal

While StreamBox is on the car display with its Cast tab open, another app on the same local network
can pick "StreamBox (Car)" from its cast menu and the video plays on the car display.

Success means: a DLNA control point discovers the receiver, sends a video URL, and StreamBox plays it
through the shared playback session; play, pause, and stop from the sender work.

## 2. Decisions already made

- The receiver runs **only while a car is connected and the car's Cast tab is open**. It is never on
  in the background or on the phone alone in release builds.
- **Paywall model:** 10 successful casts are free, then Pro (one-time purchase). The 10th cast is
  never interrupted. Playing your own channels stays free and unlimited.
- iOS only. Android has no car display, so it gets no receiver.

## 3. Constraints

- Discovery needs UDP multicast, which on a real device requires the
  `com.apple.developer.networking.multicast` entitlement. The request is being submitted by the account owner; until
  approved it is applied to simulator builds only, like the CarPlay entitlement.
- Only `http` and `https` media URLs are accepted.
- Never log received URLs, and never put them in analytics.
- Every new user-facing string exists in EN and TR.
- The car Cast tab depends on the car browser (Phase 8a, Task 5), which is not built yet. Everything
  else in this spec can be built and tested first through the debug screen in §5.7.

## 4. Approach

Protocol logic lives in shared Kotlin as pure functions and a small state machine, fully covered by
unit tests. Swift owns only the sockets (`Network.framework`) and passes bytes in and out.

Rejected:

- **All Swift:** the project has no Swift test target, so the protocol logic would be untested.
- **Ktor server in Kotlin/Native:** its UDP sockets cannot join a multicast group.

## 5. Components

### 5.1 `SsdpMessages` (Kotlin, `commonMain/dlna/`)

- `parseSearch(datagram: String): SsdpSearch?` — returns the search target (`ST`) of a valid
  `M-SEARCH * HTTP/1.1` with `MAN: "ssdp:discover"`, otherwise null.
- `searchResponses(search, device): List<String>` — one response per matching target.
- `notifyAlive(device): List<String>` and `notifyByeBye(device): List<String>`.

Targets answered: `ssdp:all`, `upnp:rootdevice`, `uuid:<udn>`,
`urn:schemas-upnp-org:device:MediaRenderer:1`, and the three service types
`AVTransport:1`, `RenderingControl:1`, `ConnectionManager:1`. `CACHE-CONTROL: max-age=1800`.

### 5.2 `DlnaDevice` and descriptions (Kotlin)

- `DlnaDevice(udn: String, friendlyName: String, baseUrl: String)`.
- The UDN is a UUID generated once and stored in `app_setting` (`dlna_udn`), so senders recognise the
  same device across launches.
- Friendly name: **"StreamBox (Car)"**.
- `DlnaDescriptions` produces the device description XML and the three service description XMLs.

### 5.3 `DlnaHttpRouter` (Kotlin)

`handle(request: DlnaHttpRequest): DlnaHttpResponse`, where a request is method, path, headers, and
body text.

| Request | Response |
|---------|----------|
| `GET /device.xml` | device description |
| `GET /scpd/{avtransport,rendering,connection}.xml` | service description |
| `POST /control/{avtransport,rendering,connection}` | SOAP action result (§5.4) |
| `SUBSCRIBE /event/*` | `200` with a generated `SID` and `TIMEOUT: Second-1800`; no events are sent |
| `UNSUBSCRIBE /event/*` | `200` |
| anything else | `404` |

Malformed SOAP returns UPnP error `402`; an unknown action returns `401`.

### 5.4 `DlnaRenderer` (Kotlin)

Maps SOAP actions onto `PlaybackSession` and reports transport state.

| Service | Action | Behaviour |
|---------|--------|-----------|
| AVTransport | `SetAVTransportURI` | Validate scheme, check quota (§5.6), store URL and title from the DIDL metadata; state `STOPPED` |
| | `Play` | `session.playExternal(title, url)` |
| | `Pause` | pause the session |
| | `Stop` | stop the session; state `STOPPED` |
| | `Seek` | UPnP error `710` (seek mode not supported) |
| | `GetTransportInfo` | `NO_MEDIA_PRESENT` / `STOPPED` / `TRANSITIONING` / `PLAYING` / `PAUSED_PLAYBACK`, derived from the session state |
| | `GetPositionInfo`, `GetMediaInfo` | current URI and title; times reported as `NOT_IMPLEMENTED` |
| | `GetDeviceCapabilities`, `GetTransportSettings`, `GetCurrentTransportActions` | static values |
| RenderingControl | `GetVolume` / `SetVolume` | reports 100; set is accepted and ignored (the car controls volume) |
| | `GetMute` / `SetMute` | mapped to the player's mute |
| ConnectionManager | `GetProtocolInfo` | sink list: HLS, MP4, MPEG-TS over `http-get` |
| | `GetCurrentConnectionIDs`, `GetCurrentConnectionInfo` | static single connection |

Errors: a non-http(s) URL → UPnP `714` (illegal MIME type / unsupported resource); quota exhausted →
UPnP `801` (access denied).

### 5.5 `PlaybackSession.playExternal` (Kotlin)

- `fun playExternal(title: String?, url: String)` plays media that is not a channel.
- New `external: StateFlow<ExternalMedia?>` (`title`, no URL exposed to UI); `current` is null while
  external media plays, and next/previous are disabled.
- External media is **not** written to recently watched.
- Analytics: `cast_received`, `cast_play_succeeded`, `cast_play_failed`, `cast_blocked_quota`, all
  without URL or title.

### 5.6 `CastQuota` (Kotlin)

- `FREE_CASTS = 10`, counter stored in `app_setting` (`cast_success_count`).
- `canStartCast(): Boolean` — true when premium, or when the count is below 10.
- `recordSuccess()` — called once per accepted `SetAVTransportURI`, the first time that media
  reaches `Playing`. A cast that never starts is not counted.
- Premium is read through the existing `BillingRepository.canUsePremium()`. While
  `PAYWALL_ENABLED` is false that is always true, so the counter runs but nothing is blocked until the
  paywall is switched on (§9).

### 5.7 Swift transport (`iosApp/iosApp/Dlna/`)

- `SsdpSocket`: `NWConnectionGroup` on `239.255.255.250:1900`. Passes each datagram to
  `SsdpMessages.parseSearch` and replies unicast with the returned responses. Sends `notifyAlive` on
  start and every 60 s, `notifyByeBye` on stop.
- `DlnaHttpListener`: `NWListener` on an ephemeral TCP port. Reads one request per connection
  (headers plus `Content-Length` body, 64 KB cap), calls the router, writes the response, closes.
- `DlnaReceiver`: `start()`, `stop()`, and a status callback with
  `stopped | waiting | receiving(title) | quotaExceeded | failed(reason)`. Resolves the local IPv4
  address for the description URL; if there is none, status is `failed`.
- **Debug screen:** in debug builds only, Settings shows a "Cast receiver (debug)" row that starts and
  stops the receiver on the phone and shows its status. It does not exist in release builds.

### 5.8 Car Cast tab (after Phase 8a Task 5)

A fourth tab, "Cast". Showing it starts the receiver; leaving it or disconnecting the car stops it.
It displays the status from §5.7: waiting ("Choose StreamBox (Car) in another app"), receiving, or
quota exceeded ("Upgrade to Pro on your iPhone").

### 5.9 Project configuration

- `NSLocalNetworkUsageDescription` in `Info.plist`, EN and TR.
- `com.apple.developer.networking.multicast` in `iosApp.entitlements` (simulator builds only until
  approved).
- `tools/dlna_send.py`: a standard-library Python control point for testing — discover, fetch the
  description, `SetAVTransportURI`, `Play`, `GetTransportInfo`, `Stop`.

### 5.10 Favorites paywall removal

`ChannelsViewModel` currently consults billing for favorites. That gate is removed: favorites are
free, matching the decision that only casts are paid.

## 6. Data flow

1. Car Cast tab opens → `DlnaReceiver.start()` → HTTP listener up → SSDP joins the group and announces.
2. Sender searches → `parseSearch` → unicast response with the description URL.
3. Sender fetches descriptions, then posts `SetAVTransportURI` → router → renderer checks scheme and
   quota → stores the media.
4. Sender posts `Play` → `playExternal` → shared player → car display. On `Playing`, the quota
   records one success.
5. Tab closes or car disconnects → `stop()` → bye-bye sent → sockets closed. Playback already running
   continues until the user stops it.

## 7. Error handling

| Situation | Behaviour |
|-----------|-----------|
| No local IPv4 address | Status `failed`; Cast tab says "Connect to Wi-Fi or a hotspot" |
| Local network permission denied | Status `failed`; Cast tab says how to enable it in Settings |
| Port bind or multicast join fails | Status `failed`, receiver stopped |
| Unsupported URL scheme | UPnP `714`; nothing plays |
| Quota exhausted | UPnP `801`; status `quotaExceeded` |
| Stream fails to play | Existing playback error handling; cast not counted |
| Request body over 64 KB or malformed HTTP | Connection closed with `400` |

## 8. Testing

- **Unit (commonTest):** `parseSearch` accepts valid searches and rejects NOTIFY, wrong `MAN`, and
  garbage; one response per matching target and none for unrelated targets; device and service XML
  contain the UDN, name, and control URLs; router status codes for every row of §5.3; each renderer
  action in §5.4 including error codes `401`, `402`, `710`, `714`, `801`; transport state mapping
  from every `PlaybackState`; quota counts only on `Playing`, allows the 10th, blocks the 11th, and
  never blocks premium; `playExternal` does not write recents and disables next/previous.
- **Integration (simulator):** with the debug screen on, `tools/dlna_send.py` discovers the receiver,
  starts a stream, reads `PLAYING`, pauses, and stops.
- **Real senders on a real device:** after Apple approves the multicast entitlement.

## 9. Not in this phase

- **RevenueCat activation:** adding the store product and API keys and setting
  `PAYWALL_ENABLED = true`. Needs the account owner's store setup; done as its own step.
- Cast history, "enhanced" discovery over cellular via VPN, event notifications (GENA `NOTIFY`),
  seeking, Android receiver, AirPlay or Chromecast receiving.

## 10. Known risks

- Senders that require event notifications may refuse to cast. Mitigation: add GENA events later for
  the specific apps that need them.
- DRM-protected services do not hand out a playable URL; they cannot work.
- Real-world sender compatibility is unknown until tested on a device with the entitlement.
