# Test report — v0.1.0-alpha (2026-12-06)

## Lint

`./gradlew lintDebug` — 0 errors (warnings: mostly UseKtx style hints).

## Unit tests (JVM) — 41 passed, 0 failed

`./gradlew testDebugUnitTest`

| Suite | Tests | Covers |
|---|---|---|
| `ConditionEvaluatorTest` | 9 | AND/OR/NOT, nested groups, time ranges across midnight, weekdays, Wi-Fi SSID matching, variables, mode state, diagnostic trace |
| `ModeStateManagerTest` | 11 | Apply/restore, manual-change protection, priority conflicts and hand-over, newer-higher override, permission failure reporting, crash recovery, idempotent activation, ringer-before-DND ordering, post-apply verification, reverse-order DND/ringer restore, lossless raw baseline |
| `RoutineEngineTest` | 16 | Trigger matching, battery threshold crossing, THEN/ELSE, skipped when conditions fail, cooldown, duplicate-trigger lock, cancellation, transient-failure retries, failure with suggested fix, stop-on-failure, branch/repeat/math/stop, mode actions and mode activation triggers, nesting/self-call guard, alarm target routing, next-fire calculation, event chain limit |
| `SerializationAndImportTest` | 5 | All templates round-trip, ModeConfig enum-map JSON, unknown fields / unknown action types, import review (network requests, mode re-linking, disabled on import), nested action flattening |

## On-device verification

**Device:** Android Emulator, AVD "Medium Phone", `sdk_gphone64_x86_64`, Android 17 (API 37).
**No physical device was tested.** Special access for the test was granted with adb
(`appops WRITE_SETTINGS allow`, `cmd notification allow_dnd`, `pm grant POST_NOTIFICATIONS`).
Values below were read back from the system with `adb shell settings get …` / `cmd media_session`.

| # | Scenario | Result |
|---|---|---|
| 1 | Install `app-debug.apk`, cold launch | PASS — launch 4.6 s, no crash buffer entries, Home shows live data |
| 2 | Create "Sleep" mode from preset in the UI, save | PASS |
| 3 | Activate Sleep from the Modes switch | PASS — brightness 200→26 (10% of 255), timeout 120000→30000, DND off→alarms only (`zen_mode=3`), media 5→2/15 |
| 4 | Deactivate Sleep | PASS — exact baseline restored: brightness 200, timeout 120000, DND off, ringer normal, media 5/15 |
| 5 | History shows each applied setting | PASS |
| 6 | Discover → template → review dialog (triggers, actions, permissions, warnings) → builder → save | PASS — saved disabled as designed |
| 7 | Enable routine "Restore brightness when charging"; app sent to background; simulate charger (`dumpsys battery set ac 1`) | PASS — listener foreground service (`specialUse`) running; brightness 40→153 (60%) |
| 8 | Cold boot of the emulator without opening the app; simulate charger | PASS — TriggerService restarted by BootReceiver; brightness 40→153; no crashes |

### Defects found on the emulator and fixed in this build

1. **DND reported applied but was immediately turned off** when the ringer mode was changed afterwards (Android 15+ implicit DND rules). Fix: deterministic apply order (ringer before DND) + post-apply verification that reports settings the system reverted. Regression tests added.
2. **Ringer stayed on vibrate after deactivation** because DND forced it silent and the restore logic treated that as a manual change. Fix: restore in reverse (LIFO) order. Regression test added.
3. **Brightness restored as 199 instead of 200** (percentage rounding). Fix: restore baseline stored in raw device units. Regression test added.

### Defect found by lint / CI

4. **Listener service would crash on Android 10/11** (NetworkCallback(int) is API 31+, `NoSuchMethodError`). Fix: use the no-arg constructor below API 31. Re-verified the charger trigger on the Android 17 emulator afterwards; **Android 10/11 not run** (no API 29/30 system image installed).
5. CI: `gradlew` was committed without the executable bit; fixed.

## Not tested

Physical devices and OEM skins; time/date triggers firing on device; Wi-Fi, Bluetooth, screen,
headset and notification triggers on device; Quick Settings tile; HTTP actions against a live
server; Android 10–16 devices; light/dark theme switching; TalkBack.

## APK

`app-debug.apk` — application ID `app.paradox.modesroutines`, versionName `0.1.0-alpha`,
versionCode 1, minSdk 29, targetSdk 35, compileSdk 37, debug-signed.
SHA-256 is published with the GitHub release.
