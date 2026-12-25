# Architecture — NightForge FAST

A map for maintainers (human or machine). Read top to bottom; each layer only
talks to the ones above it.

## The one-paragraph version

Books are imported by format parsers into `Book`/`Chapter` records. Forging is a
WorkManager job (`ConversionWorker`) that walks chapters, chunks text, turns it
into phonemes (`MisakiG2P`), synthesizes audio with Paradee (`ParadeeEngine` via
ONNX Runtime), and writes per-chapter files. Playback uses Media3. Everything is
offline: the model ships inside the APK and the app has no INTERNET permission.

## The render pipeline

```
chapter text
  -> TextOps.splitIntoChunks(maxLen = segmentChars)      sentence-aware packing;
                                                        abbreviations ("Mr.", "U.S.") do not
                                                        end a sentence, so pauses land at
                                                        real sentence ends
  -> MisakiG2P.phonemize(chunk)                            text -> misaki-style IPA
  -> PhonemeIds.sanitize + TextChunker.chunk(<= 510)       drop OOV chars, cap length
  -> PhonemeIds.encode                                   [0] + ids + [0]
  -> ParadeeEngine (OrtSession)                           24 kHz float PCM
  -> AacChapterWriter / Wav / Opus                         per-chapter .m4a/.wav/.ogg
  -> M4bExporter (optional)                                one .m4b with chapters
```

## Module map

```
di/AppContainer        composition root; owns all singletons, reached via
                       (application as ForgeApp).container (NOT CompositionLocal)
di/UiLanguage          interface language choice (SYSTEM/EN/HI/FR/ES)
di/LocaleHelper        applies it in ForgeApp/activity attachBaseContext
res/values, values-hi/fr/es   English source strings + translations (112 keys)
data/model             Book (voice name, speed), Chapter, ChapterStatus
data/parser            EpubParser / TxtParser / PdfParser -> ParsedBook(title, chapters)
                       PdfParser.sanitize() strips PDF font-map garbage BEFORE TTS
data/LibraryRepository import (content-sniffed format), persistence, delete tombstone
g2p/                   text -> Paradee phonemes, four languages:
                       Phonemizer          interface the TTS engine depends on
                       SpeechLanguage      ENGLISH (default), HINDI, FRENCH, SPANISH
                       MisakiG2P           entry point; lazy load, one shared OOV session
                       EnglishG2P          misaki pipeline (tokenize -> lookup -> fallback)
                       ParadeeG2P          hi/fr/es pipeline ported from paradee/g2p.py
                       MisakiLexicon       gold + silver + Paradee word lists
                       MjTokenizer/MjToken misaki-style tokenization
                       Numbers             number/currency/ordinal expansion (all languages)
                       OovG2P              Paradee g2p.onnx (CTC), per-language token
                       PhonemeSet          stress/feature helpers
                       G2PAssets           assets/g2p/* loading
tts/                   NightForgeTtsService Android system TTS engine (onSynthesizeText;
                                            sentence-split, streams PCM16 to the callback)
                       SpeechEngine         interface (sampleRate/load/synthesize/release)
                       ParadeeEngine        ORT session, asset copy + sha256 cache,
                                            optional `voice` input, synchronized inference;
                                            picks the G2P language from the voice
                       PhonemeIds           vocab encoding, 510-phoneme cap
                       TextChunker          word-boundary splitting
                       ParadeeVoices        the eight voices and their languages
conversion/            ConversionController StateFlow<ConversionState>
                       ConversionWorker     foreground WorkManager job; promotes its
                                            thread to URGENT_AUDIO; holds wake locks
audio/                 AacChapterWriter (MediaCodec -> .m4a/.ogg), Wav, AudioOps,
                       ProsodyShaper (sentence-start pitch easing, see below),
                       PauseShaper (trim dead air + punctuation pauses, below),
                       BookExporter (chapters/.m4b to Music or chosen folder),
                       M4bExporter (+ Nero chpl chapter atom)
playback/PlayerController  Media3 + preview player
playback/RealtimePlayerController  live listening: producer coroutine (G2P+Paradee)
                       -> Channel<Piece> -> consumer -> streaming AudioTrack;
                       skips restart the producer, position saved on the Book
                       (resumeChapter/resumeCharOffset/resumeMs). The heard
                       position comes from AudioTrack's playback head matched
                       against marks of written pieces, so the read-along
                       highlight is not ahead of the voice. Each sentence's
                       mark is appended BEFORE the blocking AudioTrack write
                       (adding it after made the ticker see a sentence only
                       once its audio was accepted, i.e. near its end, so the
                       highlight trailed by a sentence). Voice/speed are
                       re-read from the Book every sentence; resume() compares
                       them and restarts the current sentence if they changed
                       while paused, and the ticker restarts the current
                       sentence when they change during playback.
ui/                    ForgeRoot (nav), LibraryScreen, BookDetailScreen,
                       SettingsScreen, ForgeNightActivity (black overnight screen,
                       own task), MiniPlayer, theme
probe/EngineProbeActivity  adb-only developer probe (synthesis + audio pipeline)
```

## Prosody post-processing (beta experiment)

Paradee is called once per sentence (live mode) or per text chunk (forge), so
each call starts from the model's average start-of-utterance contour; listeners
on r/tts reported a rising inflection at the start of every sentence. The model
has no conditioning input, so `ProsodyShaper` applies the listener-suggested
workaround in the audio domain: an overlap-add granular pitch shift lowers the
first 160 ms of each utterance by 1.5 semitones by default (slider 0-3
semitones in Settings, 0 = off), sliding back to normal over 70 ms.

Paradee prepends ~300 ms of silence to each utterance, so the shaper anchors at
the first audible sample (`speechStart`, 10 ms pre-roll) rather than index 0.
Measured on the beta: −1.56 semitones over the speech onset, 0.00 after the
ramp. Forge passes `easeStart = false` for hard-split continuations of one
oversized sentence (`TextOps.endsSentence`); every live-listening sentence is
eased.

## Pause normalisation (beta experiment)

Paradee prepends ~0.3 s and appends ~0.5 s of silence to every utterance, so
joining sentences gave ~0.8 s gaps whatever the punctuation. `PauseShaper`
trims the lead to 40 ms and replaces the tail with a punctuation-sized pause:
`.`/`!`/`?`/`।` 400 ms, `…` 450, `;` 280, `:` 260, `—` 200, `,` 140, none 120.
The gap between two shaped pieces is `tail + next head = pauseAfterMs(text)`.
Switch in Settings (`pauseShaping`, default on). Applied in the engine after
pitch easing, so live listening, forging, previews and system TTS all share it.

## System TTS engine (`NightForgeTtsService`)

Declared in the manifest with action `android.intent.action.TTS_SERVICE`, the
`DEFAULT` category and `android.permission.BIND_TEXT_TO_SPEECH_ENGINE` (AOSP
`TtsEngines` skips engines without the permission; `TextToSpeech` queries with
`MATCH_DEFAULT_ONLY`, so the category is required too). Voices map 1:1 to
`ParadeeVoices` with US/UK/HI/FR/ES locales. `onSynthesizeText` is
**synchronous** on the framework's synthesis thread: the callback is invalid
once the method returns (an async worker gets `start() == -1`), so it splits the
text with `TextOps.sentences`, streams each sentence's shaped PCM16 to the
callback in `getMaxBufferSize()` blocks and calls `done()`. `speechRate`
100→1.0x clamped 0.5–2.0x; pitch ignored. `probe/TtsProbeActivity` exercises it
through the public `TextToSpeech` API with an explicit engine package.

## Exports (`BookExporter`, `M4bExporter`)

- **Default** (no custom folder): chapters via MediaStore into
  `Music/Audiobook NightForge/<sanitized Book Title>/`; the single-file `.m4b`
  uses the system save picker (`CreateDocument("audio/x-m4b")`), so the user
  picks its location.
- **Custom folder** (Settings → Export folder, persisted SAF tree): chapters and
  the single-file `.m4b` both go to `<tree>/<sanitized Book Title>/`
  (`001 - Chapter.m4a`…, `<Book Title>.m4b`), no picker.
- `BookExporter.destinationLabel` / `treeRootName` produce the human path shown
  on the book screen (`Chapters and the single-file .m4b go to
  Documents/smoke-book.`) and in snackbars (`Exported 3 chapter(s) to …`,
  `Single-file audiobook saved: …`); `defaultMusicFolder` is the single source
  for the real default path.
- **Replacement must not rely on `delete()`**: on some providers (Onn tablet,
  Android 14) deleting inside Documents throws `UnsupportedOperationException:
  Delete not supported`. `writeDocument` first opens an existing document with
  mode `"wt"` and only falls back to delete+create.
- `M4bExporter` builds the `.m4b` in `cacheDir` and injects the Nero `chpl`
  atom; the cache file is copied to the destination and deleted (or kept for the
  picker while the dialog is open).

## Beta channel

`beta` build type: same release/R8 config, `applicationIdSuffix ".beta"`,
`versionNameSuffix "-betaN"`, label overridden in `src/beta/res` to
"NightForge FAST Beta", signed with the release key. Coexists with stable so
testers can compare.

## Assets

```
assets/paradee/paradee_int8.onnx   Paradee-8M-v1.3, int8 (8.5 MB)
assets/paradee/config.json         phoneme vocab, sample rate, voice order
assets/g2p/lexicon.tsv             misaki US gold+silver + Paradee English words
assets/g2p/multilingual.tsv        Paradee hi/fr/es lexicons, context entries, numbers
assets/g2p/oov.json                OOV G2P model vocabularies
assets/g2p/g2p.onnx               Paradee OOV G2P (0.9 MB)
```

## Invariants worth more than the code around them

1. **Never let rendering depend on UI.** Worker failures must leave valid
   chapter files; the night screen finishing early must never stop a forge.
2. **Verify before replace** on the model file cache — a failed copy must never
   strand the user without a working engine (sidecar SHA-256).
3. **Every scripted edit ends with re-read-and-assert on disk.**
4. **Badging before ship**: `aapt dump badging` must show the intended
   versionCode/versionName.
5. **Mixed-format books** are legal but block single-file export; the UI must
   say WHY rather than hide silently.
6. **R8 rules**: keep `ai.onnxruntime.**`, `com.tom_roush.pdfbox.**`;
   `-dontwarn com.gemalto.jp2.**`.

## Releasing

1. Bump `versionCode`/`versionName` in `app/build.gradle.kts`
2. `gradle assembleRelease` (debug-keystore fallback signs it for sideloading)
3. Verify badging. Commit, tag, push.
4. APK filename carries the version; the Settings footer must match the
   installed build.
