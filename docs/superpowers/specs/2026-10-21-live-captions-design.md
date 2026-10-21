# P2.6 — on-device live captions: proposed first slice

Status: proposed; owner approval required for the narrower media coverage. P2.6 remains unchecked.

## Intent and feasibility

Generate captions from the currently playing video's audio on the iPhone, and display them on the phone and the parked car screen. Never use the microphone, a cloud recognizer, a second decoder, or an additional provider stream.

The master plan asks for on-device SFSpeechRecognizer. The current native player exposes no PCM stream. Apple's AVPlayerItem.audioMix documentation explicitly excludes HLS, so MTAudioProcessingTap is a candidate for file-based assets only. The bundled MobileVLCKit 3.7.3 exposes its raw player pointer only in a PrivateHeaders category. Its libvlc_audio_set_callbacks documentation says callbacks replace the existing audio output. Using that path would require a separate audio-rendering/synchronization project; it is excluded from this proposal.

Sources:
- https://developer.apple.com/documentation/avfoundation/avplayeritem/audiomix
- https://developer.apple.com/documentation/speech/sfspeechrecognizer/supportsondevicerecognition
- https://developer.apple.com/documentation/speech/sfspeechrecognitionrequest/requiresondevicerecognition
- Bundled MobileVLCKit Headers/vlc/libvlc_media_player.h and PrivateHeaders/VLCMediaPlayer+Internal.h.

## Proposed scope (agent recommendation, not yet approved)

Implement iOS captions for native file-based playback where a PCM tap actually produces audio. Start with local owned files; progressive remote media is enabled only after the same capture path is verified. Do not infer support merely from a URL extension. HLS, compatibility/VLC, mirroring, DRM, system PiP and external AirPlay caption presentation are unsupported. Android is unaffected. Browser-origin playback follows the same native capability checks; it gains no special capture permissions.

This is a partial P2.6 delivery. Keep the parent checkbox open and record supported media and remaining live-stream coverage explicitly. Do not advertise universal live-TV captions.

## User behavior

Add an English “Live captions” action in the existing subtitle controls. Off is the default. The action opens a compact configuration/status view with the recognition language and Start/Stop. Offer English and Turkish recognition locales where the device supports them; language choice controls recognition, not translation. Keep all new interface strings English per ROADMAP.

Request Speech permission only after Start. Do not request microphone permission. Before starting require authorized Speech access, an available recognizer supporting on-device recognition for the selected locale, an eligible native media item and a delivered PCM format. Always set requiresOnDeviceRecognition=true. If a model or permission is unavailable, explain it with a fixed message and keep playback running. Do not fall back to network recognition or show an endless starting state. Bound starting without buffers to five seconds; show “Live captions aren't available for this video.”

Starting live captions disables embedded/external subtitles. Selecting another subtitle or Off stops recognition. Render partial recognized text through the existing caption overlay, bounded to two lines; retain no transcript. Clear the cue on stop, pause, buffering, seek, media change, engine change, interruption, backgrounding or car disconnect. Explicit Start is required again after an interruption; no surprise recognition restarts. Refresh recognition tasks within platform limits only while the current explicit session remains valid. Late callbacks must carry an item/session generation and cannot resurrect old text.

Car text remains inside ParkGate. Caption capture must not bypass the existing playback gate. Phone captions can function without a car. A language change ends the current request and requires Start again.

## Implementation boundaries

Use a small Swift Speech/tap service and an iOS bridge, keeping Speech types out of common Kotlin. The audio tap is read-only: copy a bounded amount of PCM for recognition, preserve the original audio buffers unchanged and never wait for Speech on the realtime audio callback. Transfer buffers through a bounded queue; drop excess data instead of blocking playback. Synchronize tap shutdown and task cancellation; release all buffers and callback contexts after the audio system relinquishes them. Detach only the audio mix owned by this service and never replace an unrelated mix.

Expose capability/state/text to the shared subtitle presentation through a small platform interface with an unavailable Android implementation. Shared session state owns mutual exclusion and invalidation. Do not log media URLs, recognized text, buffer contents or raw Speech errors; map errors to fixed user-facing states. No persistence, analytics events, audio recordings or transcript files.

Treat this as the planned Pro capability through the existing billing facade. Respect PAYWALL_ENABLED=false during the current soft launch; do not activate global billing or invent products/keys.

## Verification and acceptance

First prove a PCM tap on an owned local spoken-audio fixture without changing its audible playback. If the tap fails on the supported native path, do not ship a Start control claiming support; document the blocker and stop feature implementation for a revised design.

Test common policy/lifecycle transitions, subtitle exclusion, stale callback rejection, bounded cue handling and unavailable-platform behavior. Swift tests cover capability checks, generation invalidation and bounded buffering independently of hardware Speech availability. Build shared tests, Android Debug and iOS Debug/Release; inspect Release packaging.

Physical iPhone acceptance is required for actual on-device recognition and audible continuity. Simulator-only success does not prove recognition. Check permission denial, missing locale/model, pause/seek/stop/switch, repeated start/stop, no network fallback, and unchanged audio. Verify ParkGate on a car display before claiming car acceptance. Keep any unverified cases explicit in ROADMAP. No upload or distribution is included.

## Owner decision

Approve this partial file-video scope, or keep P2.6 deferred until a separate HLS/VLC audio-capture and rendering design can cover live TV. This proposal does not silently substitute microphone recognition for playing-audio recognition.
