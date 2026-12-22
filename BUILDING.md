# Building NightForge FAST

Android app (Kotlin + Compose). Requirements: JDK 17, Android SDK platform 36 + build-tools 36.

## This machine

```bash
export JAVA_HOME=/home/kingfish600/workspace/tools/jdk-17.0.20.1+1
export ANDROID_HOME=/home/kingfish600/workspace/android-sdk
export ANDROID_USER_HOME=/home/kingfish600/workspace/tools/gradle-home/android-user
export GRADLE_USER_HOME=/home/kingfish600/workspace/tools/gradle-home
G=/home/kingfish600/workspace/tools/gradle-8.7/bin/gradle

# debug APK
$G :app:assembleDebug --no-daemon

# unit tests
$G :app:testDebugUnitTest --no-daemon

# release (R8, signed with the debug keystore when no keystore.properties exists)
$G :app:assembleRelease --no-daemon
```

Outputs land in `app/build/outputs/apk/`.

Only one Gradle run at a time: `app/build/` and the shared Gradle home are not
concurrency-safe.

## Install on the test tablet

```bash
ADB=/home/kingfish600/workspace/tools/sdk/platform-tools/adb
$ADB -s 002723161013352 install -r app/build/outputs/apk/debug/app-debug.apk
$ADB -s 002723161013352 shell am start -n com.forge.nightforgefast/.MainActivity
```

The tablet is an Onn 100110027 (Android 14, arm64-v8a, 2000x1200). If the screen
locks, the PIN is `1111`. Keep it awake during long renders:

```bash
$ADB -s 002723161013352 shell svc power stayon true
```

## Layout

```
app/src/main/java/com/forge/nightforgefast/
  audio/        AAC/Opus/WAV writers, .m4b exporter, resampling
  conversion/   WorkManager worker + UI state controller
  data/         library repository, book model, EPUB/TXT/PDF parsers
  di/           hand-rolled container + settings
  g2p/          text -> misaki-style phonemes (Kotlin port + lexicon assets)
  playback/     Media3 player controller
  tts/          Paradee ONNX engine (ONNX Runtime Android)
  ui/           Compose screens, night-forge screen, mini player
app/src/main/assets/
  paradee/      Paradee-8M-v1.1 int8 ONNX graph + phoneme vocab
  g2p/          English lexicon + OOV G2P model
```
