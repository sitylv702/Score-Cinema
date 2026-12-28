#!/bin/bash
set -eu
for v in ANDROID_HOME NITEOWL_KEYSTORE NITEOWL_KEY_ALIAS NITEOWL_STORE_PASSWORD NITEOWL_KEY_PASSWORD; do
    [[ -n "${!v:-}" ]] || { echo "Missing $v" >&2; exit 1; }
done
bt="$ANDROID_HOME/build-tools/35.0.0"
api="$ANDROID_HOME/platforms/android-35/android.jar"
dir="${NITEOWL_PROBE_OUTPUT:-$PWD/build/performance-probe}"
mkdir -p "$dir/classes" "$dir/dex"
src=tests/performance
javac --release 8 -cp "$api" -d "$dir/classes" "$src/ReleaseProbe.java"
jar cf "$dir/classes.jar" -C "$dir/classes" .
"$bt/d8" --min-api 24 --lib "$api" --output "$dir/dex" "$dir/classes.jar"
"$bt/aapt2" link -I "$api" --manifest "$src/AndroidManifest.xml" -o "$dir/base.apk"
(cd "$dir/dex" && zip -q "$dir/base.apk" classes.dex)
"$bt/zipalign" -f 4 "$dir/base.apk" "$dir/aligned.apk"
"$bt/apksigner" sign --ks "$NITEOWL_KEYSTORE" --ks-key-alias "$NITEOWL_KEY_ALIAS" --ks-pass env:NITEOWL_STORE_PASSWORD --key-pass env:NITEOWL_KEY_PASSWORD --v4-signing-enabled false --out "$dir/probe.apk" "$dir/aligned.apk"
