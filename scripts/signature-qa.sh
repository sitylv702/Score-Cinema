#!/usr/bin/env bash
# Only the CI emulator and its transient test copies are used for these measurements.
set -euo pipefail
[[ "${GITHUB_ACTIONS:-}" == true && "${RUNNER_ENVIRONMENT:-}" == github-hosted ]]
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]
pkg=com.niteowltv.player
tmp="$(mktemp -d)"
trap 'if [[ -n "${pid:-}" ]]; then kill "$pid" 2>/dev/null || true; fi; rm -rf "$tmp"' EXIT
python3 tests/performance/fixture.py app/src/androidTest/assets/fixture.ts &
pid=$!
adb reverse tcp:18783 tcp:18783
# The probe never receives a production signature. Use the same temporary certificate
# for both test copies. Keep the original signed APKs unchanged.
export NITEOWL_KEYSTORE="$tmp/throwaway.p12" NITEOWL_KEY_ALIAS=emulator
export NITEOWL_STORE_PASSWORD="$(openssl rand -hex 24)"
export NITEOWL_KEY_PASSWORD="$NITEOWL_STORE_PASSWORD"
export NITEOWL_PROBE_OUTPUT="$tmp/bench"
keytool -genkeypair -keystore "$NITEOWL_KEYSTORE" -storepass:env NITEOWL_STORE_PASSWORD \
  -alias emulator -keyalg RSA -keysize 2048 -validity 2 -dname CN=EphemeralFixture
bash tests/performance/build-probe.sh
sign_copy(){
  "$ANDROID_HOME/build-tools/35.0.0/apksigner" sign --ks "$NITEOWL_KEYSTORE" --ks-pass env:NITEOWL_STORE_PASSWORD \
    --v4-signing-enabled false --out "$tmp/$2.apk" "$1"
}
measure(){
  local phase="$1"
  echo "BEGIN $phase"
  adb logcat -b crash -c
  if ! timeout 80 adb shell am instrument -w -e phase "$phase" com.niteowl.bench/.ReleaseProbe > "$tmp/out" 2>&1; then
    echo "Instrument interrupted in $phase"
  fi
  cat "$tmp/out"
  if ! grep -q 'outcome=PASS' "$tmp/out"; then
    echo "INCOMPLETE $phase"
    adb logcat -b crash -d -v raw | grep -E '^([A-Za-z.]+(Exception|Error)|Caused by:|[[:space:]]+at (com\.niteowl|android\.view\.View\.setTag))' | sed -E 's#(https?|rtsp)://[^ ]+#<removed>#g' | head -26 || true
  fi
  adb shell am force-stop "$pkg"
}
device="$1"
new="NiteOwl-$device-4.0.0-Signature-Edition.apk"
old="NiteOwl-$device-3.0.37.apk"
mkdir -p shots
adb shell wm size 720x1280
adb shell wm density 240
if [[ "$device" == Shield ]]; then adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; fi
launch(){
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n "$pkg/.MainActivity"
  sleep 1
}
capture(){
  adb exec-out screencap -p > "shots/$device-$1.png"
}
# Verify both actual signed installers without test hooks.
adb install "$old"
launch
capture stable
adb install -r "$new"
adb shell dumpsys package "$pkg" | grep -m1 'versionName=4.0.0'
launch
capture updated
adb uninstall "$pkg"
adb install "$new"
launch
capture fresh
adb uninstall "$pkg"
echo "Signed upgrade and fresh start $device"
sign_copy "$old" old
sign_copy "$new" new
adb install "$tmp/old.apk"
adb install "$tmp/bench/probe.apk"
measure seed344
measure save346
timings(){
  echo "EDITION $device $1"
  adb shell am force-stop "$pkg"
  launch
  adb shell dumpsys meminfo "$pkg" | grep -E 'TOTAL PSS:|^ *TOTAL ' || true
  adb shell input keyevent KEYCODE_HOME
  sleep 1
  launch
  adb shell am force-stop "$pkg"
  measure remote
}
timings Baseline
if [[ "$device" == Shield ]]; then measure gameday345; measure guide350; measure rail349; measure resource345; fi
measure seed344
adb install -r "$tmp/new.apk"
measure verify344
measure reopen346
measure checkClassic
timings Classic
measure rail349
measure gate350
measure switch400
measure checkSignature
timings Signature
measure rail349
measure gate350
measure screens400
if [[ "$device" == Shield ]]; then
  measure gameday345
  measure guide350
  measure resource345
  measure stall344
  measure ranked345
  measure layouts
else
  measure phone345
fi
measure switchBack400
adb pull "/sdcard/Android/data/$pkg/files/captures/." shots/ || echo "INCOMPLETE screenshots"
measure checkClassic
measure verify344
measure interrupted400
measure checkClassic
echo "FINISHED $device"
