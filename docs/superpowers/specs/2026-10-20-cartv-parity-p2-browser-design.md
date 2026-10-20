# P2.5 — Phone browser and video handoff

Status: approved by owner (“okey”); implementation proceeds under the corresponding P2.5 plan.

## Intent and authority

Implement only ROADMAP P2.5 and its CarTV master-plan row: an iPhone-only WKWebView,
local favorites, and explicit transfer of a video found on a page into the existing
PlaybackSession. The car never displays a web page. Existing car video gating applies.
AGENTS.md requires the existing main branch, package com.alicious.streambox, and no backend.
This document fills in implementation and interaction details not specified in that row;
these are the builder's proposed choices, not prior owner decisions.

## Scope

- iOS phone entry named Browser on Home, shown only where the platform hook exists.
  Android continues to build and has no browser entry in this item (master plan names WKWebView).
- One browser view, one tab, with address field, Go, back, forward, reload/stop, favorites,
  and Find video. No default site and no search-engine submission: input is a URL.
- HTTP(S) pages only. A host without a scheme defaults to HTTPS. HTTP remains allowed for
  user sources and loopback testing; the current origin/scheme stays visible.
- Favorite the current committed page explicitly; list, open and remove favorites locally.
  The user can edit the title and review the URL before saving.
- Find video lists playable URL candidates found in the current document. The user picks
  one and explicitly chooses Play on phone, or Play on car when a car is connected.
- No page mirrored/rendered in the car; no downloads, content discovery, multi-tab UI,
  password manager, browsing history, cloud synchronization, or later roadmap features.

## Phone flow

Opening Browser shows an empty address field and favorites. The user enters a URL and taps
Go, or opens a favorite. Back/forward operate only within this browser instance; Close ends
it. A load failure shows a fixed friendly message and Retry; cancellation is not an error.
Popups/new-window HTTP(S) navigation reuse this same view; unsupported schemes are refused.
No external app is opened automatically, no TLS exception is accepted, and camera/microphone,
location and file/download requests are not enabled by this feature.

Find video inspects the page only after the user's tap. Results have generic labels such as
Video 1 and a bounded title where safely available, never full signed media URLs. No results
shows: “No transferable video found. This page may use protected or unsupported playback.”
The UI says “Compatible videos only”; it does not promise support for every streaming site.
The result selection is discarded whenever a new main-frame navigation starts.

Play on car is disabled without a car connection and the connection is checked again when
the transfer executes. It uses the current car session and its existing ParkGate: when video
is blocked, audio/controls keep the existing behavior and no new path bypasses the gate.
Play on phone uses the session's existing watch-on-phone behavior when a car is connected.
The phone browser closes after a successful handoff; the normal StreamBox player/remote
and mini player own controls. A handoff is not a promise of successful provider playback.

## What can be transferred

This first implementation extracts video.currentSrc, video.src and video source elements
from the current document and same-origin frames, resolving relative URLs against each
frame's document.baseURI. It deduplicates, bounds candidate count/length, and accepts only
HTTP(S) URLs. An explicitly navigated direct-media response may also be offered when its
MIME type is recognized as video or HLS; arbitrary binary URLs are not auto-played.

No request interception, stream downloading, network sniffing, cookie/token harvesting,
DRM bypass or cross-origin-frame access is added. Blob/data/file/javascript URLs are rejected.
MediaSource/blob players, cross-origin iframe-only players, protected media, and streams that
require WebKit cookies, custom authorization, or referrer headers may not transfer. A visible
video is not proof of an independently playable URL. Sources identified as encrypted in the
inspected document are not offered. Protected playback is never claimed as supported.

Page script output is untrusted. Native validation rechecks shape, size, scheme and navigation
generation before showing or playing it. Late callbacks after navigation, Close, or a newer
scan are ignored. A page cannot directly invoke the app's session: transfer requires the
native user action. No privileged native script-message API is exposed to page JavaScript.

## Playback ownership and counting

There is only one StreamBox native player, owned by PlaybackSession. Opening the browser
pauses an active native session; dismissing the browser does not silently resume it. This
avoids a native channel playing under a web video. Before native handoff, all browser media
is suspended and media presentations are closed through public WebKit APIs; teardown is
completed before the native play request. Close/background/disconnect callbacks must not
start a second player or revive a stale handoff. Page navigation alone never starts native media.

Browser media has an explicit origin in the shared session, so it is not treated as an incoming
DLNA cast. It must not increment the receiver's ten-cast counter or run cast analytics/callbacks.
No recent-channel or local-video resume row is created. Native-only recovery initially matches
the existing external-media path; there is no new VLC/cookie integration. Previous/next are
unavailable because a selected web video has no queue. New browser playback clears the old
queue, subtitles and media ownership through the existing session transition machinery.

## Privacy and storage

Use a fresh WKWebsiteDataStore.nonPersistent() for each browser instance. Cookies, WebKit
storage, form state and back/forward history stay within that temporary instance. Closing
releases it; it is never restored at launch. App background suspends page media; returning
requires user playback, not automatic resume. No persistent website data store is used.

Only explicitly saved favorites persist. Store a bounded, versioned JSON collection in the
existing app_setting storage, with title and HTTP(S) page URL. Do not save the typed draft,
last visited URL, browsing history, detected media URLs, page HTML, credentials or cookies.
Reject URL userinfo in pages and favorites. The favorite save sheet visibly shows the exact
URL because query parameters can contain private data; saving occurs only after confirmation.
There is no automatic canonicalization that silently loses page identity. Favorites remain
ordinary local app data with the app's existing backup behavior; no new cloud service is added.

Browser state and candidate models redact URL/title fields in diagnostic descriptions.
Do not log entered text, URLs, titles, JavaScript results, WebKit errors or exception details.
No browser analytics are added in P2.5; platform error presentation uses fixed messages.
Do not supply page titles or URLs to Now Playing; use the generic title “Browser video”.
Existing cast/local/server playback metadata behavior remains unchanged.

## Integration and implementation choices

Keep the shared Compose Home and the platform-hook pattern used by the QR scanner/importers.
An optional iOS hook presents a Swift-owned browser in the active phone scene only. The Swift
controller owns WKWebView, its nonpersistent store, navigation delegates and lifetime. A small
shared bridge owns favorites validation/storage and the browser playback session entry point.
No WebView is created from the car scene or passed to a car UIView hierarchy.

Build with Xcode 26.5. Use only public WebKit APIs available at the app's iOS deployment target
(with availability guards where required); verify exact SDK declarations during planning.
The standard playback session stop barrier, renderer selection and car gate remain authoritative.
Use current dark theme tokens and accessible labels/targets. New UI strings follow the current
ROADMAP localization deferral: English, existing Turkish resources unchanged.

## Acceptance and verification

Tests first for URL/favorite validation and bounds, malformed storage recovery, duplicates,
blocked schemes/userinfo, browser origin/metadata redaction, no cast quota/analytics effects,
queue reset, handoff cancellation on navigation/disconnect, and session transitions.

Use an owned loopback fixture with: direct MP4, HLS where available, relative source URLs,
dynamic video insertion, duplicate candidates, same-origin iframe, cross-origin iframe,
blob/unsupported source, navigation during scanning, a page trying invalid result values,
and a second page testing temporary cookies. Never use real user accounts or provider sites.

Observe the iOS browser entry, page navigation, favorite add/open/remove, detection/selection,
phone transfer, disappearance of page audio, Close/reopen without page/history/cookies, failure
and retry. Keep unobserved cases explicit. Car connection/gate/disconnect acceptance on the
actual car screen is separate from synthetic tests and stays unchecked without observation.

Run the full shared iOS-simulator test suite, Android assembleDebug, iOS Debug and Release
simulator builds, VLC/mirror packaging checks and Release inspector. Update ROADMAP only
with observed evidence and explicit remaining acceptance limits. Local commits on main;
no push, distribution upload or owner-gate changes are part of P2.5.

## References inspected

- docs/ROADMAP.md P2.5 and docs/superpowers/plans/2026-10-17-cartv-parity.md row P2.5.
- Existing PlaybackSession.playExternal and its external/cast analytics/recovery paths:
  cannot blindly reuse their cast classification for a browser-owned stream.
- Apple's public WKWebView media suspension/pause APIs:
  https://developer.apple.com/documentation/webkit/wkwebview
  Exact availability and lifetime behavior must be verified against Xcode 26.5 in the plan.
