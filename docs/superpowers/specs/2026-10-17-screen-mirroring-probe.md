# Screen mirroring experiment brief

Status (2026-10-19): Release mirroring to the car window shipped in code under P1.2 (simulator verified; physical acceptance P1.9, owner gates in docs/STORE.md). Earlier status: Debug phone prototype implemented under `docs/superpowers/plans/2026-10-17-mirroring-phone-prototype.md`. Synthetic transport/render/lifecycle checks passed. Owner confirmed real user-started cross-app capture, floating preview and explicit Stop on Ali iPhone. Audio synchronization, orientation and performance remain physical-device gates. The owner opened the remaining implementation, including a Debug car-window experiment, on 2026-10-17; this is not production mirroring.

## Question and boundary

Can StreamBox receive user-started screen capture from another nonprotected iPhone app, render it locally with synchronized audio, and stop/discard frames reliably on disconnect or a blocked video gate? A successful preview does not establish capture of arbitrary streaming apps or video while moving. DRM restrictions remain intact. No remote touch injection is included.

## First experiment

Use a separate Debug-only capture component. On iOS 26.x, a system broadcast picker and minimal Broadcast Upload Extension communicate through an App Group and bounded local IPC. Do not embed the shared Compose framework in that extension. Start with a local preview using synthetic/nonprotected content, then audio/video timing and stop behavior. Microphone is off by default; no persistent screen recordings, backend or telemetry of captured content. User explicitly starts and can stop each session.

For iOS 27+, separately evaluate ScreenCaptureKit and its system picker. First resolve the existing SDK 27 CarPlay focus crash; changing the main app SDK just to use capture is not part of this experiment. The Debug phone prototype now has an App Group and upload-extension target; automatic provisioning and signed installation on Ali iPhone succeeded. The iOS 27 adapter remains separate.

## Evidence required before vehicle integration

- Confirm actual samples when switching from StreamBox to another nonprotected app; include portrait/landscape and capture cancellation.
- Demonstrate audio/video synchronization and phone audio routing without a second competing playback owner.
- Bound memory and queue depth; measure latency and thermal behavior on a physical phone, not just simulator drawing.
- Discard buffered frames when the gate blocks; do not leave a frozen last frame visible; stop on car disconnect.
- Observe app backgrounding, locking, broadcast interruptions and extension termination; show accurate status on return.
- Characterize capture failures honestly for AVPlayer/FairPlay content; no unsupported universal-mirroring promise.

## Release decision

A separate implementation plan follows only after selecting and proving the capture/transport boundary. The existing car renderer uses an undocumented scene role and a speed-based gate; adding capture does not establish official vehicle support or a parked signal. Public API references are recorded in docs/superpowers/specs/2026-10-16-mirroring-decoder-feasibility.md.

## Follow-up opened by owner (2026-10-17)

Extend the Debug experiment to the existing car window while retaining separate physical acceptance gates. A dedicated, permanently muted car renderer must never steal the phone/PiP layer. Select mirroring explicitly from Cast; start the system broadcast only on the phone. Ordinary playback and DLNA receiver ownership yield while mirroring is selected. Car visibility, connection and the existing location/interface video gate all must allow rendering; losing any condition flushes the image. No location heuristic is proof of parked state and this does not establish official CarPlay support. Disconnect, lock, interruption and explicit Stop clear both renderers and end the session. No automatic restart or remote touch control. Release excludes the experiment.

Add content-free diagnostics (dimensions, bounded render backlog, receiver processing time and thermal state) and generated-sample checks for orientation and lifecycle behavior. These diagnostics do not measure end-to-end physical latency or acoustic A/V synchronization. Physical acceptance remains open until directly observed; do not automatically start phone recording.
