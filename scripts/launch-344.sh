#!/usr/bin/env bash
set -euo pipefail
pkg=com.niteowltv.player
run_launch() {
  adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$pkg/.MainActivity" | tr -d '\r' | grep -E '^(Status|LaunchState|TotalTime|WaitTime|Activity):'
}
for v in 3.0.31 3.0.32; do
  if [[ "$v" == 3.0.32 && "${REFERENCE_ONLY:-}" == true ]]; then continue; fi
  echo "Testing $v"
  adb install -r "NiteOwl-Shield-$v.apk"
  adb shell dumpsys package "$pkg" | grep -m1 'versionName=' || true
  run_launch
  sleep 4
  for i in 1 2 3; do
    echo "COLD $i"
    adb shell am force-stop "$pkg"
    run_launch
    sleep 2
    adb shell input keyevent 3
    sleep 1
    echo "RESUME $i"
    run_launch
    sleep 2
  done
  adb exec-out screencap -p > "home-$v.png"
  adb shell dumpsys gfxinfo "$pkg" reset >/dev/null
  adb shell 'for i in 1 2 3 4 5; do input keyevent 21 22 22 21; done'
  sleep 1
  adb shell dumpsys gfxinfo "$pkg" | grep -E 'Total frames rendered|Janky frames|percentile:' || true
  adb shell dumpsys meminfo "$pkg" | grep -E 'TOTAL PSS|TOTAL |Graphics:|Java Heap:' || true
  adb shell dumpsys cpuinfo | grep "$pkg" | head -2 || true
  adb shell pidof "$pkg"
  adb shell am force-stop "$pkg"
done
