# 한입 Korean

A Korean reading-and-listening app built on Stephen Krashen's input hypothesis: graded stories,
tap-any-word meanings, native Korean audio, and new stories written by Claude at your level.

## Install on Android

Open the [latest release](https://github.com/clandestinegamer/hanip-korean/releases/latest) on your phone,
download the `.apk`, and open it. Android will ask you to allow installs from your browser once.

## How updates work

- **Hot fixes (no reinstall):** the app's content is `web/index.html`. Each time the app opens it checks
  `web/version.json`; if `version` is higher than what it has, it downloads the new files and offers a reload.
  To ship a fix: edit `src/`, run `python3 tools/build_web.py`, bump `version` in `web/version.json`, push.
- **New APK (rare):** only needed when the Android shell in `android/` changes. Pushing builds an
  unsigned APK onto the `unsigned-build` pre-release; it is then signed with the release key (kept off
  GitHub) by `tools/sign_apk.py`, committed to `dist/`, and the release workflow verifies it with apksigner and publishes it. Raise `versionCode`/`versionName` in
  `android/app/build.gradle` first. If web content needs a newer shell, raise `SHELL_VERSION` in
  `MainActivity.java` and `minShell` in `web/version.json`.

Progress is stored on the phone (and can be exported from the Progress tab); nothing personal is stored here.
