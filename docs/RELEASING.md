# Releasing

| Build | Command | Signing | Use |
|---|---|---|---|
| debug | `assembleDebug` | debug key | Development |
| qa | `assembleQa` | debug key, minified like release | Testing R8 output, alpha downloads |
| release | `assembleRelease` | owner's key, unsigned without it | Production |

## Signing key (project owner)

1. `keytool -genkeypair -keystore release.jks -alias release -keyalg RSA -keysize 4096 -validity 10000`
2. Back the file and passwords up in two places. **If the key is lost, installed apps can never be updated.**
3. Local: create `keystore.properties` (git-ignored) with `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.
   CI: set secrets `RELEASE_KEYSTORE_BASE64`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`, then run the "Signed release build" workflow.

Debug-signed alphas cannot be updated to a production-signed build: export a backup and reinstall.

## Checklist

Unit tests, lint, instrumentation tests · install over the previous version, data kept · smoke test the minified build · bump `versionCode` · publish APK, SHA-256 and notes.
