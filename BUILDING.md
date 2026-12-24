# Building NightForge FAST

Android app (Kotlin + Compose). Requirements: **JDK 17** and the **Android SDK**
(platform 36, build-tools 36).

## Build

```bash
# debug APK
./gradlew :app:assembleDebug

# unit tests
./gradlew :app:testDebugUnitTest

# release APK (R8-minified)
./gradlew :app:assembleRelease

# beta / test-channel APK: same release build, appId com.forge.nightforgefast.beta,
# app name "NightForge FAST Beta", versionName <version>-betaN.
# Installs alongside the stable app; committed/signed with the release key.
./gradlew :app:assembleBeta
```

Outputs land in `app/build/outputs/apk/` (`release/`, `beta/`, `debug/`).

If `gradlew` is not executable in your checkout: `chmod +x gradlew`.

## Release signing

Release builds are signed from `keystore.properties` in the project root (never
committed):

```properties
storeFile=/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Without that file the build falls back to the machine's debug keystore, which is
fine for sideloading but **not** for publishing updates (the key must stay the
same across releases). One Gradle run at a time: `app/build/` and the Gradle
home are not concurrency-safe.

## Install on a device

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -n com.forge.nightforgefast/.MainActivity
```

The app targets arm64 devices on Android 10+ (minSdk 29).

## Layout

```
app/src/main/java/com/forge/nightforgefast/
  audio/        AAC/Opus/WAV writers, .m4b exporter, resampling
  conversion/   WorkManager worker + UI state controller
  data/         library repository, book model, EPUB/TXT/PDF parsers
  di/           hand-rolled container + settings
  g2p/          text -> misaki-style phonemes (Kotlin port + lexicon assets)
  playback/     Media3 player + live listening (RealtimePlayerController)
  tts/          Paradee ONNX engine (ONNX Runtime Android)
  ui/           Compose screens, language picker, night-forge screen, mini player
  probe/        adb-only developer probe
app/src/main/assets/
  paradee/      Paradee-8M-v1.3 int8 ONNX graph + phoneme vocab
  g2p/          English/Hindi/French/Spanish lexicon data + OOV G2P model
```
