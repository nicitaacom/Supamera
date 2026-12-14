#!/usr/bin/env bash
# Build a signed personal APK. Keep the local upload key to install future updates.
set -euo pipefail
cd "$(dirname "$0")"
: "${ANDROID_HOME:?Set ANDROID_HOME to an Android SDK with platform 36}"
tools="$ANDROID_HOME/build-tools/36.1.0"
"${GRADLE:-./gradlew}" --no-daemon testDebugUnitTest lintDebug lintRelease assembleRelease
umask 077
mkdir -p .signing release
key=.signing/supamera.p12
pass=.signing/password
if [[ ! -e "$key" && ! -e "$pass" ]]; then
    openssl rand -hex 32 > "$pass"
    keytool -genkeypair -alias supamera -keyalg RSA -keysize 3072 -validity 12000 \
        -keystore "$key" -storetype PKCS12 -storepass:file "$pass" \
        -dname "CN=Supamera, O=Supamera"
fi
apk=release/Supamera.apk
"$tools/apksigner" sign --ks "$key" --ks-key-alias supamera --ks-pass "file:$pass" \
    --out "$apk" app/build/outputs/apk/release/app-release-unsigned.apk
"$tools/apksigner" verify --verbose "$apk"
"$tools/zipalign" -c -P 16 4 "$apk"
(cd release && sha256sum Supamera.apk | tee Supamera.sha256)
chmod 755 release
chmod 644 "$apk" release/Supamera.sha256
