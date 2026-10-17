# Screen mirroring experiment brief

Status: Debug phone prototype implemented under `docs/superpowers/plans/2026-10-17-mirroring-phone-prototype.md`. Synthetic transport/render/lifecycle checks passed. Real user-started cross-app capture, PiP and audio synchronization remain physical-device gates; this is not production mirroring or car integration.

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
