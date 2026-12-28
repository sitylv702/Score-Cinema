#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_HOME:?Set the Android SDK path}" "${NITEOWL_KEYSTORE:?Set the signing key path}" "${NITEOWL_KEY_ALIAS:?Set the signing alias}"
: "${NITEOWL_STORE_PASSWORD:?Set the signing environment}" "${NITEOWL_KEY_PASSWORD:?Set the signing environment}"
root=$(cd "$(dirname "$0")/../.." && pwd)
out="${1:?Supply a private QA output directory}"
mkdir -p "$out"
out=$(cd "$out" && pwd)
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT
mkdir "$build/classes" "$build/dex"
bt="$ANDROID_HOME/build-tools/35.0.0"
sdk="$ANDROID_HOME/platforms/android-35/android.jar"
javac --release 8 -cp "$sdk" -d "$build/classes" "$root/tests/header-date/DashboardProbe.java"
jar cf "$build/probe.jar" -C "$build/classes" .
"$bt/d8" --min-api 26 --lib "$sdk" --output "$build/dex" "$build/probe.jar"
"$bt/aapt2" link -I "$sdk" -A "$root/app/src/test/resources/premium" --manifest "$root/tests/header-date/AndroidManifest.xml" -o "$build/base.apk"
(cd "$build/dex" && zip -q "$build/base.apk" classes.dex)
"$bt/zipalign" -f 4 "$build/base.apk" "$build/aligned.apk"
"$bt/apksigner" sign --ks "$NITEOWL_KEYSTORE" --ks-key-alias "$NITEOWL_KEY_ALIAS" --ks-pass env:NITEOWL_STORE_PASSWORD --key-pass env:NITEOWL_KEY_PASSWORD --v4-signing-enabled false --out "$out/dashboard-qa.apk" "$build/aligned.apk"
