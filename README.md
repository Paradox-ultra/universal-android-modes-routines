# Modes & Routines (universal Android)

A privacy-first, open-source automation app for **non-Samsung Android phones** (Pixel, Xiaomi/Redmi/POCO,
OnePlus, OPPO/Realme, vivo/iQOO, Motorola, Nothing, ASUS, Sony, Lenovo…) inspired by Samsung's
Modes and Routines. It uses standard Android APIs only — no root, no Shizuku, no account, no cloud.

**Status: alpha (v0.3.0-alpha).** Core engine, modes and routine builder are implemented and
unit-tested; verified on an Android 17 emulator only. Not yet tested on physical devices.

| First launch | Home (AMOLED) | Routine builder | Modes (light) |
|---|---|---|---|
| ![Setup](docs/screenshots/wizard-features-light.png) | ![Home](docs/screenshots/home-amoled.png) | ![Builder](docs/screenshots/builder-amoled.png) | ![Modes](docs/screenshots/modes-light.png) |

More in [docs/screenshots](docs/screenshots). Changes: [CHANGELOG.md](CHANGELOG.md).

## What it does

- **Modes** — named device configurations (brightness, adaptive brightness, screen timeout, media/ring/notification/alarm volume, ringer mode, Do Not Disturb), optional app launch, scheduled or trigger-based on/off, auto-off timer. A **Mode State Manager** handles priorities and conflicts, tracks which mode changed which setting, restores settings on deactivation, never overwrites a setting you changed manually, and recovers after crashes/reboots.
- **Routines** — visual **WHEN → IF → THEN → ELSE** builder: multiple triggers, AND/OR/NOT and nested condition groups, sequential actions with delays, nested if/else branches, repeats, variables and math, run-another-routine, HTTP requests/webhooks, cooldowns, priority, stop-on-failure, test run, live preview, JSON export.
- **Execution engine** independent of the UI: event-driven, per-routine execution lock, duplicate prevention, cooldowns, retries for transient failures, cancellation, loop protection, full history with condition trace and suggested fixes.
- **Discover** — 15 local templates across categories, search/filter/save, import from file or pasted JSON with a mandatory security review (triggers, every action, network requests, permissions). Imports start disabled.
- **First-launch setup** that asks only for the access your chosen features need, **permissions** overview, device **compatibility** screen, **battery & engine health** with OEM guidance, **diagnostics**, encrypted **secrets** for HTTP, local **backup/restore**, light/dark/system theme, rearrangeable dashboard, Quick Settings tile, active-mode notification with a "Turn off" action.

## Implemented vs. planned

| Area | Status |
|---|---|
| Time / date / interval triggers | Implemented (exact alarms when permitted, inexact fallback) |
| Battery level, charging, battery full, screen on/off, unlock, wired headset, Wi-Fi (incl. SSID) | Implemented (listener service, only while needed) |
| Bluetooth connect/disconnect, boot | Implemented (system broadcasts) |
| Notification trigger (app / keyword) | Implemented (notification listener; content never stored) |
| Mode-change trigger | Implemented |
| Location / geofence, sunrise/sunset, app opened (usage access), sensors | **Planned** |
| Home-screen widgets, AI routine builder, public marketplace with ratings | **Planned** |
| Shizuku | Detection only; privileged operations **not implemented** |
| Root | **Not implemented** (never calls `su`) |

## Android limitations (by design, not bugs)

- Apps cannot toggle Wi-Fi (Android 10+), Bluetooth (13+), mobile data, airplane mode, location or battery saver. The app offers the matching settings panel instead and labels these as *Restricted by Android*.
- Opening an app/link from the background is blocked by Android 10+; the app posts a tap-to-open notification instead.
- Screen/charger/battery-level/headset/Wi-Fi events are only delivered to running components, so a minimal foreground service with a silent notification runs while such triggers are enabled.
- Some OEMs (notably Xiaomi, OPPO/Realme/OnePlus, vivo) kill background apps; see Settings › Battery & engine health.
- Wi-Fi network names require location permission (Android policy).

## Supported versions

Android 10 (API 29) through Android 17 (API 37). Tested: Android 17 emulator (`sdk_gphone64_x86_64`) only.

## Build, test, install

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Details and toolchain versions: [docs/BUILD.md](docs/BUILD.md). Official builds are published on the
[GitHub Releases](https://github.com/Paradox-ultra/universal-android-modes-routines/releases) page.
Current builds are **debug-signed alpha builds**, not production-signed releases.

## Privacy & permissions

Local-first; no account, analytics or tracking. Permissions are requested only when a feature
needs them. See [docs/PRIVACY.md](docs/PRIVACY.md) and [docs/PERMISSIONS.md](docs/PERMISSIONS.md).

## Documentation

[Product requirements](docs/PRODUCT_REQUIREMENTS.md) · [Architecture](docs/ARCHITECTURE.md) · [Database schema](docs/DATABASE.md) · [Compatibility](docs/COMPATIBILITY.md) ·
[Testing](docs/TESTING.md) · [Device test plan](docs/DEVICE_TEST_PLAN.md) · [Releasing](docs/RELEASING.md) · [Review status](docs/REMEDIATION_STATUS.md) · [Troubleshooting](docs/TROUBLESHOOTING.md) · [Feature status](docs/FEATURE_STATUS.md)

## Contributing & bugs

Open an issue with your device model, Android version, and the execution entry from
Settings › History & diagnostics (enable "Developer diagnostics" to copy raw JSON).
Pull requests welcome; please run unit tests first and keep `main` buildable.

## License

Not yet selected by the project owner.
