# Mirroring car follow-up implementation plan

> Execute inline using superpowers:executing-plans; one independent review at the end. Main branch, user authorized autonomous continuation.

**Goal:** Finish the Debug mirroring implementation with gated car output, measurable local diagnostics and generated orientation/lifecycle checks.
**Architecture:** MirrorReceiver keeps sole transport ownership and a distinct, muted car MirrorRenderer. SwiftUI Cast presents explicit Mirror entry. Car scene lifecycle and CarGate update receiver output eligibility; app/phone lock and interruptions stop the experiment.
**Tech Stack:** Swift, ReplayKit, AVSampleBuffer renderers, SwiftUI, existing Kotlin bridge.
**Spec:** docs/superpowers/specs/2026-10-17-screen-mirroring-probe.md

## Global constraints
- Debug only; Release source exclusions and extension cleanup stay intact.
- English strings only, no media persistence/logging, no automatic system capture, no motion bypass.
- Preserve ordinary channels/local videos/DLNA when mirroring is stopped. Physical A/V, latency and thermal acceptance cannot be inferred from generated samples.

## Review focus
- Gate loss/scene background must clear the last car image synchronously and discard media until allowed.
- Phone and car must never compete for the same display layer or play duplicate captured sound.
- Stop/disconnect/lock/interruption must not silently restart the broadcast.
- Delayed layer dismantling must not detach a replacement renderer.
- Release contains no mirroring entry, sources, extension or group addition.

### Task 1: Receiver/render eligibility and diagnostics
- [x] Extend real-code synthetic probe with red assertions for car blocked/allowed/reblocked output, disconnect, interruption/lock stop and captured-audio ownership.
- [x] MirrorReceiver: carRenderer, carSelected, setCarConnection(_:), selectCarOutput(_:), setCarVideoAllowed(_:), setCarSceneActive(_:); phone background may continue only for selected active car output or explicit PiP. Blocked car output flushes/discards all car samples.
- [x] Renderer diagnostics report dimensions and bounded queued video/audio counts, receiver reports processing time/thermal state without content.
- [x] Run extended probe and existing wire/policy/packaging tests. Expected: all pass, no frame retained on block.

### Task 2: Car/phone UI and lifecycle integration
- [x] Cast entry selects mirroring; separate car view mounts its own layer only when allowed, with Back/Stop and blocked/status copy.
- [x] Scene connects/disconnects/activation feed receiver. Mirror lab yields ordinary PlaybackSession and DLNA owners; new ordinary playback stops mirror. Lock/audio interruption stop; no auto restart.
- [x] Add generated orientation checks through real capture callbacks; preserve phone PiP lifecycle evidence.
- [x] Build Debug simulator/device, Release simulator; inspect Release exclusions; install signed device build. Expected: builds/install succeed.

### Task 3: Review and evidence
- [x] Independent review for bounded media, eligibility cleanup, ownership and Release isolation; fix material findings with reproducing checks.
- [x] Update roadmap/architecture/store evidence honestly; keep physical A/V/performance and vehicle acceptance pending.

## Execution evidence (2026-10-17)
- Receiver APIs initially absent: compile RED. Core car/lock/interruption extension: 13 generated cases passed.
- Permanent mute regression RED: car renderer could enable duplicate sound. Fixed immutable allowsAudio=false; extended scene/background suite passed.
- Independent renderer regression RED: phone clock rejection starved car. Receiver now consumes each output independently; final generated probe 17/17 passed.
- Orientation negative control omitted EXIF attachment and failed EXIF3 corner colors; normal source 10/10 passed (EXIF1/3/6/8, microphone exclusion, PCM payload/time, pause/resume/finish).
- Independent reviewer found one Important DLNA ownership loss on Stop. Added production DlnaReceiverDemand + suspension reconciliation; missing-type RED, final 10 transition assertions GREEN. No owner is restored from a stale snapshot.
- Wire 34 checks; receiver policy 18 rejection/discard checks plus valid sequence; packaging 3 tests passed. Shared/Kotlin unchanged, so no new shared or Android suite run in this increment.
- Final Debug simulator, signed Debug device and Release simulator builds passed. Existing build-script, AppIntents and simulator ICU deployment-target warnings remain; no new actor-isolation diagnostics.
- Release artifact excludes StreamBoxBroadcast.appex and mirroring App Group, has no ReplayKit/VLC linkage, retains Live Activity. Debug update installed on Ali iPhone at /private/var/containers/Bundle/Application/B6B126A2-BE60-4FF6-A9F6-69D3315C450E/StreamBox.app/.
- Runtime UI: phone app launched. Actual car-window UI presentation not yet visually verified in this increment; generated gate tests exercise the receiver, not a vehicle. An asynchronous phone rotation/audio/2–3-minute performance question is pending. No system broadcast was started automatically.

Physical results retained separately: owner previously confirmed real system capture, live other-app floating preview and explicit Stop. Current physical A/V sync, rotation, thermal/latency and real car acceptance stay open. Existing undocumented scene role and speed gate remain experimental, not a parked-state proof. No additional architecture ruling or deferred code-review minor.
