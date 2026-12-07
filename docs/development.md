# Development & Releasing

Build, test, debug, and release guide for Midtrack. For component design, see
[architecture.md](architecture.md).

## App Identity

| Item | Value |
| --- | --- |
| Application ID / Namespace | `com.xaepudin.midtrack` |
| Min / Target / Compile SDK | 26 (Android 8.0) / 36 (Android 16) / 36 |
| Language & UI | Kotlin 2.0, Material 3 Views + ViewBinding, Coroutines `StateFlow` |
| Locales | English-only (`localeFilters += listOf("en")`) |
| License | GPL-3.0 |

## Requirements

- **JDK 17+** (CI and releases use **JDK 21**)
- **Android SDK Platform 36** and Build-Tools 35+
- `local.properties` pointing `sdk.dir` to your Android SDK

On macOS with Homebrew OpenJDK 21:

```bash
export JAVA_HOME=/opt/homebrew/opt/openjdk@21
```

## Build & Test

```bash
./gradlew testDebugUnitTest   # Pure Kotlin JVM tests (domain/)
./gradlew lintDebug           # Android lint (abortOnError = true)
./gradlew assembleDebug       # Debug APK  -> app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease     # R8 APK     -> app/build/outputs/apk/release/app-release.apk
./gradlew bundleRelease       # Play AAB   -> app/build/outputs/bundle/release/app-release.aab
```

## Install & Debug via ADB

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk

# Grant permissions (optional dev shortcuts)
adb shell pm grant com.xaepudin.midtrack android.permission.POST_NOTIFICATIONS
adb shell cmd notification allow_listener \
  com.xaepudin.midtrack/com.xaepudin.midtrack.MidtrackService

adb shell am start -n com.xaepudin.midtrack/.MainActivity
```

Watch runtime logs and inspect media sessions:

```bash
adb logcat -s Midtrack
adb shell dumpsys media_session | grep -E "state=PlaybackState|description="
adb shell dumpsys activity services com.xaepudin.midtrack
```

> **Note:** Upgrading over a release-signed install requires installing the
> signed `app-release.apk` (or uninstalling first) because debug and release
> signatures differ.

## Code Conventions

- Keep `domain/` free of Android imports so all seek math, guardrails, position
  extrapolation, and scope rules remain fast JVM unit tests.
- Keep manifest entry points (`MainActivity`, `SetupActivity`,
  `MidtrackService`, `MidtrackActionReceiver`, `SeekTileService`) in the root
  package `com.xaepudin.midtrack` so app updates preserve granted Notification
  Access, launcher shortcuts, and Quick Settings tiles.
- Keep `app/src/main/res/mipmap-anydpi-v26/` qualified (do not move adaptive
  icons into unqualified `mipmap/`).
- Every skipped track should emit both a `Log.d("Midtrack", ...)` line and an
  in-memory `JumpEvent` so users can diagnose behavior from the Activity Log.

---

## Releasing

### Versioning
Bump `versionCode` and `versionName` in `app/build.gradle.kts`, update
`CHANGELOG.md`, commit, and push a matching `v*` tag:

```bash
git tag v2.0.0
git push origin main
git push origin v2.0.0
```

### Signing Key
Releases are signed with an external keystore (never committed):

- Local path: `~/.android/keystores/midtrack-release.keystore` (`alias: midtrack`)
- Expected SHA-256 fingerprint:
  ```text
  FF:A3:23:4E:9F:36:72:A0:3E:D6:F6:61:F8:ED:AB:43:CA:91:FC:02:7E:09:A9:55:B6:28:BE:D9:A2:54:3E:F8
  ```

For local signed builds, create a gitignored `keystore.properties` in the repo root:

```properties
storeFile=/absolute/path/to/midtrack-release.keystore
storePassword=...
keyAlias=midtrack
keyPassword=...
```

Verify the built APK signature before publishing:

```bash
$ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-release.apk
```

Without `keystore.properties`, `assembleRelease` produces an unsigned APK rather
than falling back to the debug key.

### GitHub Actions
- **CI (`.github/workflows/ci.yml`)**: runs `testDebugUnitTest`, `lintDebug`,
  and `assembleDebug` on pushes and PRs.
- **Release (`.github/workflows/release.yml`)**: triggers on `v*` tags (requires
  repo secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`,
  `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`), verifies the signature, and
  publishes signed APK, AAB, SHA-256 checksums, and R8 `mapping.txt`.
