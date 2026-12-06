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
- **Network protections:** requests to the phone itself, cloud-metadata and other reserved addresses are blocked; your local network is reachable only for actions where you allow it. Redirects are re-checked. Remaining risk: a malicious DNS server that changes its answer between the check and the connection.
- **Network:** the app only connects to the internet when an HTTP action you created runs, and
  only to the URL you entered.
- **Secrets** and secret variables are encrypted with an Android Keystore key, masked in history and
  excluded from exports and backups. Secrets are sent only over https. Ordinary variables are not
  encrypted. If the key is lost, secrets must be entered again.
- **Plain http** is permitted for requests you create (many home devices need it), never with secrets.
- **Backups:** Android cloud backup is disabled for app data. "Export backup" writes a JSON file
  (modes and routines only) to a location you choose.
- **Imports** are treated as untrusted: before anything is saved you see every trigger, action,
  external network request and required permission. Imported routines start disabled.
- **Privileged operations:** this build never runs Shizuku, ADB or root commands.

Deleting the app deletes all its data.
