#!/usr/bin/env bash
set -euo pipefail

KS_PROPS="/data/data/com.termux/files/home/scorecinema/keystore/keystore.properties"
if [[ ! -f "$KS_PROPS" ]]; then
  echo "ERROR: Keystore properties not found at: $KS_PROPS" >&2
  exit 1
fi

KS_DIR="$(dirname "$KS_PROPS")"
storeFile=""
storePassword=""
keyAlias=""
keyPassword=""

while IFS= read -r raw || [[ -n "$raw" ]]; do
  line="${raw%$'\r'}"
  # Skip blank lines and comments
  trimmed="${line#"${line%%[![:space:]]*}"}"
  [[ -z "$trimmed" || "$trimmed" == \#* || "$trimmed" == !* ]] && continue
  [[ "$trimmed" != *=* ]] && continue
  key="${trimmed%%=*}"
  val="${trimmed#*=}"
  key="${key%"${key##*[![:space:]]}"}"
  case "$key" in
    storeFile)     storeFile="$val" ;;
    storePassword) storePassword="$val" ;;
    keyAlias)      keyAlias="$val" ;;
    keyPassword)   keyPassword="$val" ;;
  esac
done < "$KS_PROPS"

if [[ -z "$storeFile" || -z "$storePassword" || -z "$keyAlias" || -z "$keyPassword" ]]; then
  echo "ERROR: keystore.properties is missing one of storeFile, storePassword, keyAlias, keyPassword." >&2
  exit 1
fi

if [[ "$storeFile" != /* ]]; then
  storeFile="$KS_DIR/$storeFile"
fi

if [[ ! -f "$storeFile" ]]; then
  echo "ERROR: Keystore file not found at: $storeFile" >&2
  exit 1
fi

# Locate apksigner
APKSIGNER=""
if command -v apksigner >/dev/null 2>&1; then
  APKSIGNER="$(command -v apksigner)"
fi
if [[ -z "$APKSIGNER" ]]; then
  for dir in "${ANDROID_HOME:-}/build-tools" "$HOME/android-sdk/build-tools"; do
    if [[ -n "$dir" && -d "$dir" ]]; then
      candidate="$(find "$dir" -maxdepth 2 -type f -name apksigner 2>/dev/null | sort -V | tail -n1 || true)"
      if [[ -n "$candidate" && -x "$candidate" ]]; then
        APKSIGNER="$candidate"
        break
      fi
    fi
  done
fi
if [[ -z "$APKSIGNER" && -n "${PREFIX:-}" && -x "$PREFIX/bin/apksigner" ]]; then
  APKSIGNER="$PREFIX/bin/apksigner"
fi
if [[ -z "$APKSIGNER" ]] && command -v pkg >/dev/null 2>&1; then
  echo "Installing apksigner via pkg..."
  pkg install -y apksigner
  APKSIGNER="$(command -v apksigner || true)"
fi
if [[ -z "$APKSIGNER" ]]; then
  echo "ERROR: Could not find or install apksigner." >&2
  exit 1
fi

if ! command -v curl >/dev/null 2>&1; then
  echo "ERROR: curl is required to download the unsigned APKs." >&2
  exit 1
fi

BASE_URL="https://github.com/sitylv702/Score-Cinema/raw/apks/v1.1.2-opt482"
OUT_DIR="$HOME/scorecinema-482"
TMP_DIR="$(mktemp -d)"
cleanup() {
  unset SC_STORE_PASS SC_KEY_PASS
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT

export SC_STORE_PASS="$storePassword"
export SC_KEY_PASS="$keyPassword"

mkdir -p "$OUT_DIR"

for pair in \
  "ScoreCinema-TV-1.1.2-opt482-unsigned.apk:ScoreCinema-TV-1.1.2-opt482-signed.apk" \
  "ScoreCinema-Mobile-1.1.2-opt482-unsigned.apk:ScoreCinema-Mobile-1.1.2-opt482-signed.apk"
do
  unsigned_name="${pair%%:*}"
  signed_name="${pair#*:}"
  echo "Downloading $unsigned_name..."
  curl -fL --retry 3 -o "$TMP_DIR/$unsigned_name" "$BASE_URL/$unsigned_name"

  echo "Signing $signed_name with your Termux keystore..."
  "$APKSIGNER" sign \
    --ks "$storeFile" \
    --ks-key-alias "$keyAlias" \
    --ks-pass env:SC_STORE_PASS \
    --key-pass env:SC_KEY_PASS \
    --v4-signing-enabled false \
    --out "$OUT_DIR/$signed_name" \
    "$TMP_DIR/$unsigned_name"

  echo "Verifying $signed_name..."
  "$APKSIGNER" verify --print-certs "$OUT_DIR/$signed_name"
done

# Copy to Downloads folder if accessible and writable
DL_DIR=""
if [[ -d "$HOME/storage/downloads" && -w "$HOME/storage/downloads" ]]; then
  DL_DIR="$HOME/storage/downloads"
elif [[ -d "/sdcard/Download" && -w "/sdcard/Download" ]]; then
  DL_DIR="/sdcard/Download"
fi

if [[ -n "$DL_DIR" ]]; then
  cp "$OUT_DIR/ScoreCinema-TV-1.1.2-opt482-signed.apk" "$DL_DIR/"
  cp "$OUT_DIR/ScoreCinema-Mobile-1.1.2-opt482-signed.apk" "$DL_DIR/"
fi

echo ""
echo "Done! Signed APKs saved to:"
echo "  - $OUT_DIR/ScoreCinema-TV-1.1.2-opt482-signed.apk"
echo "  - $OUT_DIR/ScoreCinema-Mobile-1.1.2-opt482-signed.apk"
if [[ -n "$DL_DIR" ]]; then
  echo "And copied to your Downloads folder:"
  echo "  - $DL_DIR/ScoreCinema-TV-1.1.2-opt482-signed.apk"
  echo "  - $DL_DIR/ScoreCinema-Mobile-1.1.2-opt482-signed.apk"
fi
echo "Install them directly over build 481 — no uninstall needed!"
