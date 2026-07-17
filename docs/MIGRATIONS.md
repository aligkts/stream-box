# StreamBox — SQLDelight Migrations

## Current

- Database: `StreamBoxDatabase`
- Package: `com.alicious.streambox.db`
- File: `streambox.db`
- Schema version: **1** (includes `playlist`, `category`, `channel`, `app_setting`)

## Strategy

1. Schema lives in `shared/src/commonMain/sqldelight/com/alicious/streambox/db/*.sq`
2. For breaking changes, add numbered migrations under:
   `shared/src/commonMain/sqldelight/com/alicious/streambox/db/migrations/`
   e.g. `1.sqm`, `2.sqm` (SQLDelight convention)
3. Bump schema only via migrations — never edit production CREATE casually after ship
4. Cascading deletes are done in `SqlDelightPlaylistRepository` (explicit transaction), not FK PRAGMA

## Verify

```bash
./gradlew :shared:generateCommonMainStreamBoxDatabaseInterface
./gradlew :androidApp:assembleDebug
```
