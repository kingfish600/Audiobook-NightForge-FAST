**Download APK:** [NightForge-FAST-v1.2.0.apk](https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/download/v1.2.0/NightForge-FAST-v1.2.0.apk) — 57 MB · arm64 · Android 10+

---

# NightForge FAST v1.2.0

Turn EPUB / TXT / Markdown / PDF ebooks into audiobooks **fully offline** on your Android device.
No server, no cloud, no account - and the app has no internet permission at all.

Powered by **Paradee-8M-v1.3**, an 8M-parameter speech model distilled from Kokoro-82M,
running on-device through ONNX Runtime.

**v1.2.0 is the first stable release since v1.1.1.** It rolls up every beta
(beta1–beta6) fix and feature; the beta channel stays available for trying future changes
first (`v1.2.0-beta6` has the same code as this stable release).

## Reading & sound

- **Sentence-start pitch easing.** The model is called sentence by sentence, so each one
  restarted with a small rising inflection. The first 160 ms of each sentence can now be
  lowered by 0–3 semitones (default 1.5) and slide back to normal pitch. Settings slider;
  0 turns it off.
- **Natural pauses.** The model left ~0.3 s of silence before and ~0.5 s after every
  sentence. That dead air is trimmed to a 40 ms head and replaced with a pause that
  matches the punctuation: 400 ms after `.`/`!`/`?`, a little less at `; : — ,`.
  Toggle in Settings (on by default).
- **Live listening fixes.** Changing voice or speed while listening now applies
  immediately (paused: resumes the current sentence with the new voice/speed; playing:
  restarts the current sentence), and the read-along highlight follows the voice instead
  of trailing it by a sentence.
- **Android system TTS engine.** Enable NightForge FAST in Android Settings →
  Text-to-speech output and other reading apps can use its 8 voices too; each sentence
  gets the same pauses and pitch easing, at the system's speech rate (mapped 0.5–2×).
  Pitch requests are not applied yet.

## Books, imports & navigation

- **Markdown import** (`.md` / `.markdown`): formatting is stripped and only the words are
  read; headings become chapters, code blocks/images/URLs are skipped, link labels are
  kept. (On some Android builds the system file picker hides `.md` files kept in
  **Download** — put them in Documents or another folder.)
- **After importing**, the book opens straight away so the voice picker and **Forge
  audiobook** button are right there. Un-forged books in the library say "Tap to choose a
  voice and start forging".
- **Visible Back arrow** in the top bar (book & settings pages). On a book page both the
  arrow and the system back gesture ask "Go back to library?" and note that forging,
  listening and the saved position keep working in the background.

## Exports

- Chapters **and** the single-file `.m4b` automatically go to
  `Music/Audiobook Night Forge/<Book Title>/` — or to the folder you choose in
  Settings → Export folder (in a per-book sub-folder). No "save to" dialog; the book
  page states the destination and every export confirms the exact path.
- Re-exporting replaces the earlier file instead of piling up copies (in place in a
  chosen folder; existing Music-library row for the default folder).
- **Short books** now export to `.m4b` correctly: the "m4b export failed: no moov
  candidate terminates at EOF" error on a one-sentence book is fixed (the MP4 editor now
  handles muxer output that puts the `moov` atom before `mdat`, rebasing sample offsets).
- Single-file audio is `.m4b` (AAC in MP4 with chapter markers); per-chapter files are
  `.m4a` (or `.ogg`/`.wav` if you pick another codec).

## Also in v1.2.0

- 8 voices across English (US/UK), Hindi, French and Spanish; per-book
  language/voice/speed; interface translated into English, Hindi, French and Spanish.
- Live listening without rendering: play/pause, sentence/chapter skips, read-along text
  (tap a line to jump), saved position per book; render queue for forged books.
- Chaptered exports and `.m4b` with Nero + Apple chapter references; bottom bars inset
  for 3-button navigation.

## Requirements & install

- Android 10+ (minSdk 29), arm64-v8a device. ~57 MB APK, no runtime downloads.
- **Updating from v1.1.1 (or any v1.2.0 beta):** install over the old app — same signing
  key, library and saved positions are kept. "NightForge FAST Beta" is a separate app
  and can be uninstalled.

## Verified

- 154 unit tests pass.
- On the Onn tablet (Android 14): import (EPUB/TXT/Markdown), forge, live listening,
  system TTS probe, chapter + `.m4b` exports (including a one-sentence book), read-along
  timing, voice/speed changes while listening, and the Back confirmation were exercised
  on the same code as this release; earlier betas were also tested on the Android 16
  phone.
- APK signed with the project release key; updating over v1.1.1 verified on the tablet.

Source: https://github.com/kingfish600/Audiobook-NightForge-FAST
