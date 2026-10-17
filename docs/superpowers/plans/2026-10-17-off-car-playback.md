# Playback improvements without a car

> Use superpowers:executing-plans with a disjoint local-video worker and one final independent review. Work on main as requested.

**Goal:** Bound VLC waiting, play imported videos on the phone, and collect truthful off-car lifecycle evidence.
**Spec:** User approved the proposed 1 → 2 → 3 scope in chat.
**Architecture:** A monotonic, deterministic compatibility watchdog bounds startup/rebuffering at 20 seconds while playback is requested. Timeout stops the native backend behind the existing async barrier and keeps a terminal error until Retry/default/native selection. Reuse the shared session and native player for local phone video, preserve resume and mini-player reopening; a connected car retains remote behavior. New strings English only; no credentials logged; VLC remains Debug only.

## Review focus
Pause must suspend timeout; recovery starts a fresh budget. Late callbacks must not clear a timeout error or restart sound. Async stop must precede replacement. Local video navigation must adopt current playback rather than restart; missing files must not expose another stream. Physical background/network tests cannot be inferred from simulator/build success.

## Tasks
- [x] VLC timeout: RED watchdog boundary/pause/rebuffer/stop tests and relay late-state/error-stop tests; implement monotonic Swift poll integration, stop/error handling and Retry via existing session; full suite GREEN.
- [x] Local video: phone navigation/native player, title, progress/seek, resume/adoption, missing file, delete/mini routes; channel-only features hidden; targeted RED→GREEN plus full suite.
- [x] Verification (closed 2026-10-17; simulator, build and owner-reported iPhone checks done — remaining physical Home/background, network loss, interruption and engine-switch checks moved to the car/device test list in ROADMAP 8d): simulator local playback and VLC invalid-media timeout/Retry, iPhone install/launch and accessible physical lifecycle tests; record unexecuted checks honestly. Android Debug and iOS Debug device/simulator plus Release packaging checks.
- [x] Independent review, material findings fixed, docs/ROADMAP updated and commit.

## Execution record
Initial main clean at 0dc590b. Local video implementation delegated with disjoint ownership; parent handles timeout/native VLC bridge and integration verification. No car test list requested.

## Verification evidence
- Initial watchdog tests: 4 tests, 3 intended RED failures; relay tests: 5 tests, 2 intended RED failures.
- Terminal transport commands clearing Error reproduced RED and were guarded.
- Local-video worker verified selection/missing-file and stale-route retry RED→GREEN; all edits integrated.
- Independent reviewer found three material issues. All reproduced RED together (13 tests, 3 failures):
  cached Playing bypassing stall budget, compatibility errors entering backup fallback, and EOF adoption.
  Fixes: `frozenMediaClockTimesOutEvenWhenNativeStillReportsPlaying`,
  `aManualCompatibilityErrorDoesNotAutomaticallySwitchEngineToABackup`,
  `aCompletedVideoCanBeSelectedAgainAndPlayAlsoRewinds`.
- Additional EOF saved-position and failed-item adoption bugs reproduced RED (5 local player tests,
  2 failures); fixed with explicit restart-from-beginning and nonallocating constructor reads.
- Full shared suite: 236 tests, zero failures/errors; Android Debug build passed.
- Real adapter probe initial run: timeout 20.10 s, explicit pause 22.09 s without failure, resumed
  timeout 20.20 s; new TS backend reached 1702 ms Playing and final release acknowledged.
  Final-source probe repeat and simulator UI evidence are recorded below when complete.
- One early fullsuite failed because simultaneous worker/parent Gradle runs wrote the same binary
  test output (`NoSuchFileException`); sequential reruns passed. No product failure inferred.
- Device Debug build and installation succeeded. Physical lock/background/network behavior needs
  direct observation; user was asked only for off-car phone checks. No vehicle checklist emitted.
- No review findings deferred and no plan rulings.

Final-source adapter probe passed again (`/tmp/streambox-vlc-timeout-final.json`), including pause,
20-second resume timeout and recovery. Simulator UI: the existing owned 40-second clip played on the
phone with no car connection, progress was visible, Play at EOF restarted at 0:00, and pausing in the
mini bar then reopening retained 0:31. Automated slider setting/drag was not delivered reliably by
CUA, so no visual seeking claim is made; the seek behavior is covered by the shared tests and the
physical-device question includes a touch check. The two old car-only English labels were updated
to reflect phone playback. Device functional build is installed; user phone checks remain pending.

Final adapter repeat: startup timeout 20.10 s, pause 22.10 s, resumed timeout 20.20 s, recovery Playing
at 1780 ms and release acknowledged. Simulator Debug, signed device Debug and simulator Release
builds passed; packaging test and actual Mach-O/bundle checks confirmed no VLC in Release. Functional
Debug build installed on Ali iPhone. English copy-only updates followed that install and are included
in source; no further install was forced while the user was asked to test playback. The full suite
was rerun on the source tree after those copy edits.

Physical follow-up (user-reported 2026-10-17, Ali iPhone): local video picture, audio and duration
bar are normal. Audio continues while the screen is locked; unlocking shows that playback position
has advanced. This confirms lock continuation, not video presentation on the lock screen. A separate
Home/background transition, explicit seek gesture, physical network loss/recovery, audio interruption
and physical engine switches were not explicitly confirmed.

Status: implementation and simulator checks done; the reported physical local-video and lock checks
are recorded as passed. Remaining lifecycle checks stay open in ROADMAP; no claim that they passed.


## Autonomous follow-up: controlled HTTP interruption and real engine switches
User authorized choosing and continuing remaining off-car work. Keep this verification-only:
exercise the existing real StreamPlayerFactory, AVPlayer and Debug VLC adapter in a standalone
simulator app. Do not infer physical radio-loss, calls or background transitions from these results.

- [x] Play owned HLS natively, switch to VLC, stop HTTP body delivery after observed playback,
  require bounded Error, restore delivery, explicitly Retry to native and observe time advance.
- [x] Verify paused engine changes retain pause and mute intent (not measured acoustic silence),
  then require asynchronous final release acknowledgement.
- [x] Reviewer cleanup finding reproduced: 3 helper tests, 2 RED failures; nonzero termination and
  thrown termination now propagate failure while always unblocking and closing the HTTP server.
  All 3 tests GREEN. Mute result fields now explicitly report cached intent only.
- [x] Fresh shared suite, final probe results, ROADMAP evidence and commit.

Initial harness calibration: the paced HLS source can take more than 18 seconds for AVPlayer readiness;
18-second startup attempts were inconclusive, not product regressions. A 45-second phase readiness
limit and progress artifact distinguish startup buffering from an injected stall. One whole-run
180-second deadline expired without a final result; that run is failed, not accepted evidence.


The controlled run reproduced a production state bug: paused VLC → native return became Buffering
while the new asset was unready. Two native backend tests were RED:
`pauseDuringAssetLoadingIsNotOverwrittenByPolling` and
`resumeOfAnUnreadyAssetReportsBufferingRatherThanPlaying`. The iOS player now retains explicit
playback intent and queries actual status on Play. Full suite GREEN: 238 tests, zero failures/errors.
A read-only review of this additional native change found no material regressions. Simulator Debug
and signed device Debug builds passed; final real-engine probe and installation outcome follow.

Final-source run passed all seven cases (`/tmp/streambox-network-final.json`): native position 1523 ms,
VLC position 2125 ms, injected body-delivery stall Error after 20.99 s, restored HTTP + native Retry
position 1584 ms, paused switches native → VLC and VLC → native, final async release acknowledged.
Runner exit 0 and simulator termination exit 0. The failed paused-return run remains RED evidence;
it is superseded by this successful run after the native fix. Both reviewers' material findings were
addressed; none deferred. Mute verification is explicitly intent only.

Final checks: 238 shared tests, zero failures/errors; 3 cleanup tests passed; VLC Release cleanup
check and shell/diff checks passed. Simulator Debug and signed device Debug builds passed. Updated
app installed on Ali iPhone. Physical Home/background, radio loss/recovery, audio interruptions and
engine switching remain unverified; no vehicle tests or checklist added.
