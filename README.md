# StreamBox

Custom **M3U & XTREAM** playlist player for Android and iOS.  
Users provide their own sources — StreamBox does not host media.

**Package:** `com.alicious.streambox`  
**Stack:** Compose Multiplatform · Koin · Ktor · (SQLDelight / ExoPlayer / AVPlayer next)

## Docs (start here)

| Doc | Purpose |
|-----|---------|
| [docs/PRD.md](docs/PRD.md) | Product requirements |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Technical architecture |
| [docs/ROADMAP.md](docs/ROADMAP.md) | Phased execution checklist |
| [docs/DESIGN_BRIEF.md](docs/DESIGN_BRIEF.md) | Paste into Figma Make |
| [docs/STORE.md](docs/STORE.md) | Store listing & compliance |

Agent rules: `.cursor/rules/`

## Run

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home

# Android
./gradlew :androidApp:assembleDebug
./gradlew :androidApp:installDebug

# iOS — open in Xcode
open iosApp/iosApp.xcodeproj
```

## Current status

Phase 0 — foundation. Shell UI with dark StreamBox home. Waiting on Figma Make for visual polish; M3U/XTREAM next per ROADMAP.
