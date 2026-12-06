# Privacy policy

Modes & Routines is local-first.

- **No account, no cloud, no analytics, no ads, no tracking SDKs.** The app has no backend.
- **Stored on the device only:** modes, routines, variables, execution history (last 500 runs),
  a snapshot of which permissions are granted, and small runtime state (last battery level, last
  Wi-Fi name, names of connected Bluetooth devices).
- **Notification content** is read only when you enable a notification trigger, is matched against
  your keyword in memory, and is never written to the database, logs or history. History records
  only the posting app's package name.
- **Location** permission is used only because Android hides the Wi-Fi network name without it.
  The app never requests a GPS position and stores no location history.
- **Network:** the app only connects to the internet when an HTTP action you created runs, and
  only to the URL you entered.
- **Secrets** for HTTP actions are encrypted with an Android Keystore key and are excluded from
  exports and backups.
- **Backups:** Android cloud backup is disabled for app data. "Export backup" writes a JSON file
  (modes and routines only) to a location you choose.
- **Imports** are treated as untrusted: before anything is saved you see every trigger, action,
  external network request and required permission. Imported routines start disabled.
- **Privileged operations:** this build never runs Shizuku, ADB or root commands.

Deleting the app deletes all its data.
