# Building

## Toolchain (as used for v0.2.0-alpha)

| Item | Version |
|---|---|
| Gradle (wrapper) | 9.6.0 |
| Android Gradle Plugin | 9.5.3 (built-in Kotlin support) |
| Kotlin (Compose / serialization plugins) | 2.4.21 |
| KSP | 2.3.15 |
| JDK running Gradle | 17+ (verified with JDK 25 from Android Studio and JDK 21 in CI) |
| compileSdk | 37 (Android 17) |
| targetSdk | 35 |
| minSdk | 29 (Android 10) |
| Compose BOM | 2026.09.00 (later BOMs require compileSdk 37.1) |
| Room | 2.8.5 |
| Application ID | `app.paradox.modesroutines` (stable) |

## Commands

```bash
./gradlew testDebugUnitTest   # JVM unit tests (engine, mode state manager, conditions, import)
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./gradlew lintDebug
```

On Windows use `gradlew.bat`. Create `local.properties` with `sdk.dir=…` or set `ANDROID_HOME`.

## Release builds

`./gradlew assembleRelease` produces an **unsigned** APK unless a key is configured (see [RELEASING.md](RELEASING.md)). Signing credentials are owned by the
project maintainer and must be supplied outside the repository (Android Studio signing config,
or CI secrets). Never commit a keystore or passwords.

## Install

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or copy the APK to the phone and allow "Install unknown apps" for your file manager/browser.
