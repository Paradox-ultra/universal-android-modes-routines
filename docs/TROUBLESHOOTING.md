# Troubleshooting

Open **Settings › History & diagnostics** first: every run lists the trigger, each condition
(✓/✗), each action's result and a suggested fix.

| Symptom | Cause | Fix |
|---|---|---|
| "Permission denied: Modify system settings" | Brightness/timeout need special access | Permission Center › Modify system settings › Grant |
| DND / silent ringer fails | Do Not Disturb access missing | Permission Center › Do Not Disturb access |
| Ring volume "did not change" | Android blocks ring volume while DND is on | Turn DND off first or grant DND access |
| Time routine ran late | Exact alarms not allowed, or Doze | Grant "Alarms & reminders"; set battery to Unrestricted |
| Nothing runs after the app is swiped away (Xiaomi, OPPO, vivo, OnePlus, Realme…) | OEM kills background apps | Settings › Battery & engine health shows device-specific steps: Autostart, "No restrictions" battery, lock in recents |
| Wi-Fi trigger fires but network name is empty | Android hides SSID without location | Grant Location, and "Allow all the time" for background use; keep Location turned on |
| Bluetooth trigger has no device name | Nearby devices permission missing (Android 12+) | Grant Nearby devices |
| "Open app" shows a notification instead | Android forbids starting screens from the background | Tap the notification; this is a platform limit |
| Silent "Watching N triggers" notification | Required by Android for screen/charger/battery/headset/Wi-Fi triggers | Disable those triggers to remove it; you can minimise the channel in notification settings |
| Mode didn't restore a setting | You changed it manually while the mode was on (by design), or another active mode owns it | See the mode's history entry ("changed manually, left as is" / "now from …") |
| Imported routine won't save | It references a mode/routine that doesn't exist here | Edit the highlighted actions and pick local ones |
