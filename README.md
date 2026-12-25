# Audiobook NightForge FAST

Convert EPUB/TXT/Markdown/PDF ebooks into audiobooks **fully offline, on your Android device** —
no server, no cloud, no account. FAST is a spin-off of
[Audiobook NightForge](https://github.com/kingfish600/Audiobook-NightForge) that swaps
sherpa-onnx for a single tiny model: **Paradee-8M-v1.3**, an 8M-parameter TTS distilled
from Kokoro-82M.

- **Fast.** The int8 ONNX graph is 8.5 MB and runs ~60× faster than real time on one CPU
  thread (desktop reference). Measured on the low-power Onn test tablet: **13.6× realtime**
  at 2 threads (RTF 0.073), so a 10-hour audiobook is under an hour of rendering.
- **Small.** One bundled model, eight voices in four languages, no downloads, no model manager.
- **Offline by construction.** The app has no `INTERNET` permission at all.
- **Four interface languages** besides the reading voices: English, हिन्दी, Français,
  Español (`values-hi/fr/es`), switchable in Settings and followed by TalkBack.

## Download

| Build | APK | What it is |
|---|---|---|
| **Stable v1.2.0** | [NightForge-FAST-v1.2.0.apk](https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/download/v1.2.0/NightForge-FAST-v1.2.0.apk) | **Current stable release** — rolls up beta1–beta6 (pitch easing, natural pauses, system TTS, live-listening + read-along fixes, export fixes, Markdown, Back button) |
| **Beta v1.2.0-beta6** | [NightForge-FAST-v1.2.0-beta6.apk](https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/download/v1.2.0-beta6/NightForge-FAST-v1.2.0-beta6.apk) | Pre-release test build — same code as v1.2.0, separate beta package for testers |

Sideload on arm64 Android 10+. Nothing is downloaded at runtime - the app has no
internet permission at all. On GitHub each release also keeps its APK under
**Assets** at the bottom of the release page; the links above go straight to the
file.

**v1.2.0** is the current stable release; detailed notes are in
[RELEASE_NOTES.md](RELEASE_NOTES.md). `v1.2.0-beta6` is the same code in the beta
package.

**Beta channel:** future test builds are published as pre-releases. They install
**alongside** the stable app as "NightForge FAST Beta"
(`com.forge.nightforgefast.beta`) so testers can compare both - and can be
removed without touching the stable app or its library.

## How it works

1. **Import** an EPUB, TXT, Markdown (`.md`/`.markdown`) or PDF (system file
   picker; PDFs must be born-digital text). The new book opens straight away so
   you can pick a voice and start forging.
2. Pick a **language** (English is the default), one of its **voices**, and a **speed**.
3. Hit **Render**. A WorkManager job walks the book chapter by chapter:
   - text → sentences → chunks,
   - chunks → **phonemes** with the Kotlin misaki-compatible G2P
     (English lexicon + a 0.9 MB OOV neural G2P for unknown words),
   - phonemes → **Paradee** ONNX inference (24 kHz float PCM),
   - PCM → AAC-LC (or Opus/WAV) via `MediaCodec`, muxed per chapter.
4. Play chapters in-app (Media3), export them as `.m4a` files, or remux the whole
   book into one `.m4b`. Chapters and the single-file `.m4b` both go to
   `Music/Audiobook NightForge/<Book Title>/` automatically, or to the folder
   you choose in Settings → Export folder (in a sub-folder per book). No "save
   to" dialog; re-exporting replaces the earlier file; the book screen states
   the destination and every export confirms the exact path.
5. Or **listen live** without forging: the book is synthesized sentence by sentence
   while it plays, with skip controls and a saved position per book that survives
   app restarts.
6. **Sentence-start pitch easing**: the model is called per sentence, so
   every sentence restarts with a small rising inflection; the first 160 ms of
   each sentence can be lowered by 0-3 semitones (default 1.5) and slide back to
   normal pitch. Adjustable in Settings, 0 turns it off.
7. **Natural pauses**: the model leaves ~0.3 s lead-in and ~0.5 s tail
   around every sentence; that dead air is trimmed to a 40 ms head and replaced
   with a punctuation-sized pause (400 ms at a full stop, less at `; : — ,`).
   Toggle in Settings.
8. **System TTS engine**: enable this app under Android Settings →
   Text-to-speech output and other reading apps can use its 8 voices too; each
   sentence gets the same pauses and pitch easing, at the system's speech rate
   (0.5-2x). Pitch requests are not applied yet.
9. **Exports you can find**: default and chosen-folder exports both
   place the single-file `.m4b` next to the chapters; destination shown before
   export and confirmed with full path after; re-exporting replaces the old file
   (in place for a chosen folder, existing MediaStore row in the Music library);
   short books export fine (moov-before-mdat MP4s handled).
10. **Markdown + smoother import & navigation**: import `.md`/`.markdown`
    with formatting stripped (headings become chapters; code blocks, images and
    URLs skipped — on some ROMs keep `.md` out of Download, where the system
    picker hides it); imported books open straight away and un-forged cards
    show a hint; visible **Back** arrow with a "Go back to library?"
    confirmation on book pages.

## What replaced sherpa

| NightForge | FAST |
|---|---|
| sherpa-onnx JNI (vendored `.so`) | ONNX Runtime Android + Kotlin engine (`tts/`) |
| Kokoro-82M multi-lang bundle, downloadable catalog | Paradee-8M-v1.3 int8, bundled in the APK |
| espeak-ng front end inside sherpa | pure-Kotlin misaki-compatible G2P (`g2p/`) |
| 53 voices via `voices.bin` | 8 voices (English, Hindi, French, Spanish) via the model's `voice` input |

## Building

See [BUILDING.md](BUILDING.md). Short version:

```bash
gradle :app:assembleDebug     # needs JDK 17 + Android SDK 36
gradle :app:assembleBeta      # test-channel APK (installs alongside stable)
```

## Measured speed

Warm RTF (synthesis seconds per second of audio) on the two test devices:

| Device | Threads | RTF | × realtime |
|---|---|---|---|
| Onn 100110027 tablet (Android 14) | 1 | 0.111 | 9.0× |
| Onn 100110027 tablet | **2** | **0.073** | **13.6×** |
| Onn 100110027 tablet | 4 | 0.081 | 12.4× |
| NX789J phone (Snapdragon 8 Elite, Android 16) | **2** | **0.017** | **59×** |
| NX789J phone | 4 | 0.018 | 57× |

End-to-end, a 46-minute, 12-part book rendered on the phone at an on-screen
RTF of ≈0.05 (~20× realtime) including G2P, AAC encoding and file I/O; the
exported 12-chapter `.m4b` was verified on device. Two threads is the sweet
spot on both devices; more threads only add contention.

## Limitations

- Four languages: English (default), Hindi, French and Spanish. The G2P matches the
  reference Paradee G2P exactly on the validation corpora for hi/fr/es, and misaki for
  English at 99.6% exact in-lexicon.
- The two UK English voices (`bf_isabella`, `bm_fable`) currently use the US English
  lexicon; British English G2P is not wired yet.
- The interface is translated into Hindi, French and Spanish; other languages fall
  back to English. The **reading** language is picked separately, per book.
- PDFs must contain real text, not scans.
- Paradee is a distilled 8M model: it is fast and clear, but less expressive than its
  82M teacher.

## Credits

- [Paradee](https://huggingface.co/sahilmahendrakar/Paradee-8M-v1.3) by Sahil Mahendrakar
  (Apache-2.0), distilled from [Kokoro-82M](https://huggingface.co/hexgrad/Kokoro-82M).
- [misaki](https://github.com/hexgrad/misaki) by hexgrad (Apache-2.0) for the English G2P
  design and lexicon.
- The app shell is derived from Audiobook NightForge (MIT).

## License

NightForge FAST is free software under the [Apache License 2.0](LICENSE), with a
[NOTICE](NOTICE) file listing bundled third-party work. It is not sold; it is
meant to be built, shared and (eventually) distributed by F-Droid.
