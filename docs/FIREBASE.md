# Firebase setup

Target: **both Android and iOS** (Analytics + Crashlytics).

## Android (ready in code)

1. Create a Firebase project and add Android app `com.alicious.streambox`.
2. Enable **Analytics** and **Crashlytics**.
3. Download `google-services.json` → place at `androidApp/google-services.json`.
4. Rebuild. Plugins apply automatically when the file exists.
5. Without this file, the app still builds; analytics stays local (`LoggingAnalytics`) and Crashlytics is a no-op.

## iOS (planned next)

Add iOS app in the same Firebase project, place `GoogleService-Info.plist` in `iosApp`, then wire Firebase iOS / GitLive KMP. Current iOS reporters are no-ops until that lands.

You can fully test the app **before** creating a Firebase project — Firebase is optional for local runs.
