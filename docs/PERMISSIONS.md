# Permissions

Nothing is requested at install. First launch offers an optional setup that explains the access needed by the
features you pick (every step can be skipped; location, Bluetooth and notification access are off by default).
Otherwise each permission is requested only when the user enables a feature that needs it (routine builder, mode editor, or permissions screen). Imports never
grant permissions.

| Permission / access | Type | Needed for | Data accessed | Revoke |
|---|---|---|---|---|
| `POST_NOTIFICATIONS` | Runtime (Android 13+) | Notify action, active-mode notification, failure alerts, listener-service notification | none | App notification settings |
| `WRITE_SETTINGS` | Special access | Brightness, adaptive brightness, screen timeout | Reads current values to restore them | Special app access › Modify system settings |
| Notification policy (`ACCESS_NOTIFICATION_POLICY`) | Special access | Do Not Disturb, silent ringer | Interruption filter | Special app access › Do Not Disturb |
| Notification listener | Special access | Notification trigger | Package + text matched in memory only; never stored | Special app access › Notification access |
| `SCHEDULE_EXACT_ALARM` | Special access (Android 12+) | Exact time triggers | none (falls back to inexact alarms) | Special app access › Alarms & reminders |
| `ACCESS_FINE_LOCATION` (+ coarse) | Runtime | Wi-Fi network-name triggers/conditions (Android only exposes SSID with location) | SSID only, no GPS | App permissions › Location |
| `ACCESS_BACKGROUND_LOCATION` | Runtime / settings page (Android 11+) | Wi-Fi name while the app is closed | SSID only | App permissions › Location |
| `BLUETOOTH_CONNECT` | Runtime (Android 12+) | Bluetooth device names in triggers/conditions | Names of connected devices | App permissions › Nearby devices |
| Battery optimisation exemption | Settings list (not the direct-request dialog) | Reliable background triggers on aggressive OEMs | none | App battery settings |

Normal permissions granted at install: `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`,
`RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `SET_ALARM`.

Not used: Accessibility Service, Usage Access, `WRITE_SECURE_SETTINGS`, `QUERY_ALL_PACKAGES`
(package visibility is limited to launcher apps via `<queries>`), SMS, call log, contacts, camera,
microphone.

## Health monitoring

- permissions screen shows live state for each permission, why it is needed, which of *your*
  automations use it, and a Grant/Manage button.
- `PermissionMonitor` stores a snapshot (`permission_states` table) and, on app start and boot,
  posts an alert listing affected routines/modes if a previously granted permission was revoked.
- Routines and modes show a "Needs permission" banner; failing actions record
  `Permission denied` with a suggested fix in history.
