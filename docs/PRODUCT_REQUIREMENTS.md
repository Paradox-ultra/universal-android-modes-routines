# Product Requirements — Universal Android Modes & Routines

## 1. Goal and scope

Build a native Android application that recreates and extends the useful parts of Samsung Modes and Routines for non-Samsung Android phones. Primary target manufacturers include Google, Xiaomi/Redmi/POCO, OnePlus, OPPO/Realme, Vivo/iQOO, Motorola, Nothing, ASUS, Sony, and Lenovo.

The product must be a real, installable app—not a UI mockup. It must implement supported operations honestly and explain OS/OEM restrictions rather than faking success.

Initial OS target: Android 10+. Verify API-level requirements and policy restrictions for every feature.

## 2. Primary navigation

Five areas:
1. Home dashboard
2. Modes
3. Routines
4. Discover
5. Settings

Support light, dark, and system themes; accessible text scaling, contrast, touch targets, screen readers, and reduced motion.

## 3. Home dashboard

Show active mode, enabled routines, recent executions, failures, device capability status, quick actions, recommendations, and automation health. Let users rearrange/hide cards. Quick actions include activating/deactivating modes, toggling routines, and creating new items.

## 4. Modes

Provide built-in templates such as Sleep, College, Work, Gaming, and Driving, plus unlimited custom modes.

A mode contains a name, description, icon, accent, priority, activation conditions, device setting changes, linked routines, schedule, and optional automatic deactivation.

Implement a centralized Mode State Manager:
- Track which mode changed each setting and its prior value.
- Detect conflicts when multiple modes control the same setting.
- Support user-configurable priority.
- Restore state only when safe; do not overwrite a newer manual user change.
- Persist state across process death and recover safely after reboot.
- Handle partial failure and permission revocation.

## 5. Routines: WHEN → IF → THEN → ELSE

### Triggers

Implement capability-appropriate triggers from these categories:

- **Time:** exact time, daily, weekdays, weekends, date/range, interval, sunrise/sunset, countdown.
- **Location:** enter/leave geofence, saved places, configurable radius.
- **Connectivity:** Wi-Fi/network changes, selected network where accessible, Bluetooth/audio device connect/disconnect.
- **Battery:** threshold, charging start/stop, fully charged, battery-saver state where accessible.
- **Apps:** selected app foreground/usage detection through UsageStatsManager and user-granted usage access; make detection limitations clear.
- **Device:** screen state, boot, unlock where available, charger, orientation, headset, supported power state.
- **Notifications:** notification received, selected app, keyword/contact filters only with explicit NotificationListenerService consent and data minimization.
- **Sensors:** motion, stillness, proximity, light, orientation, significant motion, only where hardware/API support exists.

Prefer event-driven APIs and OS schedulers. Avoid continuous polling.

### Conditions

Support battery level, time range, weekday, network, Bluetooth device, charging state, current mode, location, app usage, connectivity, headphones, and user-defined variables.

Provide AND, OR, NOT, nested groups, and clear evaluation previews.

### Actions

Use a typed, extensible action registry. Each action declares its identifier, category, parameters, required permissions, minimum API level, capability status, implementation, error mapping, and optional rollback.

Action categories:
- Device: brightness, screen timeout, supported volume streams, ringer mode, DND, orientation and permitted display preferences.
- Connectivity: inspect/detect network state, open Wi-Fi/Bluetooth/mobile-network settings, and use only authorized connection APIs.
- Apps: launch installed apps, supported shortcuts/intents, open URLs, launch navigation, show notifications, start timers, open app settings.
- System: open sound, display, battery, app, location, and accessibility settings.
- Automation: wait, sequence, repeat, stop, activate/deactivate/toggle a mode, run another routine, set/read variables, math, evaluate branches.
- Network: optional HTTP GET/POST and webhooks with timeouts, secure secret storage, allowlisted handling where appropriate, and safe failure behavior.
- Advanced: optional operations through explicitly authorized Shizuku/ADB/root integrations.

Never promise ordinary third-party apps can toggle restricted Wi-Fi, Bluetooth, mobile data, airplane mode, or force-stop other apps when Android prohibits it. Provide a settings shortcut or a clear unsupported status instead.

## 6. Routine builder

Create a visual block/card builder:
- Add/remove/reorder triggers, conditions, actions, delays, and branches.
- Configure multiple trigger and condition groups.
- Duplicate blocks and routines.
- Preview evaluation.
- Test safely, save, enable/disable, cancel, and inspect history.
- Export/import a versioned JSON format.

A sample routine:

```text
WHEN connected to College Wi-Fi
AND weekday is Monday–Friday
AND local time is 08:00–17:00
THEN set ringer to Vibrate
     set brightness to 45% (if allowed)
     enable DND (if policy access is granted)
     activate College Mode
ELSE do nothing
```

## 7. Execution engine

Keep execution independent from UI components. Core components:
- Trigger Registry
- Trigger Event Dispatcher
- Condition Evaluator
- Routine Scheduler
- Action Registry / Executor
- Permission Manager
- Execution History
- Error Recovery
- Mode State Manager

Requirements: serialized/sequential steps, configurable delays, branches, cancellation, duplicate-event protection, locking, cooldowns, bounded retry policies, detailed outcomes, reboot/process recovery, concurrency safety, persistent configuration.

Use BroadcastReceiver, WorkManager, AlarmManager, ConnectivityManager, geofencing/location APIs, NotificationListenerService, UsageStatsManager, and foreground services only where justified and policy-compliant. Respect Android background execution limits and exact-alarm/foreground-service rules. Do not depend on an always-running service.

## 8. Permission Center

Request access only when a user enables a feature that needs it. Explain purpose, data accessed, feature impact, and revocation path.

Potential permissions/special access include notifications, foreground/background location only when necessary, Bluetooth permissions, usage access, notification listener, notification-policy access, modify-system-settings access, exact alarms, and other operation-specific permissions.

Detect revocation and disable/warn about affected features. Do not bypass permission controls. Accessibility must never be used as a blanket permission bypass.

## 9. Device capability and OEM compatibility

Detect manufacturer, model, Android release/API, available APIs, required special access, and optional Shizuku/root status. Prefer runtime capability checks over manufacturer-name assumptions.

For each action display one of:
- Supported
- Supported with permission
- Supported through Shizuku
- Supported with root
- Restricted by Android
- Unsupported on this device
- Not yet verified

Show required setup and a legitimate alternative where possible. Maintain a device/OS compatibility matrix based on real tests.

## 10. Optional advanced integrations

Base app must work without root or Shizuku. Shizuku/ADB/root integrations are optional, modular, explicit, and operation-scoped. Detect availability, explain setup, request authorization, handle disconnection, and provide a standard-mode fallback. Never silently run privileged commands.

## 11. Discover and import/export

Plan local routine templates and a community marketplace. Allow browse/search/filter/save/share, versioned JSON export/import, and ratings when a backend exists.

Treat imported routines as untrusted. Before import, show every trigger, condition, action, external request, required permission, and privileged operation. Never auto-grant permissions or execute arbitrary downloaded scripts. The first release can ship with local templates and import/export; a public backend may come later.

## 12. AI routine generation (optional future feature)

Translate natural-language requests into a draft trigger/condition/action structure. Show the exact draft and compatibility/permission warnings for approval. AI must not authorize or silently execute privileged operations. The core app must work offline without cloud AI.

## 13. Technical architecture

Recommended stack:
- Kotlin, Jetpack Compose, Material 3
- Room, DataStore
- Kotlin Coroutines and Flow
- Hilt
- WorkManager and AlarmManager as appropriate
- Android platform APIs

Suggested modules:
```text
app/
core/{database,permissions,automation,device,common}/
feature/{home,modes,routines,discover,settings}/
integrations/{standard,shizuku,root}/
background/
testing/
docs/
```

Use clean boundaries, repositories, migrations, typed models, error/result types, and testable interfaces. Never lose user data during upgrades.

Suggested entities: Mode, Routine, Trigger, ConditionGroup, Action, Execution, DeviceCapability, PermissionState, and AppSettings. Normalize data where appropriate; do not store unstructured JSON for everything if queryable relational models are needed.

## 14. Privacy and security

Local-first; no mandatory account or cloud. No unnecessary telemetry or upload of notification content. Secure API secrets. Safe import/export and no execution of untrusted scripts. Offer local backup. Cloud sync is opt-in and future scope. Do not commit keystores, passwords, API tokens, or private user data.

## 15. Diagnostics and performance

Show why an automation did or did not run: trigger, condition result, action, permission/API failure, suggested fix, timestamps, and retry. Provide execution history and developer diagnostics.

Battery requirements: event-driven detection, geofencing where appropriate, batched work, minimal wakeups/database writes, no repeated sensor polling, no permanent service by default. Explain OEM battery restrictions to users and provide optional manufacturer-specific setup guidance.

## 16. Testing

Unit tests: condition logic, trigger dispatch, action execution, mode activation/deactivation, priorities, conflicts, restoration, cancellation, retries.

Integration tests: database migrations, permissions, trigger registration, background work, reboot recovery, persistence, action registry, Shizuku disconnect/reconnect.

Test process death, removal from recents, reboot, battery saver, permission revocation, offline state, simultaneous routines, conflicting modes, and OEM background restrictions. Test real devices across manufacturers; do not claim compatibility without evidence.

## 17. Delivery phases

1. Foundation: project, architecture, navigation, design, database, permission center, capability detection.
2. Modes: create/edit/activate/deactivate, state manager, restoration, conflicts.
3. Routine core: builder, trigger/condition/action registries, evaluator, sequential executor, history.
4. Triggers/actions: time, battery, connectivity, location, app usage, notifications, sensors, and supported controls.
5. Advanced integrations: Shizuku/ADB/root, with explicit opt-in and fallbacks.
6. Polish: widgets, Quick Settings tile, import/export, diagnostics, optional AI.
7. Release: regression, battery, security, real-device compatibility, APK build and release notes.

Every phase must compile, pass its relevant tests, and be verified before proceeding. Keep main buildable.

## 18. Release acceptance criteria

Do not call the app complete until:
- Users can create and activate custom modes.
- Users can create routines without code.
- Multiple triggers and conditional logic work.
- Supported actions execute on real devices.
- Execution works while UI is closed to the extent Android permits.
- Modes restore settings safely.
- State persists across process death and reboots where supported.
- Permission and compatibility failures are explicit.
- Tested non-Samsung devices are documented.
- Battery behavior and privacy are reviewed.

## 19. Required deliverables

- Complete Android Studio project and source.
- Gradle wrapper and reproducible build instructions.
- Unit and integration tests with results.
- Debug APK and release APK where signing is available.
- Release notes, architecture documentation, permission guide, compatibility matrix, known limitations, privacy documentation, and feature completion report.

A release APK must not be labelled production-ready merely because it compiles. It must install, launch, and pass the stated smoke/regression tests. If no signing credential is configured, provide a verifiable debug APK and document how the owner can sign a release build.

## 20. Non-negotiable engineering rules

No UI-only prototypes, fake successes, dead buttons, fabricated compatibility, hardcoded permissions, hidden data collection, silent failures, unsupported API claims, or destructive setting restoration. Do not make cloud/root/Shizuku mandatory. Prioritize a working, battery-conscious automation engine over decorative UI.
