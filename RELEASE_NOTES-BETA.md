**Download APK (beta test build):** [NightForge-FAST-v1.2.0-beta6.apk](https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/download/v1.2.0-beta6/NightForge-FAST-v1.2.0-beta6.apk) — 57 MB · arm64 · Android 10+

---

# NightForge FAST v1.2.0-beta6 — test build

Two prototypes from the r/tts [SC Kokoro thread](https://www.reddit.com/r/tts/comments/1yn6z00/) idea review:
**natural pauses** and a **system-wide TTS engine**, plus live-listening, export, import and UX fixes from beta3–beta6 (including
GitHub issue #1). Installs **alongside** the stable NightForge FAST app as
"NightForge FAST Beta" (`com.forge.nightforgefast.beta`); your stable app and
library are untouched.

## Fixed in beta6 — GitHub issue #1 ("Impressions about version 1.1.1")

1. **Single-file export goes to the same folder as the chapters** (issue #5).
   The single-file `.m4b` now writes itself into
   `Music/Audiobook Night Forge/<Book Title>/` next to the `.m4a` chapters — no
   "save to" dialog. If you pick a custom export folder in Settings, both go
   there instead. Re-exporting replaces the earlier file (no `… (1).m4b`
   copies); the snackbar names the exact path. The system save picker only
   appears as a fallback if writing fails.
2. **"Second export error" on short books** (issue #3). The reported
   `m4b export failed: no moov candidate terminates at EOF` is reproduced and
   fixed: for very short books (e.g. one sentence) Android's muxer writes the
   MP4 with `moov` *before* `mdat`, while our chapter editor assumed `moov` was
   the last atom. It now finds `moov` in either position and rebases the sample
   offsets when the tail moves. Verified with the issue's exact one-line text:
   the `.m4b` is produced, decodes, and carries its chapter mark.
3. **Markdown import** (issue #1). `.md` / `.markdown` files can be imported.
   Formatting is stripped: headings become chapters, bold/italic/code text and
   link labels are read, images, code blocks, front matter and URLs are skipped.
   *Note:* on some Android builds the system file picker hides `.md` files kept
   in **Download** (Android's Downloads index omits `text/markdown`); put the
   `.md` in Documents (or another folder) and it appears. `.txt` is unaffected.
4. **After importing, the book opens straight away** (issue #2), so the voice
   picker and the **Forge audiobook** button are right there. Books still at
   0 chapters also show *"Tap to choose a voice and start forging"* on the
   library card — no more waiting on a card that looks idle.
5. **Visible Back arrow + confirmation** (issue #4). The book and settings
   screens now have a Back arrow top-left (previously only the system
   swipe-back gesture). On a book page both the arrow and the system back
   gesture ask *"Go back to library?"* and note that forging, listening and the
   saved position keep working in the background.

Also new since beta4: voice/speed changes while live listening apply
immediately (beta3), read-along highlight no longer trails the voice (beta4),
chosen-folder exports and in-place replace (beta5).

## Fixed in beta5 — exported files are where the app says they are

Reported: *"I couldn't find where the single file m4a is. I did try the custom
selectable location."*

- **A chosen export folder now gets the single-file `.m4b` too**, not just the
  chapters. Settings → Export folder → *Choose a custom folder…* and both land
  in `<chosen folder>/<Book Title>/` (`001 - Chapter.m4a`, … and
  `<Book Title>.m4b`), without a save dialog.
  Before, the single-file export ignored the custom folder and always opened
  Android's "save to" picker, which could drop it in Downloads or the folder
  root while the chapters were inside `<chosen folder>/<Book Title>/`.
- **The destination is stated before and after export.** The book screen now
  shows e.g. *"Chapters and the single-file .m4b go to Documents/smoke-book."*
  (or *"Chapters go to Music/Audiobook NightForge/smoke-book. The single-file
  .m4b asks where to save."* for the default), the chapters button says *"to
  chosen folder"* when one is set, and the confirmation names the path:
  *"Exported 3 chapter(s) to Documents/smoke-book"* / *"Single-file audiobook
  saved: Documents/smoke-book/smoke-book.m4b"*.
- **Corrected the default folder text**: it said `Music/AudiobookForge`; the
  real path is `Music/Audiobook NightForge/<Book Title>/`.
- **Re-exporting replaces the earlier copy in place.** On some devices (seen on
  the tablet) Android's Documents provider refuses delete ("Delete not
  supported"), which made a second chapter export / `.m4b` export fail or fall
  back to the save picker. Existing files are now overwritten via `"wt"`; the
  `.m4b` still carries its chapter marks.
- Note on names: chapter files are `.m4a`; the single-file audiobook is `.m4b`
  (AAC audio inside MP4 with chapter markers — some players accept renaming it
  to `.m4a`). If you only want one file, it is the `.m4b` export.
- Verified on the tablet: custom folder → no dialog, files under
  `Documents/smoke-book/`, mtime updated on re-export, valid `chpl` atom
  (`Chapter 1/2/3`); default folder → chapters in
  `Music/Audiobook NightForge/smoke-book/`, single-file opens the picker.
  4 new unit tests (141 total).

## Fixed in beta4 — read-along highlight trailing the voice

The read-along highlight was switching to a sentence only after that sentence's
audio had been taken by the audio track — which happens near the end of the
sentence — so the highlighted line always lagged one sentence behind what you
heard. Playback position marks are now registered when a sentence is queued
(before the blocking write) rather than after it.

Verified on the tablet: each sentence's highlight now switches 120–250 ms after
that sentence starts (one ticker interval), well inside the sentence instead of
at its end. Also hardened the playback consumer against a stale blocking write
returning late after a skip or voice-change restart.

## Fixed in beta3 — change voice or speed while live listening

Previously the live player captured the voice and speed only when listening
started, so pausing, picking another voice and pressing play kept the old voice
(and a mid-playback change waited for the few sentences already queued).

- **Pause → change voice/speed → play**: the sentence you were on restarts from
  its beginning with the new voice/speed.
- **Change voice/speed while playing**: the current sentence restarts with the
  new voice/speed straight away.
- Skipping a sentence/chapter or tapping a read-along line after changing the
  voice also uses the new voice.
- Verified on the tablet: after pausing and choosing `bf_isabella`, synthesis
  logged `voice=1`; choosing `am_puck` mid-playback restarted the current
  sentence with `voice=2`; changing the speed slider to 1.56x while paused
  restarted synthesis at `speed=1.556`; the on-screen sentence position stayed
  in sync throughout.

Everything from beta2 is still included:

## 1. Natural pauses (pause normalisation)

Paradee leaves roughly **0.3 s of silence before** and **0.5 s after** every
sentence it synthesizes. Live listening joins sentences back to back, so every
sentence used to get a ~0.8 s gap regardless of punctuation (same at forge chunk
boundaries). Now each utterance is trimmed to a short 40 ms lead and ends with a
pause that matches its punctuation:

| End of sentence | Gap before the next sentence |
|---|---|
| `.` `!` `?` `。` `！` `？` `।` `؟` | **400 ms** |
| `…` | 450 ms |
| `;` | 280 ms |
| `:` | 260 ms |
| `—` / `–` | 200 ms |
| `,` | 140 ms |
| no punctuation (mid-sentence split) | 120 ms |

Trailing quotes/brackets are looked through (`"Go."` still gets a full stop
pause) and abbreviations are not treated as sentence ends (`Mr.` gets the short
gap). The speech samples themselves are untouched; a tiny fade at the quiet cut
edges avoids clicks.

- Settings → Synthesis → **"Trim pauses between sentences"** (on by default)
  turns it off to compare; changes apply to live listening immediately and to
  the next render.
- Measured with the engine probe on a phone (same sentence):
  before: 0.313 s lead, 0.489 s trail, 4.425 s total →
  beta2: **0.040 s lead, 0.360 s trail, 4.026 s total**.

## 2. Android system TTS engine

NightForge FAST Beta now registers as an Android system text-to-speech engine.
Enable it under **Settings → System → Languages & input → Text-to-speech
output** (some phones: Settings → Accessibility → Text-to-speech), pick
**NightForge FAST Beta** as the preferred engine, then any reading app can use
its 8 voices (`af_heart`, `bf_isabella`, `am_puck`, `bm_fable`, `hf_alpha`,
`hm_omega`, `ff_siwis`, `em_alex`).

- Text is split into sentences the same way as live listening, so each sentence
  gets its own punctuation pause and sentence-start pitch easing.
- `speechRate` 100 = normal; 50–200% mapped onto the model speed (clamped
  0.5–2.0×). **Pitch is not applied yet** (`KEY_PARAM_PITCH` is ignored; the
  model has no pitch input).
- Works offline like the rest of the app; voices show up as non-network voices.
- Verified with a probe: `TextToSpeech.getEngines()` lists
  `com.forge.nightforgefast.beta`, 8 voices returned, `synthesizeToFile()`
  produced 6.53 s at 24 kHz mono with the expected 400 ms sentence gap.

## Also in this build (from beta1 / stable v1.1.1)

- Sentence-start pitch easing (default 1.5 semitones, slider 0–3 in Settings).
- Live listening + read-along + saved position; 8 voices / 4 languages;
  translated UI; sequential render queue; chaptered export and `.m4b`;
  bottom-bar nav-inset fix.

## What to test

1. **Pauses**: listen live and compare "Trim pauses between sentences" on vs
   off; try commas, semicolons, dashes, quotes/abbreviations in a text; forge a
   couple of chapters and listen. Does the pacing feel natural and consistent?
2. **System voice**: enable NightForge FAST Beta as the system TTS engine, then
   in any reading app (or Android's "Listen to an example" / speaker preview)
   pick the engine, pick a voice, and listen. Try English, Hindi, French and
   Spanish text; try the app's speed control. Report what works and what
   doesn't.
3. Anything odd (clicks, clipped words, missing first syllable, stalls) —
   tell us the device, voice, text and setting.

Source: https://github.com/kingfish600/Audiobook-NightForge-FAST
