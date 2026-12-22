# F-Droid readiness

Status (2026-12-22): **not submitted yet.** The app is a good F-Droid candidate,
but the source repo must be on GitHub with a tag first. This file is the
checklist plus a draft metadata file for the `fdroiddata` merge request.

## What F-Droid needs from the app

| Requirement | Our state |
|---|---|
| Free/open-source license | ✅ Apache-2.0 (`LICENSE`, `NOTICE`) |
| Public source repo, buildable from source | ⏳ local repo only so far |
| Every release tagged | ⏳ no tags yet (`v1.0.0` is the first) |
| No proprietary dependencies | ✅ ONNX Runtime (MIT), AndroidX/Compose/Media3/WorkManager (Apache-2.0), pdfbox-android (Apache-2.0), commons-compress (Apache-2.0) |
| No tracking, ads or telemetry | ✅ none, and no `INTERNET` permission |
| Bundled model/data freely licensed | ✅ Paradee-8M-v1.3 and misaki lexicon are Apache-2.0, see `NOTICE` |
| Builds without local secrets | ✅ no `keystore.properties` needed — the release build then produces an unsigned APK, which F-Droid signs itself |

Anti-features: **none** (no internet, no ads, no tracking, no non-free assets).

## Before submitting

1. Create the public GitHub repo and push (`git remote add origin ...; git push -u origin master`).
2. Tag the release: `git tag v1.0.0 && git push origin v1.0.0`.
3. Make a GitHub release with the signed APK (users who sideload get your key;
   F-Droid builds and signs its own copy).
4. Submit the metadata below as a merge request to
   <https://gitlab.com/fdroid/fdroiddata> (`metadata/com.forge.nightforgefast.yml`).
   The template for a new app is `metadata/template.yml`; the
   [F-Droid docs](https://f-droid.org/docs/) explain the workflow.
5. Reviewers will run the build on F-Droid's build server. Expect questions
   about the bundled ONNX model: point them at `NOTICE` and
   `THIRD_PARTY_NOTICES.md` (freely licensed data, not executable code).

## Draft metadata (fill in the real tag commit)

```yaml
Categories:
  - Reading
  - Multimedia
License: Apache-2.0
AutoName: NightForge FAST

WebSite: https://github.com/kingfish600/Audiobook-NightForge-FAST
SourceCode: https://github.com/kingfish600/Audiobook-NightForge-FAST
IssueTracker: https://github.com/kingfish600/Audiobook-NightForge-FAST/issues

RepoType: git
Repo: https://github.com/kingfish600/Audiobook-NightForge-FAST.git

Summary: Turn ebooks into audiobooks offline
Description: |
  Turns EPUB, TXT and PDF ebooks into per-chapter audiobooks entirely on the
  device. Text is converted to phonemes on-device and spoken by the bundled
  Paradee-8M speech model (a distillation of Kokoro-82M), with eight voices in
  English, Hindi, French and Spanish. No network connection is needed or even
  permitted: the app has no INTERNET permission. Rendered chapters can be
  played in the app, exported, or muxed into a single chaptered .m4b file.

  Rendering runs as background work, so a whole book can be forged overnight
  while the device charges.

Builds:
  - versionName: 1.0.0
    versionCode: 2
    commit: v1.0.0
    gradle:
      - yes

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 1.0.0
CurrentVersionCode: 2
```

## Notes from the previous F-Droid attempt

The parent project (Audiobook NightForge) had an F-Droid MR (#47188) that
stalled on two things worth avoiding here:

- **Signing-key authorization**: it tried to keep the GitHub-release signature.
  We don't need `AllowedAPKSigningKeys` at all if we let F-Droid sign its own
  builds.
- **Stale version pinning**: its metadata pointed at an old tag. Keep
  `CurrentVersion`/`CurrentVersionCode` and the `Builds:` entry in sync with the
  newest pushed tag, and tag every release.
