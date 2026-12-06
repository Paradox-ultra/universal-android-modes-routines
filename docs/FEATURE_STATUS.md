# Feature completion report — v0.3.0-alpha

Review items: see [REMEDIATION_STATUS.md](REMEDIATION_STATUS.md).

States: **DONE** = implemented and verified (unit tests and/or on the emulator) · **PARTIAL** =
implemented, limitations documented or not fully verified · **BLOCKED** = platform/external
constraint · **NOT STARTED**.

## Phases

| Phase | Item | State |
|---|---|---|
| 1 Foundation | Project, architecture, navigation, design system, Room DB, permission manager, capability detection | DONE |
| 2 Modes | Create/edit/delete, presets, activation/deactivation, priority & conflict handling, state restoration, crash recovery | DONE (verified on emulator incl. exact restore) |
| 3 Routines | Trigger registry, condition evaluator (AND/OR/NOT/nested), action registry, builder, sequential execution, history | DONE |
| 4 Triggers | Time/date/interval | PARTIAL — unit-tested scheduling; not observed firing on device yet |
| | Battery level / charging / full, screen, unlock, headset | PARTIAL — charger verified on emulator (incl. after reboot); others unit-tested only |
| | Wi-Fi (SSID) | PARTIAL — implemented; not tested on device |
| | Bluetooth | PARTIAL — implemented; emulator has no Bluetooth |
| | Notification | PARTIAL — implemented; not tested on device |
| | Location/geofence, app opened, sensors, sunrise/sunset | NOT STARTED |
| 5 Advanced | Shizuku | PARTIAL — detection only |
| | ADB guide | DONE (in-app guide; no ADB-dependent features yet) |
| | Root | NOT STARTED |
| 6 Premium UX | Quick Settings tile | PARTIAL — implemented, not verified on device |
| | Home-screen widgets | NOT STARTED |
| | Import/export, backup/restore | DONE (template import verified on emulator; JSON parsing unit-tested) |
| | Discover (local templates, search, categories, favourites) | DONE |
| | Public marketplace, ratings | NOT STARTED (needs backend) |
| | Diagnostics (history, condition trace, suggested fixes, raw JSON) | DONE |
| | AI routine builder | NOT STARTED |
| 7 Release | Unit tests, emulator smoke test, debug APK, SHA-256 | DONE |
| | Physical-device and OEM compatibility testing | BLOCKED — no physical device available in this session |
| | Signed release APK | BLOCKED — signing credentials owned by project owner |

## Actions

| Action | State |
|---|---|
| Brightness, timeout, media volume, ringer mode, DND | DONE (verified on emulator) |
| Adaptive brightness, ring/notification/alarm volume | PARTIAL (same code path; not individually observed) |
| Open app / URL / navigation / timer / settings panel | PARTIAL (background-launch fallback via notification; not observed on device) |
| Notification | PARTIAL |
| Activate/deactivate/toggle mode, wait, branch, repeat, variables, math, run/stop routine | DONE (unit-tested) |
| HTTP GET/POST with headers, secrets, retries | PARTIAL (unit-tested retry logic; no live request test) |

## Known limitations

See README "Android limitations" and docs/TROUBLESHOOTING.md. Additionally:
- A mode that sets brightness switches adaptive brightness off and restores it only if the mode also manages "Adaptive brightness".
- Waits survive Android stopping the app; a wait resumed more than 30 minutes late is marked Interrupted.
- Ordinary variables are stored unencrypted; mark a variable secret to encrypt it.
