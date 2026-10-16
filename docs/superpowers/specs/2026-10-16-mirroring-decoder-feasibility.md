# StreamBox: screen mirroring and alternative playback feasibility

Research date: 2026-10-16. Scope: the user authorized evaluation of CarTV gap items 1 and 2 after phone playback, backup URLs and Car mode. This is a feasibility assessment, not an implementation or a claim of App Store approval. No capture session or third-party decoder was installed or exercised.

## Recommendation

Both are plausible, but decoder support has the clearer immediate benefit for the existing playlist player. Keep AVPlayer as the default and prototype VLCKit as an alternative backend. Evaluate mirroring in a separate prototype before promising video from arbitrary apps. Proposed sequence: playback diagnostics and renderer abstraction; VLC proof of concept; screen-capture proof of concept; only then decide release scope.

## 1. What screen mirroring actually needs

DLNA currently receives a media URL and plays it. Screen mirroring instead needs live screen/audio sample capture, transport, timing, rendering and lifecycle control. It is not supplied by our existing DLNA discovery or the multicast entitlement.

For iOS 26.5 the public ReplayKit broadcast picker and upload extension offer a candidate capture path. The extension receives media samples in its own process. Sharing to our containing app is a separate IPC design; an App Group can provide a shared container and IPC mechanisms. No external backend is inherently required for an on-device transport, but that architecture has not been proven here. Sources: [ReplayKit security](https://support.apple.com/guide/security/replaykit-security-seca5fc039dd/web), [shared data and App Groups](https://developer.apple.com/documentation/technologyoverviews/shared-data).

A proposed legacy prototype would use a system-started Broadcast Upload Extension, bounded local transport, then a dedicated capture renderer in the car window. VideoToolbox compression and a sample-buffer display layer are candidates, not a tested decision. Audio samples require their own synchronized rendering and careful AVAudioSession routing. A first video-only experiment would not count as finished mirroring. Unlike DLNA, mirroring should have a dedicated session owner; it must not accidentally run alongside the normal player and generate two audio sources.

Capture is view-only in this scope. Sending screen pixels does not implement remote touch control of other iPhone apps. Users would continue to operate those apps on the phone.

### Content limits

Apple explicitly documents ReplayKit as incompatible with AVPlayer content. FairPlay video is excluded from screen recording/mirroring. Other apps can also react to capture and pause. Therefore neither arbitrary streaming-app video nor all browser video is a supportable promise. A nonprotected app UI is the first capture target; each proposed video source needs verification. Sources: [ReplayKit](https://developer.apple.com/documentation/replaykit), [FairPlay capture behavior](https://developer.apple.com/documentation/uikit/uiscreen/iscaptured).

### iOS 27 changes the long-term path

Apple now documents ScreenCaptureKit on iOS 27, replacing ReplayKit for capture and mirroring without a broadcast extension. Its sample uses the system picker and a screen-capture background mode. Local SDK headers independently confirm iOS 27 availability and ReplayKit picker/sample-handler deprecations at 27. Deprecation is not evidence that legacy code immediately stops working. Sources: [ScreenCaptureKit](https://developer.apple.com/documentation/screencapturekit), [iOS sample](https://developer.apple.com/documentation/screencapturekit/capturing-screen-content-on-ios).

However, docs/STORE.md records that our custom CarPlay window crashes on focus events when linked against SDK 27, and the project currently builds with Xcode 26.5. Adopting the new capture framework in this target first requires resolving that SDK compatibility problem. Switching Xcode versions alone is not a solution. Proposed capture adapters should keep 26.x and 27+ paths separable.

### Gates before a release decision

Prove consent/start/stop and capture of another nonprotected app on a physical phone; extension/host communication while the phone app is not frontmost; correct portrait/landscape aspect; synchronized car audio; bounded queues and sustained memory/thermal behavior; immediate removal of already-rendered frames when video is blocked; clean disconnect and background recovery. Simulator rendering checks are useful but do not prove whole-device capture or the physical car audio route. No specific latency or frame rate has been measured.

Existing car video restrictions must apply to the new renderer too. The current ParkGate uses recent location speeds, including a 3 m/s threshold, and interface limitations; it is a movement heuristic, not a verified gear/parking-brake signal. Capturing a screen does not confer CarPlay video permission or validate our undocumented car scene role.

## 2. Alternative decoder / player

VLCKit is a credible candidate because it wraps libVLC and specifically targets media outside AVFoundation’s support. It is more than a software-decoding switch: container handling, protocols, codecs and tracks all matter. Prefer hardware decoding where available; forcing software decoding globally would add power/thermal cost without proving better compatibility. Source: [official VLCKit repository](https://github.com/videolan/vlckit).

The upstream Swift package manifest currently points to VLCKit 4.0-20260929-1631 under the official unstable download path. This is not a verified stable dependency choice. Select and pin a tested official distribution after confirming Xcode 26.5, physical arm64 and Apple Silicon simulator compatibility. The archive size does not establish the final installed app size; measure the signed/thinned build. Source: [upstream Package.swift](https://raw.githubusercontent.com/videolan/vlckit/master/Package.swift).

VLCKit declares LGPLv2.1-or-later licensing. Distribution planning must examine the chosen binary, included modules, applicable source/relinking requirements and notices; attribution alone is not assumed sufficient. No licensing conclusion is made by this assessment. Source: [upstream license and integration notes](https://github.com/videolan/vlckit#license).

### Where our code needs work

The common StreamPlayer interface already provides play/pause/state/mute/seek, so the shared queue, favorites, recents, sleep timer and metadata can remain. Rendering is the coupling point:

- shared/src/iosMain/kotlin/com/alicious/streambox/carplay/CarPlayBridge.kt exposes currentAVPlayer() by casting to IosStreamPlayer.
- iosApp/iosApp/CarWindow/CarWindowViews.swift attaches an AVPlayerLayer directly.
- shared/src/iosMain/kotlin/com/alicious/streambox/player/StreamPlayerSurface.ios.kt and PictureInPicture.ios.kt also use AVPlayerLayer.

VLCMediaPlayer instead exposes a drawable such as a UIView. Merely adding the library would leave the current car renderer unable to display it. Introduce an iOS renderer/backend boundary and explicitly test transferring the single output between phone and car. PiP and AirPlay compatibility are separate acceptance items, not inherited from AVPlayer. Source: [VLCMediaPlayer drawable API](https://raw.githubusercontent.com/videolan/vlckit/master/Headers/Public/Playback/VLCMediaPlayer.h).

The first prototype should offer an explicit alternative-engine choice. For production, an Auto policy can prefer AVPlayer and use VLC for supported classes of media failures. Current PlaybackState.Error has only a message; classify errors before treating authentication, offline failures or missing URLs as codec failures. Coordinate engine choice and existing backup URL attempts in one bounded recovery policy, preserving channel identity, mute, pause intent and cast quota. Switching engines must not create a second live stream connection beyond what is necessary.

A related concrete finding: IosStreamPlayer.setMedia stores userAgent but creates AVPlayerItem directly from the URL without applying it to requests. Provider header requirements can therefore explain failures that a decoder alone would not fix. Investigate authenticated/header-aware requests, including HLS child playlists, without logging credentials. This finding was not changed during research.

### Gates before a release decision

Use owned/nonprotected fixtures to compare native vs alternative engine: a normal HLS baseline, a container/codec native playback rejects, a direct transport stream, and any deliberately opened protocol such as RTSP. Confirm output in the phone and car renderers, local seek/resume, pause/stop, route changes, bounded fallback, PiP/AirPlay behavior and sustained thermal performance. MKV is a container and m3u8 a playlist; neither name alone proves which codec is being played. No claim of all formats, DRM support or improved measured play success is made here.

## Research outcome

- Alternative engine: feasible candidate; proceed with a bounded VLCKit prototype after separating rendering and checking the official binary distribution.
- Screen mirroring: feasible candidate for capturable content; needs a separate physical-device capture prototype and a versioned API strategy. Universal video mirroring is not established.
- Existing app build and device installation are unchanged by this research. These are proposed next steps, not completed product features.
