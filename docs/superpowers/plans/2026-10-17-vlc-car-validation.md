# VLC format validation and car renderer implementation plan

> **For agentic workers:** Use superpowers:executing-plans, inline on main as requested.

**Goal:** Validate the pinned Debug VLC engine with owned format fixtures and expose manual VLC playback in the existing car window.
**Architecture:** Keep a single playback session and asynchronous stop barriers. Propagate renderer revisions independently of playback status. The car owns the VLC drawable while connected; the phone stays a remote for this engine. New media, Retry and connection changes restore AVPlayer. Release excludes VLC.
**Tech Stack:** Kotlin, SwiftUI, MobileVLCKit 3.7.3, Xcode 26.5.
**Spec:** Approved chat scope (items 1 and 2); existing `2026-10-16-mirroring-decoder-feasibility.md` and the existing car-window architecture.

## Global constraints
English strings; no credential URLs in logs; main only. Keep existing vehicle video gate, never attach a VLC car surface while blocked. No mirroring, automatic fallback, RevenueCat, PiP or AirPlay support for VLC. Debug-only prototype.

## Review focus
- Renderer changes with unchanged buffering status must still redraw (revision test).
- Connection/disconnection must release old drawable before transfer (session and simulator checks).
- Phone Watch on phone must not steal the car drawable (mode test).
- Pause, mute and asynchronous Stop must retain existing semantics (full shared suite).
- Format success requires actual video dimensions and time progression; a load request alone is not a pass (standalone local probe).

## Task 1 — Owned format evidence
- [x] Create a standalone simulator VLC probe under tools using locally generated MP4/H.264/AAC, MPEG-TS/H.264/AAC, Matroska/MPEG-4/MP3 and HLS fixtures; no third-party streams.
- [x] Run each fixture to actual advancing playback, inspect picture, exercise pause/resume/stop and a corrupt fixture; save results outside git and document limits.

## Task 2 — Car renderer
- [x] Tests RED: manual compatibility selection while connected, default restored on disconnect, player mode remote for car VLC, renderer identity changes even at the same status.
- [x] Add StreamPlayer renderRevision default and session propagation, CarNowPlaying renderer/engine flags and bridge UIView getter. Offer manual VLC in the car window for channels; preserve external media restriction.
- [x] SwiftUI mounts the drawable in a safe-area container only when gate permits, removes it on dismantle and identifies each renderer. Phone compatibility+car mode is remote.
- [x] Full shared suite and Android Debug compile GREEN; simulator picture, gate hide/show and native return; signed device and Release simulator builds; verify VLC absent in Release.
- [x] Independent review, address material findings, update architecture and roadmap, commit.

## Execution record
Initial tree clean at eb0261c. Current work is an extension of the approved Debug experiment; physical-car evidence remains pending.

Evidence so far: three intended RED tests failed for the missing behavior. A fourth RED regression
caught Stop causing the phone observer to create an unused replacement; engine metadata is now read
without lazy player allocation. Full shared suite 218 tests, zero failures/errors; Android Debug and
signed iPhone Debug build passed. No plan rulings or deferred findings so far.

### Format evidence
`tools/run_vlc_format_probe.sh` builds a separate simulator app, serves only the owned fixtures on
loopback with HTTP single byte-range support and terminates the probe after completion. MP4 with a
tail moov atom initially timed out against the non-seekable test server; adding ranges fixed it
without modifying the fixture. Final JSON: `/tmp/streambox-vlc-format-results.json` (not committed).
MP4 H264/AAC, TS H264/AAC, MKV MPEG4/MP3 and HLS all produced 640x360 video, discovered audio tracks,
advanced >1.5 seconds before and after pause, held pause without drift, and acknowledged async Stop
in 95–100 ms. The owned MP4 pattern was visually inspected.

Corrupt MP4 produced no playback and no engine Error within 8.1 seconds; the harness records
`timeout_without_playback`. This is not proof of an application error message or a production
startup watchdog. Those remain a limitation of the prototype. No interruption/network-loss or
physical hardware behavior is inferred from these short loopback tests.

Recreate fixtures with any local FFmpeg executable (no runtime dependency in the app):
```sh
mkdir -p /tmp/streambox-vlc-fixtures
cd /tmp/streambox-vlc-fixtures
ffmpeg -f lavfi -i 'testsrc2=size=640x360:rate=25' -f lavfi -i 'sine=frequency=440:sample_rate=44100' -t 20 -c:v libx264 -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k owned.mp4
ffmpeg -i owned.mp4 -c copy -f mpegts owned.ts
ffmpeg -i owned.mp4 -c:v mpeg4 -q:v 5 -c:a libmp3lame owned.mkv
ffmpeg -i owned.mp4 -c copy -hls_time 2 -hls_list_size 0 owned.m3u8
printf 'StreamBox invalid media test fixture\n' > corrupt.mp4
```
Then run `SIMULATOR_UDID=<booted simulator> bash tools/run_vlc_format_probe.sh` from the repository.

### Integration evidence
Car-window HLS playback with VLC was visually verified, including the default-player button.
Synthetic 15 m/s data hid the picture and showed the existing parked message; restoring slow data
reattached live video. Returning to AVPlayer restored live picture. The phone player showed only
remote controls and disabled Watch on phone during car VLC. The existing speed heuristic is not a
parking-brake sensor and was not changed here.

Visual testing found stale idle metadata replayed when renderer revision arrived during a playlist
lookup. `rendererRevisionDoesNotReplayStaleIdleWhilePlaylistLookupIsPending` reproduced it RED.
Renderer revision now participates in the same typed combine as media/state instead of combining
with an already-produced snapshot. The whole shared suite is GREEN: 219 tests, zero failures/errors.
Independent source review found no actionable findings. No rulings or deferred review minors.

Final verification: simulator Debug, signed iPhone Debug and simulator Release all built successfully
with Xcode 26.5 after the stale-idle correction. Packaging regression passed; actual Release bundle
and Mach-O exclude MobileVLCKit. Final signed build installed on Ali iPhone via devicectl.
No actual car playback or physical iPhone playback has been claimed for this change. No source changes
after the final 219-test suite and builds; final follow-up edits only record verification in docs.
