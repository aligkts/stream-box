# P3.2 Car setup onboarding — design

Status: approved by the owner in chat on 2026-11-10 (choices A / A, design "onaylıyorum").
Roadmap: master plan `2026-10-17-cartv-parity.md` row P3.2.

## Goal

Before a user reaches the car, the phone explains the car features and asks for the two permissions the car needs, each behind a short explanation. No system permission prompt should appear on the phone while the user is in the car.

Today:

- Onboarding (3 pages: splash, value, add playlist) says nothing about the car, Cast, mirroring or My videos, and is shown only on first run.
- Location permission is requested by `CarGate.start()` when the car window scene connects, so the prompt shows up on the phone while the user sits in the car, possibly driving.
- Local network permission is triggered by the first DLNA receiver start. From the phone Cast screen that is in context; from the car Cast tab (car window or CarPlay template browser) it is not.
- Camera (QR) and speech (live captions) are already asked in context. Out of scope.

## Scope

In:

1. A "Car setup" screen (shared Compose, iOS only).
2. When it is shown: once automatically, and from Settings at any time.
3. Permission rows for location and local network.
4. Car side never triggers either prompt; it points to the phone instead.

Out: camera/speech permissions, an Android car intro, new languages, any change to how the park gate decides once location is granted.

All new strings are English only (`values/strings.xml`, `en.lproj`); no `values-tr` / `tr.lproj` additions.

## 1. The Car setup screen

One scrollable page, title "Car setup".

Feature sections (icon, title, two lines of body):

- Watch on the car screen — video only while parked; audio keeps playing while driving.
- Cast — send video from other apps to StreamBox.
- Mirror — show the phone screen on the car.
- My videos — add your own videos and watch them in the car.

Permission rows:

| Row | States | Action |
|---|---|---|
| Location | Not asked → "Allow"; Granted → check mark; Denied/restricted → "Open Settings" | "Allow" calls `requestWhenInUseAuthorization()`; "Open Settings" opens the app's Settings page |
| Local network | Not asked → "Allow"; Asked → "Asked" (no granted state: iOS has no API to read it) | "Allow" starts the DLNA receiver for a few seconds with a new owner `.setup`, then stops it; this is what makes iOS show its prompt. Sets the "local network asked" flag |

The location row refreshes when the authorization changes and when the app returns to the foreground (after "Open Settings").

Bottom: "Done" button. Back/close also dismisses. Either way marks the screen as shown.

## 2. When it is shown

New settings flag `car_setup_shown` (via `SettingsRepository.getValue/setValue`).

Shown automatically on the phone when all hold:

- platform supports it (`CarSetupControl.isSupported`, true only when iOS installed its hooks);
- onboarding is completed;
- `car_setup_shown` is not set;
- the main screen is the current destination (not the player, not an add-source flow) and no playback is active in `PlaybackSession`.

So a new user sees it after onboarding and adding a first playlist, back on Home; an existing user (onboarding done long ago) sees it once on the next app open. It is shown at most once automatically per install; dismissing sets the flag even without granting anything.

Settings gets a "Car setup" row (iOS only) that opens the same screen at any time.

Android: `isSupported` is false, so neither the automatic show nor the Settings row appears.

## 3. Car side behaviour

### Location

- `CarGate.start()` no longer calls `requestWhenInUseAuthorization()`. It reads the current status, starts updates only when authorized, and keeps feeding authorization changes to `ParkGate` (granting on the phone while the car is connected turns video on without reconnecting).
- `VideoBlock.NO_PERMISSION` now covers not determined, denied and restricted.
- Car window message for `NO_PERMISSION`: "Open StreamBox on your iPhone → Car setup to allow Location". Other messages unchanged.

### Local network

New settings flag `local_network_asked`. It is set when:

- the Car setup "Allow" button is pressed, or
- the receiver starts for the phone Cast screen (`.phoneScreen`), or
- migration: the receiver has ever reported a running state before (see below).

Car Cast tab (car window and CarPlay template browser): starts the receiver only when `local_network_asked` is set. Otherwise it does not start it and shows "Open StreamBox on your iPhone → Car setup to allow Local Network".

Migration for existing installs: on app start, if `local_network_asked` is missing but the DLNA device id setting (`DlnaBridge.KEY_UDN`, written the first time the receiver configures itself) already exists, set the flag. The check runs in `iosMain` next to `DlnaBridge`, or the key moves to a shared constant. This keeps the owner's car test working without a new prompt.

## 4. Structure

Shared (`commonMain`):

- `platform/CarSetupControl` object, same pattern as `CastReceiverControl`: iOS installs hooks `locationStatus(): String` ("notDetermined" / "granted" / "denied"), `requestLocation()`, `openAppSettings()`, `askLocalNetwork()`, plus `reportLocationStatus(String)` feeding a `StateFlow`. `isSupported` = hooks installed.
- `domain/carsetup/CarSetupPolicy`: pure functions — should the screen show automatically (inputs above), row states from (location status, local-network flag).
- `CarSetupStore` over `SettingsRepository` for the two flags, including the migration.
- `presentation/screens/carsetup/CarSetupViewModel` + `CarSetupScreen`, registered in Koin with explicit `viewModel {}`; `KoinGraphTest` resolves it.
- `App.kt`: `CarSetupDestination`; the main screen observes the "should show" decision and navigates once.
- Settings: "Car setup" row when supported.

iOS:

- `iOSApp.swift` installs `CarSetupControl` hooks (a small `CLLocationManager` holder for status/requests/changes; `UIApplication.openSettingsURLString`; receiver owner `.setup` with a short timer).
- `DlnaReceiver.Owner` gains `.setup`.
- `CarGate`: no request; authorized-only updates.
- `CarWindowModel` and `CarPlayBrowser`: Cast tab checks `local_network_asked` (read through a small Swift-visible accessor on the store) before starting the receiver; car window and template show the "open on your iPhone" text otherwise.

No analytics beyond an optional `CAR_SETUP_SHOWN` / `CAR_SETUP_DONE` event without parameters. Nothing permission-related is logged beyond state names.

## 5. Error handling

- Hooks missing (Android, tests): screen never auto-shows; rows hidden.
- "Allow" for local network while the receiver is already running for another owner: just sets the flag; the existing run already caused the prompt.
- Setup owner stop timer always fires (also when the screen closes early), so the receiver does not keep running because of setup.
- Location authorization changing while the car window is connected: `CarGate` reacts through the delegate as today.

## 6. Testing

Unit (commonTest):

- `CarSetupPolicy`: new user after onboarding; existing user; already shown; playback active; not on main; unsupported platform.
- Row states for every location status × local-network flag.
- `CarSetupStore`: flags persist; migration sets `local_network_asked` only when the DLNA device id exists.
- `CarSetupViewModel`: Done/back set `car_setup_shown`; Allow calls the right hook; status flow updates rows.
- `KoinGraphTest` includes the view model.

iOS simulator (Xcode 26.5), with permissions reset (`xcrun simctl privacy ... reset`):

- Fresh install: onboarding → add playlist → Home → Car setup appears once; Allow location → prompt → check mark; deny path → "Open Settings".
- Existing-user path: flag cleared, onboarding done → appears on next open; not again after Done.
- Settings → Car setup reopens it.
- Car window (where available on the simulator): without location permission shows the new message and no prompt; Cast tab without the flag shows the new message and does not start the receiver.

Gates: shared iOS-simulator test suite, `:androidApp:assembleDebug`, iOS Debug and Release builds (Xcode 26.5), packaging tests and Release inspector.

Not verifiable here: real iOS local network prompt timing on a device, real car — owner check after the 2026-11-11 car test.
