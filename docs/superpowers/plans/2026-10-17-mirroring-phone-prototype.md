# Phone mirroring prototype implementation plan

> Execute inline with disjoint capture/transport and receiver/render workers, then one independent review. Work on main as requested.

**Goal:** Debug-only, explicitly user-started ReplayKit extension delivering bounded video and app-audio samples to a phone preview. No car integration or release claim.
**Spec:** docs/superpowers/specs/2026-10-17-screen-mirroring-probe.md
**Architecture:** App Group stores only loopback port, random session token and metadata, never captured media. Broadcast extension sends length-framed packets over a loopback TCP connection; one outstanding packet until host ACK bounds backlog. JPEG video <=640 maximum dimension, <=8 fps; app audio Float32 interleaved PCM <=2 channels, <=48kHz, <=8192 frames. Ignore microphone. Receiver rebuilds sample buffers and uses a shared AVSampleBufferRenderSynchronizer for video/audio. Phone audio preview is muted by default with explicit user control; stop normal PlaybackSession before starting preview. Physical synchronization/background behavior must be measured, not inferred from compilation.

## Shared interface (owned by capture worker)
File iosApp/MirroringShared/MirrorWire.swift, Foundation only:
- MirrorKind:String,Codable = video,audio,status,hello,ack.
- MirrorHeader:Codable with defaulted fields kind:MirrorKind; token:String?; ptsMicros:Int64=0; width:Int=0; height:Int=0; sampleRate:Double=0; channels:Int=0; frames:Int=0; message:String?.
- MirrorPacket(header:MirrorHeader,payload:Data).
- MirrorWire.encode(_:MirrorPacket)throws->Data; maximum JSON header 4096 bytes, payload 1048576; 4-byte big-endian header length, 4-byte payload length, JSON header, payload.
- MirrorParser(), mutating append(_:Data)throws->[MirrorPacket], bounded incremental decode, fail closed malformed/oversized input.
- MirrorEndpoint:Codable {port:UInt16,token:String,createdAt:Date}.
- MirrorGroup.identifier = group.com.alicious.streambox.mirroring; directory()->URL?, endpointURL()->URL?.
All packets authenticated by header token; first hello required before samples. ACK has matching token, empty payload. PTS are ReplayKit presentation time in microseconds, video encoded upright (orientation applied before JPEG); PCM bytes are Float32 little endian interleaved. Status pause/resume/finished have empty payload and message. Receiver must flush on pause/stale/disconnect and reject wrong tokens/formats. No credential, frame or audio logs.

## Tasks
- [x] Capture worker: wire/parser tests RED→GREEN, ReplayKit SampleHandler + bounded ACK sender; no shared KMP inside extension; no media files.
- [x] Receiver worker: loopback-only listener, token/size validation, endpoint lifecycle, stale clearing, synchronized sample renderer, safe stop; synthetic sample tests/probe.
- [x] Parent: Debug phone sheet and system broadcast picker; normal session stop; target/entitlements/Debug embedding and Release cleanup; honest status/copy and startup error for missing group.
- [x] Integrate, simulator synthetic transport/audio/video/stop checks, Debug simulator/device and Release exclusion checks, independent review and material fixes.
- [x] Install signed prototype if App Group provisioning permits; physical user-started broadcast remains pending until direct evidence.

## Review focus
Bound memory/queued samples under host suspension; reject malformed lengths and unauthenticated clients; clear stale last frame/audio immediately; never silently resume after Stop; prevent normal-player overlap; rotate correctly; do not present simulator synthetic samples as real cross-app capture; Release contains no capture extension/UI/App Group additions.

## Decisions
Phone-only first experiment; no car binding. Microphone samples ignored regardless of system microphone switch. Preview audio muted by default to avoid unintended duplication; actual sync/route behavior remains a physical acceptance gate. App Group capability is attempted through normal automatic signing, with explicit failure if account provisioning needs user setup. No claim that every app/video is capturable.


Phone inspection decision: add explicit public sample-buffer PiP controls. A floating preview provides
legitimate visible video while testing another app; no silent-audio background keepalive is added.
Without PiP, backgrounding flushes/mutes the preview and retains only the bounded transport, then
re-anchors/discards the pending old sample on foreground. Actual cross-app/PiP behavior needs a user
broadcast on a real phone. This choice avoids declaring an immediately terminated broadcast a
successful cross-app prototype.


## Execution evidence
- Wire JSON-default regression RED→GREEN; parent fresh run: 34 checks passed.
- Receiver policy parent run: 18 rejection/discard checks plus valid media/status sequence passed.
- Packaging phase tested against disposable app bundles: Debug embeds, Release removes stale mirror
  while preserving Live Activity, missing Debug product fails. Three tests passed.
- Synthetic startup was RED: receiver ready, sender received EOF before accept. Removing
  `acceptLocalOnly` (a local-link filter) while retaining explicit 127.0.0.1 binding fixed the real
  transport test. No LAN listener was introduced. Startup-ready waiting also removes a harness race.
- Ordinary ACK waiting was made indefinite/bounded to one sample, rather than ending a broadcast
  merely because the host was suspended. Startup and finish deadlines remain bounded.
- Independent review found two material issues. Both reproduced together in the real-code synthetic
  probe: newSessionMuted=false and pipFailureClearsBackground=false. Fixed new-session audio reset
  and PiP startup-failure cleanup; same checks GREEN in final-source probe.
- Final synthetic run: 20 video / 40 PCM packets before pause, 35 video / 66 PCM packets after resume;
  red generated image visually inspected, pause/resume, one-second stale clear, descriptor removal,
  new-session mute and PiP failure cleanup all passed (7 cases). Artifacts in
  /tmp/streambox-mirroring-phone-results.json and /tmp/streambox-mirroring-phone.png.
  These are synthetic callbacks, not a system broadcast, audible sync, or physical PiP evidence.
- Actual Debug app UI opened on simulator; Prepare preview reached Waiting for broadcast, audio
  toggle initially off, floating button disabled until first video, Stop returned to Stopped.
- Initial signed device Debug build succeeded including App Group provisioning; final build/install
  and full Release artifact exclusions are recorded below when complete.
- No review findings deferred. Physical capture remains pending; no vehicle checklist emitted.


Final delivery verification: Debug simulator and signed iPhone builds passed; Release simulator build
passed. Actual Release bundle has no StreamBoxBroadcast.appex, App Group entitlement, ReplayKit or
VLC linkage; Live Activity retained. The signed device host and extension DER entitlements both
contain the intended App Group. (`codesign --entitlements -` is the current structured DER output;
legacy `:-` XML extraction emitted a warning and was not used as evidence.) Updated app installed on
Ali iPhone at /private/var/containers/Bundle/Application/B9CD81ED-1E08-4B9A-9592-BFD97315AF57/StreamBox.app/.
Device final build reused the already verified unchanged Debug Shared framework; changes are native
Swift/project only. Read-only sandbox initially blocked heredoc/otool caches; the appropriate
approved command/direct tool completed the checks. No product failure inferred from those blocks.

User was asked asynchronously to explicitly start the system broadcast on the iPhone and report
video counter/preview behavior. No real screen capture was started automatically. Real cross-app,
PiP and audio synchronization observations remain pending; no production or vehicle mirroring claim.


Physical follow-up: user affirmed the initial iPhone system-broadcast check (video counter increasing
and visible screen preview). This is owner-reported initial capture evidence, not cross-app/PiP or
audio synchronization evidence. Next asynchronous check asks to explicitly open floating preview,
switch to Clock/Notes, and report live/black/frozen/missing output. The user subsequently reported “görünüyor”, confirming live other-app output in the floating preview. The user also answered “evet” to the Stop check: preview closed and the iOS red broadcast indicator cleared. These are owner-reported physical observations, not measured audio synchronization, orientation, performance or vehicle evidence.
