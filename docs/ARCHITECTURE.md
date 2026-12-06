# Architecture

## Overview

```
 Platform events                 Automation engine (no UI dependency)              Device
 ───────────────                 ──────────────────────────────────────            ──────
 AlarmManager ──► AlarmReceiver ─┐
 BOOT/UPDATE ──► BootReceiver ───┤                    ┌─► ConditionEvaluator
 BT ACL ──► BluetoothReceiver ───┼─► TriggerEvent ──► RoutineEngine ─┼─► ActionPerformer ──► Settings.System,
 Screen/charger/battery/headset  │   (Graph.dispatch)  │  (locks,     │   (AndroidActionPerformer)  AudioManager,
   /Wi-Fi ──► TriggerService ────┤                    │   cooldown,  └─► ModeController            NotificationManager,
 Notifications ──► EventNotificationListener ─────────┘   retries,       (ModeService ──►            intents, HTTP
 QS tile / notification button / UI ───────────────────►  history)        ModeStateManager)
```

The engine never runs inside composables. The UI only reads Room flows and calls the same entry
points (`Graph.engine.run`, `Graph.modeService.*`) as the background components.

## Source layout

One Gradle module (`app`) with packages that mirror the requested module structure. Splitting into
Gradle modules is planned once the API surface settles; packages already keep the boundaries.

| Package | Contents |
|---|---|
| `core/common` | Serializable domain model: `Trigger`, `Condition`, `Action`, `ModeConfig`, `Routine`, `ActionResult`, `AppPermission` |
| `core/automation` | Pure Kotlin engine: `RoutineEngine`, `ConditionEvaluator`, `ModeStateManager`, `ActionRegistry`, trigger matching, descriptions, permission requirements. **No Android imports** → unit-testable on the JVM |
| `core/database` | Room entities/DAOs (`AppDatabase`), `Repository` implementing the engine's store interfaces |
| `core/device` | Android implementations: `AndroidSettingsDevice`, `AndroidConditionContext`, `CapabilityDetector`, `Notifier`, `SecretStore` |
| `core/permissions` | `PermissionCenter`: live checks, runtime vs. special-access requests, settings intents |
| `integrations/standard` | `AndroidActionPerformer` (intents, notifications, HTTP), `ForegroundTracker` |
| `integrations/shizuku` | `ShizukuDetector` (detection only in this build) |
| `background` | `TriggerRegistry`, `AlarmScheduler`, `TriggerService`, receivers, `ModeService`, `ModeTileService`, `PermissionMonitor` |
| `feature/*` | Compose screens: home, modes, routines (builder), discover (templates/import), settings (permissions, diagnostics…) |
| `ui` | Theme and shared components |

## The ten requested engine components

| Component | Implementation |
|---|---|
| Trigger Registry | `background/TriggerRegistry` — computes which listeners are needed from enabled routines and modes; schedules alarms; starts/stops `TriggerService`; toggles notification matching |
| Trigger Event Dispatcher | `Graph.dispatch` → `RoutineEngine.dispatch` (matches `Trigger.matches(event, ownerKey)`) |
| Condition Evaluator | `core/automation/ConditionEvaluator` (AND/OR/NOT, nested groups, trace for diagnostics) |
| Routine Scheduler | `AlarmScheduler` (exact when allowed, inexact fallback) |
| Action Registry | `core/automation/ActionRegistry` (id, name, category, description, permissions, min SDK, OEM notes, rollback) |
| Action Executor | `RoutineEngine` control flow + `AndroidActionPerformer` side effects |
| Permission Manager | `PermissionCenter`, `PermissionMonitor` (revocation detection) |
| Execution History Manager | `Repository.record` → `executions` table (last 500 kept) |
| Error Recovery Manager | Retry policy for transient failures, `ModeStateManager.recover()`, boot/package-replaced re-registration |
| Mode State Manager | `core/automation/ModeStateManager` |

## Mode State Manager

Table `mode_setting_records` has one row per (mode, setting):

- `desiredValue` – what the mode wants.
- `applied` – this mode currently owns the setting on the device.
- `previousValue` – the user's value before *any* mode touched it (the restore baseline). It is carried along when ownership moves.

Rules:
1. Activation: a setting owned by a **higher-priority** active mode is not touched (recorded as suppressed). Equal or lower priority owners are overridden; the baseline is inherited.
2. Deactivation: a setting is restored **only if the device still shows the value this mode applied** (`SettingsDevice.matches`, tolerant of volume-step rounding). Otherwise the user changed it manually and it is left alone.
3. On deactivation ownership passes to the highest-priority remaining active mode that wants the setting; if none, the baseline is restored.
4. The mode is marked inactive *before* restoration; if the process dies midway, `recover()` (run on app start and boot) finishes restoring any records whose mode is no longer active.
5. All transitions are serialized by a mutex.

## Routine engine guarantees

- Event-driven only; no polling loops.
- Matched routines run concurrently; actions inside a routine run sequentially.
- Execution lock per routine (duplicate triggers while running are skipped and logged).
- Cooldown per routine, persisted (`lastRunAt`).
- Cancellation via `RoutineEngine.cancel(id)`; cancelled runs are recorded.
- Retry policy: up to 2 retries with backoff for failures flagged `transient` (network errors, 5xx).
- Nesting limit 3 for `Run routine`; event chain depth limit 4 for mode-change → routine loops.
- Every run (including skips for unmet conditions/duplicates) produces an `ExecutionReport` with condition trace, per-step status, message, suggested fix and attempt count.

## Background execution model

| Trigger | Mechanism | Needs running service? |
|---|---|---|
| Time, date, interval, mode auto-off | `AlarmManager` (`setExactAndAllowWhileIdle` if allowed, else `setAndAllowWhileIdle`) | No |
| Bluetooth connect/disconnect | Manifest receiver for `ACL_CONNECTED/DISCONNECTED` (exempt from implicit broadcast limits) | No |
| Boot | `BOOT_COMPLETED` receiver | No |
| Notification | `NotificationListenerService` (bound by the system) | No |
| Screen on/off, unlock, charger, battery level/full, wired headset, Wi-Fi | Dynamic receivers + `NetworkCallback` in `TriggerService` (`specialUse` foreground service) | **Yes**, only while such a trigger is enabled |

## Persistence

Room database `modes_routines.db`, version 1, schema exported to `app/schemas/`. Destructive
migration fallback is intentionally **not** enabled: every future schema change must add a
`Migration` to `AppDatabase.MIGRATIONS`. Complex automation definitions are stored as versioned
JSON (`kotlinx.serialization`, `ignoreUnknownKeys = true`) so new trigger/action types do not
require table changes.

## Dependency injection

`Graph` is a small manual service locator. Hilt was listed as recommended; it was deliberately not
added in this first build because AGP 9 + KSP2 + Hilt support was the main compatibility risk with
the locally available JDK 25 toolchain, and the object graph is small. Moving to Hilt later only
touches `App.kt`.
