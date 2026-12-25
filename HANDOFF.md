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

**Stable v1.2.0 is published (promoted from beta6); beta v1.2.0-beta6 remains
the current pre-release with the same code. The next round of experiments
starts from `master` again.** No blocking work.

Note on "main": the GitHub repo's default branch is `master` (there has never
been a separate `main` branch or beta branch - all work was committed to
`master`). "Merging to main" therefore means promoting the beta line to the
stable release channel, which v1.2.0 does.

| Front | State |
|---|---|
| Stable app | **v1.2.0** (versionCode 10), `com.forge.nightforgefast`, label "NightForge FAST", repo public at github.com/kingfish600/Audiobook-NightForge-FAST, releases `v1.1.0`, `v1.1.1`, `v1.2.0` (latest stable). Includes everything from beta1–beta6. Tested on the tablet; updates over v1.1.1 keep library/settings |
| Beta app | **v1.2.0-beta6** (versionCode 10), `applicationId com.forge.nightforgefast.beta`, label "NightForge FAST Beta", installs alongside stable. **Same code as stable v1.2.0** (the beta line added: pitch easing beta1; pause normalisation + system TTS beta2; live voice/speed changes beta3; read-along sync beta4; export destination fix beta5; GitHub issue #1 fixes beta6). Published as GitHub **pre-release** `v1.2.0-beta6` (`NightForge-FAST-v1.2.0-beta6.apk`); next beta will be cut from newer commits |
| Tests | **154 unit tests pass** (`:app:testDebugUnitTest`) |
| Build | stable: `gradle :app:assembleRelease`; beta: `gradle :app:assembleBeta` (outputs under `app/build/outputs/apk/{release,beta}/`) |
| Packages | stable `com.forge.nightforgefast`, beta `com.forge.nightforgefast.beta`; minSdk 29, target/compile 36 |
| Signing | Dedicated release key `tools/keys/nightforge-fast-release.jks` (password in `nightforge-fast-release-CREDENTIALS.txt` beside it); `keystore.properties` points to it and is gitignored. Both channels are signed with it |
| Devices | Tablet (Onn 100110027, Android 14, low-power): **stable v1.2.0 + beta6 installed** (beta6 on it is the original asset; reinstall the rebuilt beta6 when reconnected - only 3 import-copy strings differ), release tests done here · Phone (NX789J, Android 16): **stable v1.2.0 (user-installed, hash matches our APK) + beta6 (rebuilt)** installed; 1.2.0 end-to-end verified on Android 16 (short-book m4b, auto-save, back dialog, Settings 1.2.0); test book/files cleaned · Fold (SM-F936U1) was used earlier for the nav-bar fix. Serials are kept out of the repo. |

Good next steps are in §8.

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
data/parser      EPUB / TXT / Markdown / PDF -> ParsedBook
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
                 ProsodyShaper, PauseShaper, BookExporter (chapters + .m4b to
                 Music or chosen SAF folder), M4bExporter, ChapterBox (chpl/chap
                 atom editor, moov anywhere + offset rebasing)
playback/        PlayerController (Media3 + preview)
ui/              ForgeRoot, Library/BookDetail/Settings screens, ForgeNightActivity,
                 MiniPlayer, theme
probe/           EngineProbeActivity, TtsProbeActivity (adb-only developer probes)
tts/NightForgeTtsService  Android system TTS engine (TextToSpeechService)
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
5. Release signing uses the dedicated release key (`keystore.properties`, key
   outside the repo) - stable and beta share it. Keep the keystore + password
   backed up; without them updates cannot install over existing releases.
6. The `.m4b` Apple chapter track is optional (off by default); only Nero `chpl`
   is always embedded.
7. **Publishing**: done for v1.1.0, v1.1.1 and v1.2.0 (public repo, release APK attached; v1.2.0 is the latest stable, promoted from beta6).
   To publish the beta: create a GitHub **pre-release** for tag `v1.2.0-beta1`
   attaching `NightForge-FAST-v1.2.0-beta1.apk` (token needed; mark "pre-release").
   F-Droid can follow later - see `F-DROID.md` for the checklist and draft metadata.

8. **r/tts feedback (beta2)**: listeners reported every sentence starts with a
   rising inflection (per-sentence model reset). Implemented the suggested
   workaround: `ProsodyShaper` lowers the first 160 ms of each utterance by 1.5
   semitones (slider 0-3 in Settings, 0 = off), sliding back over 70 ms. Measured
   on the beta: -1.56 st at the speech onset, 0.00 after the ramp. If testers
   report artefacts, tune `DEFAULT_SEMITONES` / onset or replace the granular
   shifter with a better one.
9. **Pause normalisation (beta2)**: `PauseShaper` trims the model's ~0.3 s lead
   and ~0.5 s tail per sentence to a 40 ms head + punctuation-sized pause
   (400 ms sentence, 280 `;`, 260 `:`, 200 dash, 140 `,`, 120 default); toggle
   `pauseShaping` in Settings (default on). Measured: probe 4.425 s -> 4.026 s,
   lead 0.313 -> 0.040 s, tail 0.489 -> 0.360 s; system TTS probe had a 400 ms
   sentence gap. Tune constants in `PauseShaper` if testers find pacing off
   (the model's own in-sentence comma pause can be ~340 ms and is not changed).
10. **Android system TTS engine (beta2)**: `tts/NightForgeTtsService` +
    `res/xml/tts_engine.xml`; 8 voices; rate mapped 100->1.0x clamped 0.5-2.0x;
    pitch ignored. See gotcha #11 before changing it. Next steps if testers like
    it: apply `KEY_PARAM_PITCH` with the existing pitch shifter, support rates
    beyond 2x, add a "system voice enabled?" hint / shortcut to TTS settings,
    and test with real reading apps (Moon+ Reader, Speech Central, etc.).
11. **Read-along highlight (beta4)**: reported bug - highlight trailed the voice,
    appearing only after a sentence was read. Cause: the consumer added the
    sentence's playback mark AFTER `AudioTrack.write(WRITE_BLOCKING)` returned;
    a whole sentence takes seconds to be accepted by the track (buffer only
    ~0.5 s), so the ticker only saw the new mark near the sentence's end. Fixed
    by appending the mark (and logging `feed`) BEFORE the write; `writtenSamples`
    advances after. Verified on tablet: `heard chapter=1 sentence=N atSample=...`
    falls 120-250 ms after the sentence's startSample boundary (feed fromSample)
    for N=1,2,3 and chapter 2. Also: on a stale write after startAt (skip/voice
    restart) do not `break` the consumer and do not add stale `written` to the
    reset timeline (`piece.generation == generation` checks).
    Diagnostic logs in logcat tag `Realtime`: `synth ...`, `feed ... fromSample=...
    samples=...`, `heard ... atSample=...` - tablet logcat works, phone logcat does not.
12. **Live listening voice/speed changes (beta3)**: reported bug - pause,
    change voice, resume kept the old voice. Fixed: `resume()` compares the
    Book's voice/speed with the values the player was using and restarts the
    current sentence with the new settings when they differ; `startAt` syncs
    from the book; the producer re-reads per sentence; the position ticker
    also restarts the current sentence if voice/speed changes while playing
    (otherwise the channel's queued sentences delay it). `Log.i("Realtime", ...)`
    per sentence is the diagnostic for this.
12. **Export destinations (beta5)**: reported bug - *"couldn't find where the
    single file m4a is. I did try the custom selectable location."* Cause: the
    single-file `.m4b` export ignored the custom export folder and always opened
    the system save picker (which could land in Downloads or the folder root),
    while chapters went to `<chosen>/<Book Title>/`; the Settings default text
    also said `Music/AudiobookForge` while the real path was
    `Music/Audiobook NightForge/<Title>`. Fixed:
    `BookExporter.exportSingleFileToTree` writes the `.m4b` into the chosen
    folder's per-book sub-folder when a tree is set; `destinationLabel` shown
    before the buttons and in snackbars (`Exported N chapter(s) to <dest>`,
    `Single-file audiobook saved: <dest>/<file>`); button says "to chosen
    folder"; default Settings text corrected. Also re-export on the Onn tablet
    exposed `UnsupportedOperationException: Delete not supported` from
    `ContentResolver.delete` inside Documents -> `writeDocument` overwrites
    existing docs with mode `"wt"` and only falls back to delete+create. Note
    the single file is `.m4b`, not `.m4a` (chapters are `.m4a`).
    Verified on tablet: custom folder wrote `Documents/smoke-book/smoke-book.m4b`
    + 3 `.m4a` with no picker, re-export updated mtime, `chpl` has Chapter 1-3;
    default mode exported to `Music/Audiobook NightForge/smoke-book/` and `.m4b`
    opened the picker. Test exports cleaned up; folder reset to default.
13. **GitHub issue #1 ("Impressions about version 1.1.1", stable v1.1.1; beta6)**:
    five points, all addressed in beta6:
    - #5 single-file export destination: default `.m4b` now auto-writes via
      MediaStore to `Music/Audiobook Night Forge/<Title>/` next to chapters
      (no picker; custom folder still honoured); existing MediaStore row deleted
      before insert so re-export replaces instead of `(1)` copies.
    - #3 "second export error": reproduced on a one-sentence book:
      `m4b export failed: no moov candidate terminates at EOF | len=26443 |
      candidates=1 | boxes=ftyp@0:24 moov@24:945 free@969:2247 mdat@3216:64:23227`.
      Cause: MediaMuxer writes short files in fast-start layout (moov BEFORE
      mdat); our editor assumed moov was last. `ChapterBox` rewritten:
      top-level walk + structural `moov` scan fallback, `replaceRange` shifts a
      trailing tail, `patchChunkOffsets` rebases stco/co64 in all traks; pure
      `java.io`, 6 tests in `ChapterBoxTest` (both layouts, 2 tracks, broken
      mdat size, no-moov). Verified on tablet: tiny m4b 26,483 B decodes with
      ffmpeg, chpl count 1, stco inside mdat; smoke-book (moov at EOF) 364,239 B,
      3 chpl entries, decodes.
    - #1 Markdown import: `data/parser/MarkdownParser` (headings -> chapters,
      front matter/code blocks/images/URLs stripped, links keep labels, 7 tests);
      extension routing in `LibraryRepository`; picker MIME list extended.
      Caveat: on the Onn tablet `.md` files in **Download** are hidden by
      DocumentsUI/MediaStore Downloads (text/markdown not indexed there);
      `.md` in Documents shows and imports. `.txt` unaffected.
    - #2 after import the book page opens immediately (`onOpenBook` on
      ImportResult.Success); un-forged cards show "Tap to choose a voice and
      start forging".
    - #4 visible Back arrow in the top bar on book/settings routes; on a book
      page arrow and system back show "Go back to library?" dialog (forging /
      listening / saved position keep running). `BackHandler` must live inside
      `BookDetailScreen` (destination) to beat NavHost's own handler.
14. **Stable v1.2.0 (promotion of beta6)**: built with `assembleRelease`
    (R8, release key, versionCode 10 / versionName "1.2.0", label "NightForge
    FAST"); tag `v1.2.0` on the docs commit; GitHub release `v1.2.0`
    (prerelease=false, latest) with `NightForge-FAST-v1.2.0.apk`; release body =
    rewritten `RELEASE_NOTES.md` starting with the download line. Also updated
    import copy to mention Markdown (`library_empty_body`,
    `library_import_cta`, `settings_about`; en/hi/fr/es) after spotting the
    empty-library text; README Download table now Stable v1.2.0 + Beta beta6.
    Verified on tablet: installed over v1.1.1 (kept data), then end-to-end
    Markdown import -> auto-open -> forge -> `.m4b` auto-export to Music ->
    chapter export -> back dialog -> delete; `ffmpeg` decoded the `.m4b`
    (3 chpl entries); Settings shows "Audiobook NightForge 1.2.0". Test
    book/files cleaned up afterwards. Phone pending reconnect.
15. **Post-release phone update + beta6 asset rebuild (same day)**: phone was
    attached; stable on it already matched our v1.2.0 APK hash (`bfc19a3a…`,
    user had installed it), beta was beta4 -> installed beta6. Verified stable
    1.2.0 on Android 16: library preserved, import Phone-Test.txt -> auto-open
    -> forge -> short `.m4b` auto-saved to
    `Music/Audiobook Night Forge/Phone-Test/Phone-Test.m4b` (26,483 B; the
    Android 16 muxer also wrote `moov@24` before `mdat` - the ChapterBox fix
    handles it), `ffmpeg` decodes, `chpl` Part 1; back dialog shown; Settings
    shows 1.2.0. Cleaned test book/files. Noticed beta6 APK predated the
    Markdown import-copy strings added for stable 1.2.0, so rebuilt
    `assembleBeta` from the same commit (hash `af76fd81…`), installed on phone
    (empty library now says "Import an EPUB, TXT, Markdown or PDF…"), and
    replaced the v1.2.0-beta6 release asset (new digest matches) so beta6 and
    stable are truly the same build apart from package/suffix. Tablet was
    disconnected, so its beta6 still has the old copy until reinstalled.
16. **SC Kokoro review**: their app is GPL-3.0 so no code can be copied; the two
    ideas worth taking (pause policy, system TTS) were both implemented in
    beta2. Not portable/useful: OpenCL Kokoro-82M runtime (Paradee 8M is already
    faster on CPU), eSpeak G2P, Rubber Band, native pitch (Paradee has no pitch
    input).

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
9. **Paradee prepends ~290-320 ms of silence to every utterance.** Any onset-domain
   processing (like the pitch easing) must anchor at the first audible sample
   (`ProsodyShaper.speechStart`), not at index 0 - the first implementation shaped
   only silence and measured as a no-op. Don't trim that silence blindly either:
   it is what gives live listening a natural pause between sentences.
10. `adb shell am start ... --es text "long sentence"` loses the quoting; wrap
    the whole `am start` command in one extra quote (or use `\ ` escapes) so
    `am` receives the text as one argument. Symptom: probe rendered 1.0 s
    instead of 4.4 s.
11. **System TTS engine gotchas** (all three were real failures on 2026-12-24):
    - The `TTS_SERVICE` intent filter needs `<category android:name="android.intent.category.DEFAULT"/>`
      and the service must declare `android:permission="android.permission.BIND_TEXT_TO_SPEECH_ENGINE"`.
      Without the category `TextToSpeech.getEngines()` (query with MATCH_DEFAULT_ONLY)
      misses the engine; without the permission AOSP `TtsEngines` skips it. Symptom:
      probe silently binds Google TTS (473 voices) instead of ours (8).
    - `onSynthesizeText` must be **synchronous**: the callback is invalid after the
      method returns. Doing synthesis on an executor thread made `callback.start()`
      return -1 and the utterance hung forever (probe stuck on "synth start", 0-byte WAV).
      The framework already calls it on its own synthesis thread.
    - Phone logcat is unreadable for app logs on Android 16; write probe/service
      diagnostics to `Android/data/<pkg>/files/probe/*.txt` and pull them.
12. `TextToSpeech(context, listener, packageName)` in a probe: pass `packageName`
    so the same probe works for stable and `.beta`; on Android 16 it goes through
    the system TextToSpeechManager session (`dumpsys activity services <pkg>`
    shows the binding from `system`).
13. **MediaMuxer writes short files with `moov` BEFORE `mdat`.** A one-sentence
    book produced `ftyp@0:24 moov@24:945 free@969:2247 mdat@3216:64:23227`;
    normal books are `ftyp, free, mdat, moov` with moov at EOF. Never assume
    moov is last when editing MP4: locate it by top-level walk (fallback:
    signature scan + structural validation), shift the tail with
    `ChapterBox.replaceRange`, and rebase every `stco`/`co64` entry by the same
    delta when trailing data exists. Symptom of getting this wrong:
    `m4b export failed: no moov candidate terminates at EOF` on short books.
14. **Re-exporting via MediaStore duplicates unless old rows are deleted.**
    `MediaStore.Audio.Media.insert` with the same name creates `name (1).m4a`;
    `BookExporter.deleteExistingMediaRow` deletes rows matching
    `RELATIVE_PATH` (with trailing `/`) + `DISPLAY_NAME` first. `.m4b` inserts
    fine into `MediaStore.Audio.Media` with MIME `audio/mp4`.
15. **`.md` in Download is hidden by DocumentsUI on the Onn tablet.**
    `MediaStore.Files` indexes the pushed file as `text/markdown`, but
    `content://media/external/downloads` has no row for it, so the system
    picker's Download root omits it even with `*/*`; in `Documents/` it appears
    and imports. Picker `EXTRA_MIME_TYPES` cannot override this.
16. **`BackHandler` vs NavHost (navigation-compose 2.8).** A `BackHandler` placed
    in `ForgeRoot` around `NavHost` does NOT receive system back: NavHost's
    predictive-back callback wins. `nav.enableOnBackPressed(false)` did not
    change that. Registering `BackHandler` inside the destination composable
    (`BookDetailScreen`, right after entering the destination) does intercept.
17. **SAF delete is not universally supported.** The Onn tablet's Documents
    provider throws `UnsupportedOperationException: Delete not supported` for
    `ContentResolver.delete()` on app-created files in `Documents`. Export
    replacement therefore opens the existing document with mode `"wt"` first
    (`BookExporter.writeDocument`); only if that fails try delete+create. This
    also applies to re-exporting chapters, not just the `.m4b`.
    Also: quote paths with spaces inside `adb shell "ls '...'"` (quotes are lost
    when passed unquoted through adb shell args).

## 10. Version history (git log)

```
v1.2.0: stable promotion of beta6 (assembleRelease -> NightForge-FAST-v1.2.0.apk);
 Markdown import copy; release notes rewritten; README Stable v1.2.0
post-v1.2.0: phone updated (1.2.0 + beta6), beta6 APK rebuilt for copy parity and release asset replaced
v1.2.0: stable promotion of beta6 (assembleRelease -> NightForge-FAST-v1.2.0.apk);
v1.2.0-beta6: GitHub issue #1 - short-book m4b editor fix, default single-file auto-save + replace,
 Markdown import, auto-open after import + card hint, Back arrow + confirm dialog
v1.2.0-beta5: export destinations (custom folder gets .m4b too; paths shown; in-place replace on SAF)
v1.2.0-beta4: read-along highlight in sync (marks before blocking write) + stale-write hardening
v1.2.0-beta3: live listening picks up voice/speed changes on resume / mid-play
v1.2.0-beta2: pause normalisation (PauseShaper + Settings toggle) and system TTS
 engine (NightForgeTtsService, tts_engine.xml, TtsProbeActivity, manifest);
 9 new unit tests (137 total)
v1.2.0-beta1: sentence-start pitch easing (ProsodyShaper) + Settings slider +
 separate beta channel build type + 14 new unit tests (128 total)
885c71a Release v1.1.1: nav-bar inset fix notes and download link
eb2469d fix: bottom player controls were under the system navigation bar on 3-button-nav devices
...
(cb1fd40..885c71a: v1.0.0 rename, prosody pause port, 8 voices + language picker,
 v1.1.1 nav-bar fix, GitHub publishing, release prep)
```
