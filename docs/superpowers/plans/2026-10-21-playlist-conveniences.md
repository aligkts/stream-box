# P2.8 Playlist conveniences Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Paste-detect M3U links and optionally refresh saved playlists once per phone application process.
**Architecture:** Common URL recognition feeds the existing Add Source form only after explicit Paste. A persisted opt-in and singleton startup coordinator share one refresh operation with Settings. Refresh commits must not resurrect deleted sources.
**Tech Stack:** Kotlin Multiplatform / Compose, SQLDelight, existing Ktor importers; main only.
**Spec:** P2.8 in docs/superpowers/plans/2026-10-17-cartv-parity.md; owner authorized continuation after P2.8 was named as the next coding item.

## Global Constraints

- English UI; no clipboard URL/text logs or automatic import; no backend or new dependencies.
- Refresh-on-open defaults off and applies at next app launch, once per process; no repeat on tab navigation or foreground transitions.
- Agent implementation calls: Paste is an explicit Add Source action, avoiding silent clipboard reads; recognize HTTP(S) .m3u/.m3u8 links and explicit M3U export types, at most4096 chars, reject whitespace/control/userinfo/multiple URLs. Unsupported paste preserves the typed form.
- Startup refresh waits for playback idle, never blocks navigation, has a30s budget, skips media servers, retains saved content on fetch/parse errors and never changes playback.
- Keep existing manually hidden-channel list/header behavior, already implemented.

## Review Focus

- Deletion while a refresh fetch is pending cannot recreate a removed source.
- Startup and manual refresh must not issue duplicate overlapping provider requests.
- Clipboard data may contain passwords/tokens: no diagnostics or navigation parameters; never read without Paste.
- Cancellation/timeout must not be swallowed or leave a permanent refreshing state.
- Disabled/onboarding/not-yet-idle startup cases must not initiate a network request.

### Task 1: Paste recognition and persisted preference

**Files:** domain/playlist/PlaylistConveniences.kt; SettingsRepository.kt and SqlDelightSettingsRepository.kt; fake repository; AddSourceViewModel.kt; common tests.
**Interfaces:** copiedM3uUrl(text: String?): String?; SettingsRepository.observeRefreshOnOpen/getRefreshOnOpen/setRefreshOnOpen; AddSourceViewModel.onPasteM3u(text).

- [x] Write failing tests for valid extension/export links, query preservation, malformed/oversized/control/unsupported/multi-URL input, redacted state and no form replacement on rejection.
- [x] Implement bounded detection, explicit Paste form update with fixed errors, and default-off persisted preference.
- [x] Verify focused tests and commit.

### Task 2: Safe single-flight startup refresh

**Files:** RefreshAllPlaylistsUseCase.kt; StartupPlaylistRefresh.kt; importers; PlaylistRepository and SQL/fake implementations; repository/use-case tests; DI and MainViewModel.
**Interfaces:** RefreshAllResult.Busy and shared singleton refresh; StartupPlaylistRefresh.runOnce() and observable state; replaceExistingPlaylistContent(playlist,categories,channels): Boolean commits only if the source is still present in one transaction.

- [x] Write failing tests for disabled/once-only/wait-for-idle/timeout/cancellation/single-flight behavior and deletion during fetch/commit; verify old content/favorites survive errors and successful refresh preserves favorites.
- [x] Add transactional existing-only refresh commits and importer refreshExisting flag; propagate CancellationException.
- [x] Implement singleton startup state machine, idle wait,30s timeout, fixed error states, and shared manual/automatic single flight. Wire root phone view-model.
- [x] Verify focused and SQL-backed tests; commit.

### Task 3: User controls and final verification

**Files:** AddSourceScreen.kt, SettingsScreen/ViewModel.kt, HomeScreen/ViewModel.kt, English resources, docs/ROADMAP.md and docs/ARCHITECTURE.md.
**Interfaces:** Paste button reads LocalClipboardManager only in its click handler; Settings opt-in; Home progress/fixed failure state with dismiss; existing import button remains the only network-triggering Paste follow-up.

- [x] Add UI controls using existing component styles; regression-test form/setting/state transitions.
- [x] Run full shared suite + Android Debug, iOS Debug/Release and Release inspector. Verify phone UI where simulator access permits; document exact gaps.
- [x] Dispatch a fresh whole-change review; fix Important/Critical findings with regressions, record deferred minors, mark P2.8 implementation and acceptance honestly; commit with no push/upload.

Execution evidence (2026-10-21): shared/native686/0, Android Debug, iOS Debug/Release, Release inspector. Fresh final review found no actionable findings. CUA UI was attempted but did not expose usable phone input; clipboard permissions/layout and physical lifecycle remain unverified.30s timeout is cooperative during synchronous parsing/SQL. Owner main-only rule honored; no push/upload.
