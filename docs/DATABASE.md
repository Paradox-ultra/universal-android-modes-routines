# Database schema

Room database `modes_routines.db`, **version 2**. The exported schema JSON is in
`app/schemas/app.paradox.modesroutines.core.database.AppDatabase/2.json`.

| Table | Key | Columns | Notes |
|---|---|---|---|
| `modes` | `id` (auto) | name, description, icon (emoji), color (ARGB), priority, enabled, `configJson`, active, activatedAt, createdAt, updatedAt | `configJson` = `ModeConfig` (settings map, launch app, notification, auto-off, activation/deactivation triggers) |
| `routines` | `id` (auto) | name, description, enabled, `triggersJson`, `conditionJson`, `actionsJson`, `elseActionsJson`, cooldownSeconds, priority, stopOnFailure, lastRunAt, createdAt, updatedAt | JSON uses a `type` discriminator per trigger/condition/action |
| `executions` | `id` (auto) | routineId, routineName, trigger, startTime, endTime, status, error, `detailsJson` | Indexed by routineId and startTime; trimmed to the newest 500 |
| `mode_setting_records` | (modeId, settingKey) | previousValue, desiredValue, applied, updatedAt | Mode State Manager ownership/restore data |
| `active_runs` | runId | routineId, status, resumeAt, updatedAt, `stateJson` | In-progress runs for crash recovery (added in v2) |
| `variables` | name | value, updatedAt | Routine variables |
| `permission_states` | permissionId | granted, lastChecked | Used to detect revoked permissions |

`DeviceCapability` from the original spec is computed live by `CapabilityDetector` rather than
stored, so it can never be stale.

## Migrations

Destructive fallback is disabled. Each schema change must bump the version and add a `Migration`
to `AppDatabase.MIGRATIONS`, with a test against the exported schema. Unknown JSON fields are
ignored, so new trigger/action types can be added without a schema change.
