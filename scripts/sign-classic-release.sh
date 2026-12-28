#!/usr/bin/env bash
# Run scripts/build-unified.sh first. Invoke from the integrated source root.
set -euo pipefail
: "${ANDROID_HOME:?}" "${NITEOWL_KEYSTORE:?}" "${NITEOWL_KEY_ALIAS:?}" "${NITEOWL_STORE_PASSWORD:?}" "${NITEOWL_KEY_PASSWORD:?}" "${NITEOWL_OUTPUT:?}"
bt="$ANDROID_HOME/build-tools/35.0.0"
expected=9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837
mkdir -p "$NITEOWL_OUTPUT"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
for flavor in tv mobile; do
  label=Shield
  if [[ "$flavor" == mobile ]]; then label=Phone; fi
  input="unified/app/build/outputs/apk/$flavor/release/app-$flavor-release-unsigned.apk"
  "$bt/zipalign" -P 16 -f 4 "$input" "$temp/aligned.apk"
  "$bt/apksigner" sign --ks "$NITEOWL_KEYSTORE" --ks-key-alias "$NITEOWL_KEY_ALIAS" --ks-pass env:NITEOWL_STORE_PASSWORD --key-pass env:NITEOWL_KEY_PASSWORD --v4-signing-enabled false --out "$temp/signed.apk" "$temp/aligned.apk"
  "$bt/apksigner" verify --verbose --print-certs "$temp/signed.apk" > "$temp/cert"
  grep -Fx "Signer #1 certificate SHA-256 digest: $expected" "$temp/cert"
  "$bt/zipalign" -P 16 -c 4 "$temp/signed.apk"
  "$bt/aapt" dump badging "$temp/signed.apk" > "$temp/badging"
  grep -F "package: name='com.niteowltv.player' versionCode='465' versionName='1.1.1'" "$temp/badging"
  if grep -q 'application-debuggable\|application-testOnly' "$temp/badging"; then exit 1; fi
  cp "$temp/signed.apk" "$NITEOWL_OUTPUT/ScoreCinema-$label-1.1.1.apk"
done
