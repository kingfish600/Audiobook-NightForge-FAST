# NIGHTFORGE FAST — HANDOFF (durable resume file)

> Purpose: any model or session can read this one file and resume cold.
> The person you're working with is **not a programmer** — give exact copy-paste
> steps, verify before claiming success, and never promise untested results.
> Last updated: **2026-12-22**, at v1.0.0.

---

## 1. What this is

**Audiobook NightForge FAST** — an offline Android app that turns EPUB/TXT/PDF
ebooks into per-chapter audiobooks using a single tiny on-device TTS model:

- **Paradee-8M-v1.3** (8M parameters, 8.5 MB int8 ONNX, distilled from
  Kokoro-82M), 24 kHz, **8 voices** across English, Hindi, French, Spanish.
- Text → phonemes via a **pure-Kotlin G2P** (misaki-compatible English; a port
  of Paradee's G2P for Hindi/French/Spanish), with a 0.9 MB neural OOV G2P.
- **No sherpa-onnx, no espeak, no INTERNET permission.** Everything ships in
  the APK.

It is a spin-off of Audiobook NightForge (sherpa-onnx + Kokoro), not a fork of
its UI flow: same screen/worker shape, new engine.

## 2. Where things live

| What | Path |
|---|---|
| **This project (git repo, the one to keep working in)** | `/home/kingfish600/workspace/projects/Audiobook-NightForge-FAST` |
| Original NightForge HQ (has the prosody fixes; branch `alpha/sherpa-1.13.8`) | `/home/kingfish600/workspace/audiobook-forge` |
| Original NightForge machine room (GitHub origin) | `/home/kingfish600/workspace/projects/Audiobook-NightForge` |
| JDK 17 | `/home/kingfish600/workspace/tools/jdk-17.0.20.1+1` |
| Android SDK (platform 36, build-tools 36) | `/home/kingfish600/workspace/android-sdk` |
| Gradle 8.7 | `/home/kingfish600/workspace/tools/gradle-8.7/bin/gradle` |
| Shared Gradle home | `/home/kingfish600/workspace/tools/gradle-home` |
| adb | `/home/kingfish600/workspace/tools/sdk/platform-tools/adb` |
| Test book (smoke) | `samples/smoke-book.txt` |
| License / notices | `LICENSE` (Apache-2.0), `NOTICE`, `THIRD_PARTY_NOTICES.md`, `licenses/APACHE-2.0.txt` |
| F-Droid readiness + draft metadata | `F-DROID.md` |

## 3. Current state ← START HERE

**v1.0.0 (versionCode 2), release APK built, installed on the NX789J phone.**
Tablet had the same build earlier; it was disconnected at handoff time.

| Front | State |
|---|---|
| App | v1.1.0 (versionCode 3), live listening included. **114 unit tests pass.** |
| Build | `gradle :app:assembleRelease` → `app/build/outputs/apk/release/app-release.apk` (~57 MB) |
| Package | `com.forge.nightforgefast`, minSdk 29, target/compile 36 |
| Signing | Falls back to the shared debug keystore (`ANDROID_USER_HOME/debug.keystore`) when no `keystore.properties`; fine for sideloading, NOT for a store |
| Devices | Phone (NX789J, Android 16, Snapdragon 8 Elite) · Tablet (Onn 100110027, Android 14, low-power). Device serials are kept out of the repo; ask the owner if you need them. |

Nothing is blocking. Good next steps are in §8.

## 4. Build, install, test (exact commands)

```bash
cd /home/kingfish600/workspace/projects/Audiobook-NightForge-FAST
export JAVA_HOME=/home/kingfish600/workspace/tools/jdk-17.0.20.1+1
export ANDROID_HOME=/home/kingfish600/workspace/android-sdk
export ANDROID_USER_HOME=/home/kingfish600/workspace/tools/gradle-home/android-user
export GRADLE_USER_HOME=/home/kingfish600/workspace/tools/gradle-home
G=/home/kingfish600/workspace/tools/gradle-8.7/bin/gradle
ADB=/home/kingfish600/workspace/tools/sdk/platform-tools/adb

# tests
$G :app:testDebugUnitTest --no-daemon

# release APK (debug APK: :app:assembleDebug)
$G :app:assembleRelease --no-daemon

# install on the connected device (serial from `$ADB devices`)
$ADB -s <serial> install -r app/build/outputs/apk/release/app-release.apk
$ADB -s <serial> shell am start -n com.forge.nightforgefast/.MainActivity
```

**One Gradle run at a time** — `app/build/` and the shared Gradle home are not
concurrency-safe.

### Device-side engine probe (no UI automation needed)

```bash
$ADB -s <serial> shell am start -n com.forge.nightforgefast/.probe.EngineProbeActivity \
  --es lang fr --ei voice 6 --ei threads 2 --ei repeat 5
```

`lang` is `en|hi|fr|es`, `voice` 0–7, `mode wav|aac`. Results appear on screen
and in `EngineProbe` logcat (logcat was unreadable on the Android 16 phone at
handoff; read the on-screen text with `uiautomator dump` instead). Output files:
`Android/data/com.forge.nightforgefast/files/probe/`.

### UI testing with adb

`uiautomator dump /sdcard/ui.xml` → `adb pull` → parse `text=`/`content-desc=`
and `bounds=`, then `adb shell input tap X Y`. Do not poke the UI during a heavy
render (ANR risk).

## 5. Architecture in one page

```
data/parser      EPUB / TXT / PDF -> ParsedBook
data/            Book(voice name, speed) + Chapter; LibraryRepository
g2p/             Phonemizer; SpeechLanguage; MisakiG2P (entry, lazy);
                 EnglishG2P (misaki); ParadeeG2P (hi/fr/es); lexicon;
                 Numbers; OovG2P (g2p.onnx CTC); G2PAssets
tts/             SpeechEngine; ParadeeEngine (ORT session, asset copy + sha256,
                 optional `voice` input, picks G2P language from the voice);
                 PhonemeIds; TextChunker; ParadeeVoices (8 voices)
conversion/      ConversionController (StateFlow); ConversionWorker (foreground
                 WorkManager, URGENT_AUDIO priority, wake locks)
audio/           AacChapterWriter (MediaCodec -> .m4a/.ogg), Wav, AudioOps,
                 BookExporter, M4bExporter + Nero chpl injection
playback/        PlayerController (Media3 + preview)
ui/              ForgeRoot, Library/BookDetail/Settings screens, ForgeNightActivity,
                 MiniPlayer, theme
probe/           EngineProbeActivity (adb-only developer probe)
di/              AppContainer (hand-rolled), AppSettings
```

Render pipeline:

```
chapter text
 -> TextOps.splitIntoChunks (sentence-aware, abbreviation-aware; 280 chars default)
 -> MisakiG2P.phonemize(chunk, language)
 -> PhonemeIds.sanitize + TextChunker.chunk (<= 510 phonemes)
 -> ParadeeEngine (ONNX) -> 24 kHz float PCM
 -> AacChapterWriter -> per-chapter .m4a ; M4bExporter -> one .m4b with chapters
```

Assets:

```
assets/paradee/paradee_int8.onnx   Paradee v1.3 int8  sha256 f68ed87562d04069...
assets/paradee/config.json         vocab, sample rate, voice order
assets/g2p/lexicon.tsv            misaki US gold+silver + Paradee English words
assets/g2p/multilingual.tsv       Paradee hi/fr/es lexicons, contexts, numbers
assets/g2p/oov.json               OOV model vocabularies
assets/g2p/g2p.onnx               Paradee OOV G2P
```

## 6. Model and G2P facts that are easy to get wrong

- Model source: <https://huggingface.co/sahilmahendrakar/Paradee-8M-v1.3>
  (`onnx/paradee_int8.onnx`, `config.json`). Apache-2.0.
- ONNX I/O: `input_ids` int64 `[1,T]` (T ≤ 512), `speed` float `[1]`,
  `voice` int64 `[1]` (optional in code); output `waveform` float `[1,samples]` @ 24 kHz.
- Voice order = `voices` in config.json =
  `af_heart, bf_isabella, am_puck, bm_fable, hf_alpha, hm_omega, ff_siwis, em_alex`.
  The app exposes all 8; English is the default.
- The graph draws its own random noise: output differs slightly run to run.
- English G2P is misaki-compatible (validation: 99.58 % exact in-lexicon).
- hi/fr/es G2P is Paradee's own pipeline (validation: 100 % exact on the
  test corpora). The OOV model is the same ONNX for all languages; the
  language token (`<en-us>`, `<hi>`, `<fr>`, `<es>`) selects behaviour.
- Regenerating G2P assets: `scripts/g2p/build_assets.py` (needs
  `/tmp/g2pvenv` with misaki, onnxruntime, numpy, and `/tmp/paradee` clone;
  re-create them if `/tmp` was cleared). See `scripts/g2p/README.md`.

## 7. Verification evidence

Unit tests: **107 passing** (`:app:testDebugUnitTest`), covering parsers, text
ops, sentence splitting, phoneme encoding, chunking, numbers, stress,
tokenizer, lexicon, multilingual G2P, CTC decoding.

Device tests (both real devices):

| Test | Result |
|---|---|
| Render a TXT book end-to-end | 3 chapters → AAC, played in-app |
| Render 47.9 KB book (12 parts, 46 min audio) on phone | completed, RTF ≈ 0.05 on screen |
| Export 12-chapter `.m4b` | pulled and parsed: 12 chpl entries at correct offsets |
| All 4 languages synthesize | OK (probe, voices 0/4/6/7) |
| Language picker switches voice list | OK on tablet |
| Release (R8) build runs | OK (probe on tablet/phone) |

Speed (warm RTF, lower is better):

| Device | Threads | RTF | × realtime |
|---|---|---|---|
| Tablet | 1 | 0.111 | 9.0× |
| Tablet | **2** | **0.073** | **13.6×** |
| Tablet | 4 | 0.081 | 12.4× |
| Phone | **2** | **0.017** | **59×** |
| Phone | 4 | 0.018 | 57× |

Two threads is the sweet spot on both; the default setting is 2.

## 8. Known limits / open questions / next steps

1. **UK English voices use the US lexicon** (`bf_isabella`, `bm_fable`). Adding
   misaki's GB gold/silver and a British flag in the G2P would fix it.
2. **Interface localization**: done for English, Hindi, French and Spanish
   (`res/values-hi/fr/es`, language picker in Settings, applied via
   `LocaleHelper` in `attachBaseContext`). Adding another language = one
   `values-XX/strings.xml` with the 120 keys; missing keys fall back to English.
3. **Changing voice after a render does not re-render existing chapters** (the
   worker skips DONE chapters). A "re-forge with new voice" action would help.
4. No instrumentation tests; `EngineProbeActivity` is the device test harness.
5. Release signing is the debug-keystore fallback. A real keystore is needed
   before any store distribution.
6. The `.m4b` Apple chapter track is optional (off by default); only Nero `chpl`
   is always embedded.
7. **Publishing**: the project is Apache-2.0 and free. A GitHub release still needs
   (a) a dedicated release keystore (the current APK is debug-signed), (b) the repo
   pushed to GitHub with a `v1.0.0` tag. F-Droid can follow later - see
   `F-DROID.md` for the checklist and draft metadata.

## 9. Gotchas that already cost time

1. **AGP decompresses `.gz` assets** during merge. A `lexicon.tsv.gz` becomes
   `lexicon.tsv` in the APK. Ship plain files (the APK zip compresses them).
2. **StateFlow suppresses equal lists.** `repository.save()` does
   `_books.value = _books.value.toList()` which is `equals` → no recomposition.
   Mutable `Book` fields therefore do not update the UI by themselves; screens
   keep local Compose state (voice chips, speed slider) and write through.
3. **ORT CPU arena grows per input shape and never returns memory.** The engine
   disables it (`setCPUArenaAllocator(false)`): flat ~132 MB, ~15–20 % slower.
4. **Nero `chpl` format**: version+flags(4), reserved(4), count(1), then per
   chapter `start int64` (100 ns) + titleLen(1) + title. The original code wrote
   start+end as two int32, which broke chapter readers and the media scanner.
5. **Only one USB device is visible at a time** in this sandbox. Check
   `adb devices` before targeting; serials are in §3.
6. Phone logcat was unreadable on Android 16 at handoff; use the on-screen probe
   text via `uiautomator dump`.
7. Don't run Gradle concurrently with another Gradle run.
8. Keep `ai.onnxruntime.**` in the R8 keep rules (see `app/proguard-rules.pro`).

## 10. Version history (git log)

```
cb1fd40 v1.0.0: drop the Alpha label, rename project to Audiobook NightForge FAST
aae3ab1 Port NightForge's prosody fixes: pauses at sentence ends, not inside names
328c257 All 8 Paradee voices: Hindi/French/Spanish G2P and a language picker
d41d53d Measure on the NX789J phone: 59x realtime at 2 threads; 12-chapter m4b verified
d22369a FAST Alpha: Paradee-8M-v1.3 engine, misaki-compatible Kotlin G2P, four English voices
cab00ac Scaffold FAST Alpha from NightForge, drop sherpa
```
