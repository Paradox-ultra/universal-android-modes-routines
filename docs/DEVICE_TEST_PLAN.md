# Physical-device test plan

Anything without a recorded result is **Not verified**. Copy the table per device into COMPATIBILITY.md.

Record: device model, Android version, OEM build number, app version, date, tester.

Priority: Xiaomi/Redmi/POCO, OnePlus, OPPO/Realme, vivo/iQOO, Pixel, Motorola, Nothing.

Run each trigger in these states: app open · in background · removed from recents · screen off 30 min · battery saver on · battery "Unrestricted" and "Optimised" · after reboot · after app update.

| Check | Expected | Result |
|---|---|---|
| Sleep mode on, then off | Every setting returns to its earlier value | |
| Change brightness by hand while a mode is on, then turn it off | Your value stays | |
| Charger, battery level, headset, screen, unlock triggers | Routine runs once | |
| Wi-Fi by name; Bluetooth by name | Routine runs once | |
| Time trigger with and without exact alarms | On the minute / within a few minutes | |
| Notification trigger with a keyword | Runs; no content in history | |
| Routine with a 5 min wait, app removed from recents | Finishes; history shows "resumed" | |
| Same, with a reboot during the wait | Finishes or is marked Interrupted | |
| Revoke a permission in use | Alert; run fails with a fix, never "success" | |
| Quick Settings tile | Toggles the mode | |
| TalkBack, largest font | Usable | |
| Battery use over 24 h with one listener trigger | Record % | |

Mark whether a failure is an Android restriction or OEM-specific, and the setting that fixes it.
