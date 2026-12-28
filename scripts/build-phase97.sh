#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
# Run in the existing trusted Android build environment. Never upload signing secrets.
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
: "${SDK:?Set ANDROID_HOME to the Android SDK}"
BT="$SDK/build-tools/35.0.0"
for tool in apksigner zipalign aapt; do test -x "$BT/$tool" || { echo "Missing $BT/$tool" >&2; exit 1; }; done
: "${NITEOWL_KEYSTORE:?Set path to original private keystore}"
: "${NITEOWL_KEY_ALIAS:?Set original key alias}"
: "${NITEOWL_STORE_PASSWORD:?Provide store password securely in environment}"
: "${NITEOWL_KEY_PASSWORD:?Provide key password securely in environment}"
export NITEOWL_STORE_PASSWORD NITEOWL_KEY_PASSWORD
expected=9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837
# Confirm original signing identity against an approved APK before building.
: "${NITEOWL_APPROVED_APK:?Set path to approved v1.9.6.1 APK}"
cert(){ "$BT/apksigner" verify --print-certs "$1" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p'; }
test "$(cert "$NITEOWL_APPROVED_APK")" = "$expected" || { echo 'Approved APK certificate mismatch'; exit 1; }
chmod +x gradlew
./gradlew :app:assembleTvDebug :app:assembleMobileDebug :app:testTvDebugUnitTest :app:testMobileDebugUnitTest :app:assembleTvDebugAndroidTest :app:assembleMobileDebugAndroidTest
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
for flavor in tv mobile; do
  input="app/build/outputs/apk/$flavor/debug/app-$flavor-debug.apk"
  name="NiteOwl-${flavor^}-1.9.7.1-debug.apk"
  "$BT/zipalign" -f 4 "$input" "$out/aligned.apk"
  "$BT/apksigner" sign --ks "$NITEOWL_KEYSTORE" --ks-key-alias "$NITEOWL_KEY_ALIAS" --ks-pass env:NITEOWL_STORE_PASSWORD --key-pass env:NITEOWL_KEY_PASSWORD --out "$out/$name" "$out/aligned.apk"
  test "$(cert "$out/$name")" = "$expected" || { echo 'New APK certificate mismatch'; exit 1; }
  "$BT/aapt" dump badging "$out/$name" | grep -E "^package: name='com.niteowltv.player' versionCode='26' versionName='1.9.7.1'"
done
mkdir -p delivery
cp "$out"/NiteOwl-*.apk delivery/
(cd delivery; sha256sum NiteOwl-*.apk > SHA256SUMS.txt)
echo 'Signed candidate APKs prepared. Emulator and physical acceptance remain required.'
