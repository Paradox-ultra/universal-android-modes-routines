# Test report: v0.3.0-alpha (2026-12-07)

**Device:** Android Emulator, Android 17 (API 37). **No physical device has been tested.**

## Automated

| Suite | Result | How |
|---|---|---|
| JVM unit tests | 93 passed | `./gradlew testDebugUnitTest` |
| Lint | 0 errors | `./gradlew lintDebug` |
| Instrumentation | Passed (runner reports 9, including the normally skipped RecoverySeed) | Install the debug and androidTest APKs, then `adb shell am instrument -w app.paradox.modesroutines.test/androidx.test.runner.AndroidJUnitRunner` |

CI runs unit tests and lint and builds all variants; it does not run instrumentation tests.

## Manual, on the emulator

| Scenario | Result |
|---|---|
| Upgrade from v0.1.0 (database v1 to v2) | PASS: modes, routines and history kept |
| Sleep mode on, app restart, off | PASS: brightness, timeout, DND and media volume restored exactly; ringer normal |
| Charger routine in background and after a cold boot | PASS (cold boot on v0.1.0) |
| Process death: `kill -9` during a 60 s wait | PASS: resumed, finished on time, completed steps not repeated, history "resumed 1x" |
| Minified `qa` build installed over debug | PASS: data kept, charger trigger fires, no crashes |
| Light and dark themes | PASS |

Rows above were run on v0.2.0. New for v0.3.0, on the minified `qa` build unless noted:

| Scenario | Result |
|---|---|
| Upgrade from v0.2.0 | PASS: data kept, setup wizard not shown |
| First launch with no access | PASS: welcome, features, 5 steps, summary, Home |
| Notification permission denied twice | PASS: the button then opens Android's settings instead of doing nothing |
| App killed mid-setup | PASS: resumes on the same step |
| Access granted elsewhere, then return | PASS: step shows Enabled; granted steps are skipped |
| Relaunch after setup; review from Settings | PASS: wizard not repeated; review opens |
| Access revoked, routine run | PASS: shown as Failed with the reason |
| Imported routine | PASS: stays off; turning it on shows what it does first |
| Mode created, on, off | PASS: brightness 204, 128, 204 |
| Unsaved changes, keyboard in editor, time picker | PASS |
| 200% font on 360x640 dp with 3-button navigation and animations off | PASS after fixing clipped tab labels (Home, Modes, Routines, Settings, setup, builder) |
| Tablet size (800x1280 dp) | PASS: Home only; content stretches to full width |

To repeat the process-death check: run the `RecoverySeed` class with `-e seed true` (**replaces all routines on that device**), open the app, connect the charger, then `adb shell run-as app.paradox.modesroutines kill -9 <pid>`.

## Not tested

Physical phones and OEM skins; Android 10-16; time, Wi-Fi, Bluetooth, screen, headset and notification triggers on a device; Quick Settings tile; HTTP actions against a live server; reboot during a wait; TalkBack (labels were added in code but not heard with the screen reader); setup steps for Wi-Fi, Bluetooth and notification access; the "Restricted by Android" state on a phone.
