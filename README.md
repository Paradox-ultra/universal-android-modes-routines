# Universal Android Modes & Routines

A local-first Android automation app inspired by Samsung Modes and Routines, built for non-Samsung Android phones.

> **Project status: Planning / initial repository scaffold.** This repository currently contains the product brief and implementation requirements. It is not yet a completed Android application, and no release APK is available at this stage.

## Vision

Bring powerful, dependable device automation to Google Pixel, Xiaomi, Redmi, POCO, OnePlus, OPPO, Realme, Vivo, iQOO, Motorola, Nothing, ASUS, Sony, Lenovo, and other Android devices.

The app should help people create reusable **Modes** (device profiles) and **Routines** (WHEN → IF → THEN → ELSE automations), while respecting Android's platform and manufacturer restrictions.

## Product pillars

- **Modes:** Sleep, College, Work, Gaming, Driving, and unlimited custom profiles.
- **Routines:** Time, location, Wi-Fi, Bluetooth, battery, app-usage, notification, device-state, and sensor triggers where supported.
- **Visual automation builder:** Multiple triggers, AND/OR/NOT conditions, nested groups, ordered actions, delays, variables, branches, and execution history.
- **Capability-aware actions:** Clearly identify features available through standard Android APIs, special permissions, Shizuku/ADB, or root.
- **Reliability:** Conflict handling, state restoration, reboot recovery, diagnostics, and battery-conscious event-driven execution.
- **Privacy:** Local-first data, no mandatory account, no unnecessary data collection, and safe routine import/export.

## Planned technology

- Kotlin
- Jetpack Compose + Material 3
- Room and DataStore
- Kotlin Coroutines and Flow
- WorkManager / AlarmManager where appropriate
- Native Android APIs and services
- Optional Shizuku / ADB / root integration

## Android compatibility

The initial target is Android 10 and newer. Actual support will vary by Android release, permissions, hardware, and OEM customizations. The app must never pretend that an operation succeeded when Android blocks it. Unsupported actions should be marked clearly and given a legitimate fallback, such as opening the relevant system settings page.

## Repository structure (planned)

```text
app/
core/
  automation/
  database/
  device/
  permissions/
  common/
feature/
  home/
  modes/
  routines/
  discover/
  settings/
integrations/
  standard/
  shizuku/
  root/
background/
testing/
docs/
```

## Build and release

The Android Studio project, Gradle wrapper, source code, tests, and build instructions will be added as implementation progresses.

A distributable APK must only be labelled **ready** after:
1. A clean release build succeeds.
2. The APK installs and launches on supported test devices.
3. Core modes and routines are tested against real Android APIs.
4. Permissions, OEM limitations, and known issues are documented.
5. The APK artifact is attached to a GitHub Release.

No signing secrets, keystores, passwords, or API tokens should be committed to this repository.

## Development workflow

1. Read [the product requirements](docs/PRODUCT_REQUIREMENTS.md).
2. Review Android platform restrictions before implementing each action.
3. Build in small, testable phases: foundation → modes → routine engine → triggers/actions → advanced integrations → release.
4. Keep the `main` branch buildable.
5. Use pull requests for larger changes and include tests.
6. Update the compatibility matrix and known limitations as device testing expands.

## Current deliverables

- [Product requirements and implementation brief](docs/PRODUCT_REQUIREMENTS.md)

## License

No license has been selected yet. Until a license is added, standard copyright restrictions apply; public visibility does not automatically grant permission to reuse the code.
