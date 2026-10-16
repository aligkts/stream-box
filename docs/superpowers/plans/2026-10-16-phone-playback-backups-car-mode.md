# Phone playback, backups and Car mode implementation plan

> **For agentic workers:** Use superpowers:executing-plans. Continue inline under the user’s existing authorization.

**Goal:** Keep the phone playback session useful after navigation, recover from failed channels using user-supplied URLs, then offer large audio controls on the phone.
**Architecture:** Extend the shared PlaybackSession; store backups in existing local settings keyed by channel ID. Car mode uses the same session and never renders video. No new services or dependencies.
**Tech Stack:** Kotlin Multiplatform, Compose, SQLDelight settings, native players.
**Spec:** User-approved Phase 8d order, docs/ROADMAP.md.

## Global constraints
- main only; new strings English; never log stream URLs or credentials.
- Preserve car parked video gate; Car mode on the phone is audio and controls.
- Background OS survival is not promised by retaining an in-process session.

## Review focus
- Exhausted backups must stop retrying; explicit Retry begins at the main URL.
- Switching channel, stopping or loading external media clears old fallback candidates.
- Duplicate, malformed and non-HTTP(S) backups must not be persisted.
- A sleep timer must survive closing the screen, and Stop must cancel it.
- Car mode must restore the previous orientation and avoid video / PiP.

## Task 1: Session sleep timer
- [x] Regression tests for timer after closing screen and Stop cancellation.
- [x] Move countdown to session StateFlow; ViewModel observes it.
- [x] Run shared tests.

## Task 2: Backup streams
- [x] Tests: ordered failover, exhaustion, Retry, channel switch, external switch, validation/persistence.
- [x] Implement BackupStreams settings facade and bounded session fallback.
- [x] Add phone player dialog for newline-separated backup URLs, save feedback and errors.
- [x] Run shared tests and Android build.

## Task 3: Phone Car mode
- [x] Add audio-only large controls, stable visible controls, landscape request and orientation restoration.
- [x] Add mode tests; compile iOS with Xcode 26.5 and Android.
- [x] Review changes and update roadmap with exact verification limits.

## Execution record
- Existing main branch kept under AGENTS.md; user authorized inline execution and the feature order.
- Fallback test first failed on the primary URL remaining selected; timer/mode tests initially failed on missing APIs.
- Invalid-URL regression caught Ktor’s default host for an incomplete `https://` string; explicit authority validation added.
- Independent reviewer found late-error resume after timer expiry and stale fallback while a channel lookup is suspended.
- Both findings reproduced in failing tests, then fixed: preserve playback intent and invalidate candidates at switch request.
- Shared suite: 196 tests, zero failures/errors; Android debug APK builds.
- Xcode 26.5 simulator build passed; backup editor, Car mode entry/pause/exit observed through simulator UI.
- Physical-device verification and long background OS lifecycle behavior remain pending; no foreground service added.
