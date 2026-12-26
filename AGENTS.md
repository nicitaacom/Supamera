# Supamera

## Project map

Bare Kotlin filenames are under `app/src/main/java/com/nicitaacom/supamera/`.
Other paths start at the repository root.

| Working on | Start here |
| --- | --- |
| Camera, focus, recording | `MainActivity.kt`, `CameraEngine.kt`, `RecordingRelay.kt` |
| Viewfinder, controls, settings | `Preview.kt`, `FinderViews.kt`, `Ui.kt`, `Menus.kt`, `Settings.kt` |
| Looks, shaders, video export | `Core.kt`, `app/src/main/assets/`, `Movie.kt`, `RenderService.kt` |
| Photo cleaning, merging, size | `photo/PhotoDeveloper.kt` runs every step, one class per step in `photo/` |
| Video cleaning | `photo/VideoCleaner.kt`, called by `Movie.kt` |
| Quality goal, next steps | `docs/image-quality.md` |
| Versions, regressions | `CHANGELOG.md`. Add a row for every improvement and every possible regression |
| Gallery, edits, saved files | `Gallery.kt`, `MediaViewer.kt`, `PhotoEnhancer.kt`, `Library.kt` |
| Wi-Fi updates | `AppUpdates.kt`, `UpdatePolicy.kt`, `app/src/release/AndroidManifest.xml` |
| Version, Android requirements | `app/build.gradle`, `app/src/main/AndroidManifest.xml` |
| Build, verify, publish | `build-release.sh`, `tools/verify-release.py`, `.github/workflows/publish.yml` |
| Unit tests, phone tests, synthetic screens | `app/src/test/`, `app/src/androidTest/`, `app/src/debug/` |
| User guide, screenshots, diagrams | `README.md`, `docs/`, `art/` |

## One Supamera on the SHARK 9

The user wants one Supamera on the phone: the latest version, with one icon
and the name Supamera.

- The only package that stays installed is `com.nicitaacom.supamera`.
- Phone tests need the copy `com.nicitaacom.supamera.debug` (Supamera Lab) and
  `com.nicitaacom.supamera.debug.test`. Uninstall both as soon as the tests end.
  Never leave a copy disabled instead of uninstalling it.
- Never leave a second icon on the phone or change the name Supamera unless
  the user asks. If an update seems to need either, explain why in simple
  words and wait for the answer.
- Always replace the installed version with the new one: `install -r`, nothing
  else. That keeps the icon in its place in the bottom bar, left of the blue
  camera icon. Never uninstall Supamera, because that removes the icon and a
  new installation does not bring it back.
- Do not tap, swipe or drag on the user's home screen. If the icon is missing
  anyway, ask the user first.
- The signing key is Android's `debug.keystore` in `~/.config/.android/`. Never
  delete, replace or share it. The key used before 1.0.17 is lost, which is why
  Supamera had to be installed from scratch on 2026-12-25. Its 1 copy outside
  that folder is the GitHub secret `SUPAMERA_KEY_BASE64`, which the publish
  workflow signs with.

## Finish app changes on the phone

After changing Supamera, build the latest signed release, reinstall it in place
on the user's authorized phone, and verify the installed APK. A successful
build, a simulator run, or an installation of Supamera Lab alone leaves the
daily app unchanged. Follow any explicit request to skip installation.

1. Respect the user's device and file privacy rules. Use only the specific
   phone the user has authorized for this work. If that permission is
   missing, ask for it while finishing the local checks. Never enumerate
   devices or switch to another target. For an authorized Blackview SHARK 9,
   use `adb -s model:SHARK_9` and confirm `shell getprop ro.product.model`
   returns `SHARK 9` before proceeding.
2. Run the relevant tests and build `release/Supamera.apk` from the final
   source with `./build-release.sh`. Use the existing signing identity.
   Never expose signing credentials or generate a replacement key for an
   update. Check the APK signature and version.
3. Target the daily package `com.nicitaacom.supamera`. Check that the
   new build can update the installed package with the same signer. Use
   `adb -s <authorized-target> install -r release/Supamera.apk` to preserve
   app data. Never uninstall, clear data, or force a downgrade to fix an
   installation error.
4. Verify the installed version with `shell dumpsys package com.nicitaacom.supamera`.
   Get the installed base APK path with `shell pm path com.nicitaacom.supamera`
   and compare its SHA-256 with the built APK. Keep all ADB commands
   scoped to the authorized target. Use synthetic media for interaction tests.
   Then list the launcher icons with `shell cmd package query-activities --brief
   -a android.intent.action.MAIN -c android.intent.category.LAUNCHER`. Exactly
   one Supamera may be left.
5. End the response with the APK reinstall result, including the version
   and phone. Only report a verified reinstall after the installed hash
   matches. If blocked, state what prevented installation or verification
   and what remains. Distinguish simulated checks from tests on the phone.

## Publish every pushed version

A push to `production` with a new `versionName` in `app/build.gradle` publishes
it through `.github/workflows/publish.yml`. A version bump is done only when that
version shows under Releases on GitHub, so check the Actions run after the push.

## Auto-commit

- Use the edit tool (`apply_patch`) for file changes. Do not edit files
  with Python scripts.
- Before every commit, including automatic commits, amendments, and rebases,
  read `commit-patterns.md` and follow its subject and description requirements.
- Automatically commit completed task changes. Keep unrelated changes in
  separate commits. When a requested change updates work already committed,
  amend that commit or rebase to fold the change into it. Preserve unrelated
  work and commits.
- Only include an auto-commit block if you made a commit. Put the complete
  block in a fenced `text` block. Use the actual count, subjects, and local
  commit times. Start every entry with four literal spaces inside the fence
  and check the rendered indentation. Put the APK reinstall result after it.

```text
**🏁 auto-commit:** Auto-committed: 1
    fix: block (2026-10-08_at_21-50)
```
