**Download APK:** [NightForge-FAST-v1.1.1.apk](https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/download/v1.1.1/NightForge-FAST-v1.1.1.apk) — 57 MB · arm64 · Android 10+

---

# NightForge FAST v1.1.1

Turn EPUB / TXT / PDF ebooks into audiobooks **fully offline** on your Android device.
No server, no cloud, no account - and the app has no internet permission at all.

Powered by **Paradee-8M-v1.3**, an 8M-parameter speech model distilled from Kokoro-82M,
running on-device through ONNX Runtime.

## Fixed in v1.1.1

- The bottom player controls (mini-player and the live-listening bar) sat under the
  system navigation bar on devices using 3-button navigation: audio could be started
  but not stopped. Both bars are now inset-padded. Reported on a Galaxy Z Fold and
  verified fixed there.

## Highlights

- **Fast.** About 59x faster than real time on a Snapdragon 8 Elite phone, 13.6x on a
  low-power tablet - a 10-hour audiobook renders in minutes.
- **Offline by construction.** The model ships inside the APK; nothing is downloaded.
- **8 voices, 4 languages** - English (default), Hindi, French, Spanish - with a
  language picker per book.
- **Interface translated** into English, Hindi, French and Spanish (TalkBack included).
- **Live listening.** Listen without rendering first: the book is synthesized sentence by
  sentence as it plays, with play/pause, sentence/chapter skips, a **read-along** view that
  follows the sentence being heard (tap a line to jump), and a saved position per book that
  survives app restarts.
- **Render queue.** Forge several books; they run one at a time, with a visible "Queued"
  badge and queue/cancel controls.
- **Chaptered exports.** Per-chapter `.m4a` / `.ogg` / `.wav`, or one `.m4b` with chapters.

## Requirements

- Android 10+ (minSdk 29), arm64-v8a device.

## Install

1. Download `NightForge-FAST-v1.1.0.apk`.
2. Open it on the device and allow installing from this source.

Signed with the project release key, so future releases update over this one.
