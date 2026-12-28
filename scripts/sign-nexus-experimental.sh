#!/usr/bin/env bash
# Private build. Verify the original signer, package and version before export.
set -euo pipefail
: "${ANDROID_HOME:?}" "${NITEOWL_KEYSTORE:?}" "${NITEOWL_KEY_ALIAS:?}" "${NITEOWL_STORE_PASSWORD:?}" "${NITEOWL_KEY_PASSWORD:?}" "${NITEOWL_OUTPUT:?}"
root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$root"
expected='9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837'
tools="$ANDROID_HOME/build-tools/35.0.0"
for x in zipalign apksigner aapt; do [[ -x "$tools/$x" ]] || { echo "Missing $x" >&2; exit 1; }; done
mkdir -p "$NITEOWL_OUTPUT"
tmp="$(mktemp -d)";trap 'rm -rf "$tmp"' EXIT
for flavor in tv mobile; do
  label=Shield;[[ "$flavor" == mobile ]] && label=Phone
  unsigned="unified/app/build/outputs/apk/$flavor/release/app-$flavor-release-unsigned.apk"
  [[ -s "$unsigned" ]] || { echo "Missing unsigned $flavor APK" >&2; exit 1; }
  "$tools/zipalign" -P 16 -f 4 "$unsigned" "$tmp/aligned.apk"
  "$tools/apksigner" sign --ks "$NITEOWL_KEYSTORE" --ks-key-alias "$NITEOWL_KEY_ALIAS" --ks-pass env:NITEOWL_STORE_PASSWORD --key-pass env:NITEOWL_KEY_PASSWORD --v4-signing-enabled false --out "$tmp/signed.apk" "$tmp/aligned.apk"
  "$tools/apksigner" verify --verbose --print-certs "$tmp/signed.apk" > "$tmp/cert"
  grep -Fx "Signer #1 certificate SHA-256 digest: $expected" "$tmp/cert" >/dev/null
  "$tools/zipalign" -P 16 -c 4 "$tmp/signed.apk"
  "$tools/aapt" dump badging "$tmp/signed.apk" > "$tmp/badging"
  grep -F "package: name='com.niteowltv.player' versionCode='411' versionName='4.1.1'" "$tmp/badging" >/dev/null
  ! grep -q 'application-debuggable\|application-testOnly' "$tmp/badging"
  cp "$tmp/signed.apk" "$NITEOWL_OUTPUT/NiteOwl-$label-4.1.1-Elite-Collection.apk"
  sha256sum "$NITEOWL_OUTPUT/NiteOwl-$label-4.1.1-Elite-Collection.apk"
done
