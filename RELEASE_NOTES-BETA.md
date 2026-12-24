# NightForge FAST v1.2.0-beta1 — test build

**This is a beta test build.** It installs **alongside** the stable app as
"NightForge FAST Beta" (`com.forge.nightforgefast.beta`), so your stable app and
its library are untouched. Delete the Beta app at any time to remove it.

## What's new to test: sentence-start pitch easing

Thanks to the r/tts listeners who reported that every sentence starts with a
small rising inflection and ends with a fall (after an hour it becomes hard not
to notice). The cause is that the model is called once per sentence, so every
call restarts from the same average start-of-utterance contour. The model has no
pitch-conditioning input, so this beta applies the workaround suggested by
`oddadmix-real`: **the first 160 ms of each sentence is lowered by 1.5 semitones
and slides back to normal pitch over the next 70 ms.**

- New setting in **Settings → Synthesis → "Sentence-start pitch easing"**:
  slider from **0 (off) to 3 semitones** in 0.5 steps, default **1.5**.
  Changes take effect immediately on the next sentence / next render.
- Covers both **live listening** and **forged chapters**.
- On-device measurement with the model probe: the speech onset in this build is
  **-1.56 semitones** below v1.1.1 while audio after the ramp is identical
  (+0.00 st), so the effect is real and localized to the sentence start.
- The paragraph-break / abbreviation-aware pauses from v1.1.1 are unchanged;
  the model's natural ~300 ms lead-in silence between sentences is unchanged.

## Suggested test

1. Install this APK next to the stable app.
2. Import a book or two, pick a voice (English, Hindi, French or Spanish).
3. Listen live for a few minutes. Compare **1.5** (default) against **0 (off)**
   and against **2.0–2.5** using the slider in Settings — the new value applies
   from the next sentence, so you can A/B without reinstalling.
4. Also try a forged chapter (Forge audiobook) — should sound the same as live.
5. Report back: does the rise at sentence starts become less noticeable? Any
   warbling, chorus, or other artefact during the first ~0.2 s of sentences?
   Which semitone setting sounds most natural to you, and with which voice?

## Also in this build (already in stable v1.1.1)

- Bottom player controls stay above the system navigation bar on 3-button-nav
  devices (Galaxy Z Fold fix).
- Everything from v1.1.0: 8 voices / 4 languages, language picker, translated UI,
  live listening with read-along and saved position, sequential render queue,
  chaptered export and `.m4b`.

Source: https://github.com/kingfish600/Audiobook-NightForge-FAST
