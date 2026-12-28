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
if [[ "${FOCUSED_350:-}" == true ]]; then
  for variant in Shield Phone; do
    adb install "NiteOwl-$variant-3.0.36.apk"
    adb install -r "NiteOwl-$variant-3.0.37.apk"
    adb shell dumpsys package "$pkg" | grep -m1 'versionName=3.0.37' || exit 1
    adb uninstall "$pkg"
    echo "Upgrade OK $variant"
  done
  adb shell wm size 720x1280
  # Same disposable AVD, fixtures, signing copy and script for each version.
  for v in 3.0.36 3.0.37; do
    echo "Device Shield $v"
    sign_copy "NiteOwl-Shield-$v.apk" "$v"
    adb install -r "$tmp/$v.apk"
    if [[ "$v" == 3.0.36 ]]; then adb install "$tmp/bench/probe.apk"; fi
    adb shell pm clear "$pkg"
    measure seed344
    for state in cold warm; do
      if [[ "$state" == warm ]]; then adb shell input keyevent KEYCODE_HOME; sleep 1; fi
      echo "START350 $state"
      adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n "$pkg/.MainActivity"
      sleep 1
    done
    adb shell am force-stop "$pkg"
    measure remote
    measure gameday345
    measure rail349
    measure resource345
    measure stall344
    measure guide350
    measure ranked345
    if [[ "$v" == 3.0.37 ]]; then measure gate350; fi
  done
  echo "Device Phone 3.0.37"
  sign_copy "NiteOwl-Phone-3.0.37.apk" Phone
  adb install -r "$tmp/Phone.apk"
  adb shell pm clear "$pkg"
  measure seed344
  measure rail349
  measure gate350
  exit 0
fi
if [[ "${PAIRED_SAMPLES:-}" == true ]]; then
  # Alternate the order in pairs. Clear test data between samples, keep the emulated hardware fixed.
  for v in 3.0.31 3.0.32; do sign_copy "NiteOwl-Shield-$v.apk" "$v"; done
  first=true
  order=(3.0.31 3.0.32 3.0.32 3.0.31 3.0.32 3.0.31 3.0.31 3.0.32)
  if [[ "${CHECK_VARIANCE:-}" == true ]]; then
    # Twelve adjacent matched pairs. Six start with the new build. No rebuild, no general suite.
    order=("${order[@]}" 3.0.32 3.0.31 3.0.31 3.0.32 3.0.31 3.0.32 3.0.32 3.0.31 "${order[@]}")
  fi
  for v in "${order[@]}"; do
    echo "Fixture $v"
    if [[ "$first" == false ]]; then adb uninstall "$pkg"; fi
    adb install "$tmp/$v.apk"
    if [[ "$first" == true ]]; then adb install "$tmp/bench/probe.apk"; first=false; fi
    measure seed344
    measure gameday345
    if [[ "${CHECK_VARIANCE:-}" == true ]]; then
      measure frameWindow345
    else
      measure resource345
      measure frames
    fi
  done
  exit 0
fi
if [[ "${DEVICE_CHECKS:-}" == true ]]; then
  for variant in Shield Phone; do
    echo "Device $variant"
    sign_copy "NiteOwl-$variant-3.0.32.apk" "$variant"
    adb install -r "$tmp/$variant.apk"
    if [[ "$variant" == Shield ]]; then
      adb install "$tmp/bench/probe.apk"
      measure ranked345
    else
      adb shell pm clear "$pkg"
      measure seed344
      measure phone345
    fi
  done
  exit 0
fi
# The preceding signed upgrade and launch checks already finished on this disposable AVD.
adb uninstall "$pkg"
for v in 3.0.31 3.0.32; do
  if [[ "$v" == 3.0.32 && "${REFERENCE_ONLY:-}" == true ]]; then continue; fi
  sign_copy "NiteOwl-Shield-$v.apk" "$v"
  echo "Fixture $v"
  adb install -r "$tmp/$v.apk"
  if [[ "$v" == 3.0.31 ]]; then
    adb install "$tmp/bench/probe.apk"
    measure seed344
  else
    measure verify344
  fi
  measure remote
  if [[ "$v" == 3.0.32 ]]; then measure migrate345; fi
  measure frames
  measure stall344
  measure resource345
  measure gameday345
  measure color345
  if [[ "$v" == 3.0.32 ]]; then measure director345; measure rail345; else measure legacy345; fi
done
