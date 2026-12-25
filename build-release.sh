#!/usr/bin/env bash
# Build the signed Supamera. Android only installs an update that has the same key.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to an Android SDK with platform 36}"
tools="$ANDROID_HOME/build-tools/36.1.0"
key="${SUPAMERA_KEY:-$HOME/.config/.android/debug.keystore}"
if [[ ! -s "$key" ]]; then
    echo "The key of Supamera is missing: $key. Restore it from a backup. A new key would block updates." >&2
    exit 1
fi
"${GRADLE:-./gradlew}" --no-daemon testDebugUnitTest lintDebug lintRelease assembleRelease
mkdir -p release
apk=release/Supamera.apk
# This password is the public default of Android. Whoever has the key file can sign updates.
"$tools/apksigner" sign --ks "$key" --ks-key-alias androiddebugkey --ks-pass pass:android \
    --out "$apk" app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify --verbose "$apk"
"$tools/zipalign" -c -P 16 4 "$apk"
(cd release && sha256sum Supamera.apk | tee Supamera.sha256)
chmod 755 release
chmod 644 "$apk" release/Supamera.sha256
