# iOS headers and manual VLC phone prototype

> **For agentic workers:** Use executing-plans inline; the header fix is delegated independently with disjoint files.

**Goal:** Apply configured User-Agent with a public AVURLAsset option and offer a Debug-only manual VLC phone engine without changing car rendering.
**Architecture:** A shared SwitchingStreamPlayer preserves the one-player session, wraps the native backend and an optional Swift-installed compatibility backend. Next/Retry/new media and car connection return to native. The iOS surface follows renderer revisions. Only Debug links/embeds the pinned official MobileVLCKit 3.7.3 binary; Release has no VLC linkage.
**Tech Stack:** KMP/Compose, Swift, MobileVLCKit 3.7.3, Xcode 26.5.
**Spec:** docs/superpowers/specs/2026-10-16-mirroring-decoder-feasibility.md and the user's subsequent approval.

## Constraints
- main, English strings, no URL/password logging, no backend, no new vehicle video path.
- Phone-only manual prototype, channels only. Car connects: return to AVPlayer. No VLC PiP/AirPlay claim.
- Use official archive with SHA-256 0d04059906962ddc9a7bd1ebaa12e1f9ae85eb2466116a97a2f46886dd27a0a9. Keep binary out of Git.
- No ReplayKit capture implementation in this plan. Prepare a separate constrained experiment brief.

## Review focus
- Switching must release old player before starting new audio; repeated selection does not restart.
- Pause/mute survive engine changes; old backend callbacks do not alter new playback.
- New channel, Retry and car connection return to native; no automatic engine retry loop.
- Blank/malicious User-Agent does not become an HTTP header; iOS 15.3 availability is guarded.
- Release excludes prototype linking/embedding; missing SDK binary must produce an actionable Debug build error.

## Tasks
- [x] Header fix with platform regression tests (delegated); whole suite.
- [x] Write switching tests; observe missing API failure; implement common wrapper and session guards; test again.
- [x] Pin/download/verify official binary, add reproducible setup and Debug-only build integration.
- [x] Swift adapter + Kotlin command/state bridge and phone rendering; add manual controls and native car reset.
- [x] Build simulator/device and Android; exercise native/VLC phone transitions and fixture playback.
- [x] Independent review, fix important findings, record verification and remaining limitations.

## Decisions
- Ruling: first prototype is phone-only and Debug-only to keep current car and release playback behavior intact; vehicle VLC rendering remains a follow-up.

## Execution record (2026-10-17)
- Kept main under AGENTS.md. Header task delegated with disjoint file ownership; final review used a fresh reviewer.
- Official stable 3.7.3 CocoaPods source metadata supplied the archive URL and SHA-256; both verified before extraction. Binary stays ignored; Debug-only setup is reproducible.
- Switching/session tests failed on missing APIs before implementation. Native and compatibility renderers share one session; a car connection restores native.
- Independent review found asynchronous-stop overlap, late-audio mute loss and stale Release artifacts. Added regression cases and fixed all three; Release cleanup test fails before the fix and passes after it.
- Added a Stop/new-Play barrier test and reproduced/fixed late Playing notifications overriding pause intent.
- Shared suite: 215 tests, zero failures/errors; Android debug APK builds. Packaging cleanup passes and preserves unrelated files.
- Simulator: HLS video rendered in VLC; after native-state polling was added, the buffering indicator clears and pause chrome appears. Manual return to native completed and restored the AirPlay control.
- No claim of additional codec coverage from the HLS check. Unsupported-format fixtures, physical device playback and actual HLS request-header capture remain pending.
- Screen mirroring has a separate experiment brief only; no capture permission or App Group was configured.

- Final validation: Xcode 26.5 Debug simulator and signed device builds passed; Release simulator build passed. Mach-O linkage and bundle contents confirm no VLC in Release. Final Debug app installed on Ali iPhone successfully; physical playback not exercised.
- Ruling: iOS 15 omits the unavailable public User-Agent option; custom overrides are supported from iOS 16. Cost: older systems retain the default agent.
- Final review: all three Important findings addressed; asynchronous stop, late mute reapplication and reused Release cleanup have regression coverage. No deferred review findings.
