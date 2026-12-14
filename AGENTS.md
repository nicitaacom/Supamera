# Supamera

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
   update. Check the APK signature, version, and `release/Supamera.sha256`.
3. Target the daily package `com.nicitaacom.supamera`. The separate
   `com.nicitaacom.supamera.debug` package is Supamera Lab. Check that the
   release can update the installed package with the same signer. Use
   `adb -s <authorized-target> install -r release/Supamera.apk` to preserve
   app data. Never uninstall, clear data, or force a downgrade to fix an
   installation error.
4. Verify the installed version with `shell dumpsys package com.nicitaacom.supamera`.
   Get the installed base APK path with `shell pm path com.nicitaacom.supamera`
   and compare its SHA-256 with the signed release. Keep all ADB commands
   scoped to the authorized target. Use synthetic media for interaction tests.
5. End the response with the APK reinstall result, including the version
   and phone. Only report a verified reinstall after the installed hash
   matches. If blocked, state what prevented installation or verification
   and what remains. Distinguish simulated checks from tests on the phone.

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
