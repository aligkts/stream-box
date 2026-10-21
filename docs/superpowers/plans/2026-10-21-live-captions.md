# On-device captions Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [x]`) syntax for tracking.

**Goal:** Add the approved native file-video slice of P2.6 only after proving PCM capture.
**Architecture:** A bounded Swift audio tap feeds an on-device Speech service; the shared session owns subtitle exclusion and invalidation. Existing phone/car overlays render captions.
**Tech Stack:** Kotlin Multiplatform, Swift, AVFoundation, MediaToolbox, Speech, Xcode 26.5.
**Spec:** docs/superpowers/specs/2026-10-21-live-captions-design.md

## Global Constraints

- main only; English interface; package com.alicious.streambox.
- No microphone, cloud recognition, second decoder, provider connection, audio/transcript persistence or logging.
- Local owned files first; remote progressive disabled until verified; HLS/VLC unsupported.
- requiresOnDeviceRecognition=true; existing soft-launch billing policy; ParkGate unchanged.
- Five-second no-buffer timeout; recognition off after interruptions; parent P2.6 stays open.

## Review Focus

- Tap ownership: removing captions cannot remove somebody else's audio mix.
- Producer overload: recognition cannot block the playback audio thread or grow memory unbounded.
- Permission race: a delayed permission completion cannot start captions for an old media item.
- Recognition failure/model absence: playback continues and text is cleared with a fixed status.
- Pause/seek/item replacement/car gate: delayed callbacks cannot restore old captions.

### Task 1: Prove native PCM capture before shipping controls

**Files:** tools/live_captions_probe.swift, tools/run_live_captions_probe.sh, tools/make_live_captions_fixture.swift; iosApp/iosApp/Playback/CaptionAudioTap.swift; tools/test_caption_audio_tap.swift.
**Interfaces:** CaptionAudioTap.attach(to: AVPlayerItem) throws; pop() -> AVAudioPCMBuffer?; stop(). Only local file assets, no protected content or existing audio mix. Eight preallocated slots, nonblocking producer.

- [x] Write and run failing buffer tests: capacity eight, FIFO, oversized frame rejection, copy leaves source unchanged, stop rejects callbacks.
- [x] Implement bounded PCM buffer transport and read-only MTAudioProcessingTap, retaining callback context until finalize.
- [x] Generate owned spoken-audio/video fixture using macOS speech synthesis and AVAssetExportSession.
- [x] Run the real iOS AVPlayer probe. Require nonzero PCM, nonzero audio energy, advancing playback and clean detach. Record that audible continuity needs human/physical acceptance.
- [x] If capture fails, document the blocker and end product implementation per spec. Otherwise commit the tested tap and proceed.

### Task 2: Shared lifecycle and native on-device recognition

**Files:** shared/src/commonMain/kotlin/com/alicious/streambox/player/LiveCaptions.kt; PlaybackSession.kt; shared/src/iosMain/kotlin/com/alicious/streambox/platform/LiveCaptionsBridge.kt; iosApp/iosApp/Playback/LiveCaptionsService.swift; Info.plist; iOSApp.swift; project.pbxproj; common tests.
**Interfaces:** LiveCaptions state/status/locale and platform start/stop hooks; session.startLiveCaptions(locale), stopLiveCaptions(); session owns cue generation and invalidation. Swift service uses current native AVPlayer only.

- [x] Write failing shared tests for subtitle exclusion, stale generations, unsupported platforms, pause/seek/media-switch invalidation and bounded text.
- [x] Implement the shared state and session transitions, preserving external/embedded subtitle behavior.
- [x] Add Speech permission usage text; register the native service. Require authorization and on-device locale support, strict native/local eligibility, bounded PCM polling, five-second startup timeout and task refresh; fixed errors only.
- [x] Add Swift generation/allowlist regressions and run focused tests. Actual delayed authorization and Speech callbacks remain physical acceptance work; helper tests do not prove service integration.

### Task 3: Controls, integration and verification

**Files:** PlayerScreen.kt, PlayerViewModel.kt; car subtitle bridge/views as needed; docs/ROADMAP.md and docs/ARCHITECTURE.md.
**Interfaces:** Existing subtitle picker adds Live captions configuration; Start/Stop and English/Turkish recognition choice. Existing subtitleCue flow remains the single overlay source.

- [x] Test shared active/unavailable state and selecting Off/another subtitle. Premium uses the existing billing facade; physical native gating acceptance remains unverified.
- [x] Add compact configuration/status UI; unsupported media shows fixed unavailability, with no enabled fake Start action. Car text remains inside ParkGate.
- [x] Run shared suite and Android assembleDebug; build iOS Debug/Release and inspect Release packaging. Expected: all checks pass.
- [x] Real iOS PCM/layout probe8/8; attempted app menu acceptance but phone accessibility stopped exposing content after Photos picker. Record UI and physical Speech/audio/car acceptance as unverified.
- [x] Dispatch fresh final code review, fix Important/Critical findings with regressions, update ROADMAP with partial scope and test evidence, commit. Do not push/upload.

Execution evidence (2026-10-21): full shared669/0, Android Debug, iOS Debug/Release, Release inspector; Swift PCM/lifetime/locale/tail checks; real iOS AVPlayer + UIKit layout8/8. Important final review finding fixed with regressions; Minor stale Start while ParkGate opens deferred. Main only per owner; no push/upload.
