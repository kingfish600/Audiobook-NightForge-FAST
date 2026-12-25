# Publishing NightForge FAST on GitHub

Everything in the repo is ready. These are the only steps left, done in a browser
and one terminal.

## 1. Create the repository (once)

1. Go to <https://github.com/new>.
2. Repository name: `Audiobook-NightForge-FAST`.
3. Choose **Public**.
4. Do **not** tick "Add a README", ".gitignore" or a license - the repo already has them.
5. Click **Create repository**.

## 2. Push the code (once)

Copy-paste in a terminal:

```bash
cd /home/kingfish600/workspace/projects/Audiobook-NightForge-FAST
git remote add origin https://github.com/kingfish600/Audiobook-NightForge-FAST.git
git push -u origin master
git push origin v1.2.0
```

If GitHub asks for a password, it wants a **personal access token** instead:
<https://github.com/settings/tokens> -> "Generate new token (classic)" -> tick `repo` ->
copy it and paste it as the password.

## 3. Publish the release

1. Open <https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/new>.
2. Tag: choose **v1.2.0** (already pushed).
3. Title: `NightForge FAST v1.2.0`.
4. Description: paste the contents of `RELEASE_NOTES.md`. Start it with a direct
   download line so people do not have to find the collapsed **Assets** section:
   `**Download APK:** [NightForge-FAST-v1.2.0.apk](https://github.com/kingfish600/Audiobook-NightForge-FAST/releases/download/v1.2.0/NightForge-FAST-v1.2.0.apk) — 57 MB · arm64 · Android 10+`
5. Attach the APK: `app/build/outputs/apk/release/NightForge-FAST-v1.2.0.apk` (copy `app-release.apk` to that name).
6. Click **Publish release**.

## 4. Later releases

```bash
# bump versionCode/versionName in app/build.gradle.kts, then
G=/home/kingfish600/workspace/tools/gradle-8.7/bin/gradle
$G :app:assembleRelease
git add -A && git commit -m "vX.Y.Z"
git tag vX.Y.Z && git push && git push origin vX.Y.Z
```

Upload the new APK on the releases page. Stable releases: leave **Set as a pre-release** unticked and tick **Set as the latest release**. Beta builds: tick **pre-release** and bump `versionNameSuffix` on the `beta` build type (`-betaN`). **Keep the keystore** at
`/home/kingfish600/workspace/tools/keys/nightforge-fast-release.jks` (password in the
credentials file next to it) - without it, a new release cannot update over an old one.

## Notes

- A GitHub Actions workflow (`.github/workflows/build.yml`) runs the tests and builds
  a debug APK on every push; the Actions tab shows the result.
- F-Droid can be submitted later; see `F-DROID.md`.
