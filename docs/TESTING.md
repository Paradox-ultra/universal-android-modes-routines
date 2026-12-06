# Test report: v0.2.0-alpha (2026-12-07)

**Device:** Android Emulator, Android 17 (API 37). **No physical device has been tested.**

## Automated

| Suite | Result | How |
|---|---|---|
| JVM unit tests | 81 passed | `./gradlew testDebugUnitTest` |
| Lint | 0 errors | `./gradlew lintDebug` |
| Instrumentation | 8 passed | Install the debug and androidTest APKs, then `adb shell am instrument -w app.paradox.modesroutines.test/androidx.test.runner.AndroidJUnitRunner` |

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

To repeat the process-death check: run the `RecoverySeed` class with `-e seed true` (**replaces all routines on that device**), open the app, connect the charger, then `adb shell run-as app.paradox.modesroutines kill -9 <pid>`.

## Not tested

Physical phones and OEM skins; Android 10-16; time, Wi-Fi, Bluetooth, screen, headset and notification triggers on a device; Quick Settings tile; HTTP actions against a live server; reboot during a wait; TalkBack and large fonts.
