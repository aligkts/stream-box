# StreamBox — SQLDelight Migrations

## Current

- Database: `StreamBoxDatabase`
- Package: `com.alicious.streambox.db`
- File: `streambox.db`
- Schema version: **5**
  - v1: `playlist`, `category`, `channel`, `app_setting`
  - v2 (`migrations/1.sqm`): adds `recent_channel` (recently watched, capped at 50 rows)
  - v3 (`migrations/2.sqm`): adds `channel_health` (last background check result per channel)
  - v4 (`migrations/3.sqm`): adds `local_video` (imported videos and where playback stopped)
  - v5 (`migrations/4.sqm`): adds `local_video.subtitle_file_name`

## Strategy

1. Schema lives in `shared/src/commonMain/sqldelight/com/alicious/streambox/db/*.sq`
2. For breaking changes, add numbered migrations under:
   `shared/src/commonMain/sqldelight/com/alicious/streambox/db/migrations/`
   e.g. `1.sqm`, `2.sqm` (SQLDelight convention)
3. Bump schema only via migrations — never edit production CREATE casually after ship
4. Cascading deletes are done in `SqlDelightPlaylistRepository` (explicit transaction), not FK PRAGMA

## Verify

Migration and recents tests live in `shared/src/iosTest` (in-memory native driver):

```bash
./gradlew :shared:iosSimulatorArm64Test
```

```bash
./gradlew :shared:generateCommonMainStreamBoxDatabaseInterface
./gradlew :androidApp:assembleDebug
```
