#!/usr/bin/env bash
# Optional, local ADB evidence. Does not install, delete app data, change networks or tune a channel.
# Example: ./device-check.sh SERIAL inspect
set -euo pipefail
serial=${1:?Provide the serial from adb devices}
mode=${2:-inspect}
pkg=com.niteowltv.player
component="$pkg/.MainActivity"
device_shell() { adb -s "$serial" shell "$@"; }
device_shell getprop ro.product.model
device_shell getprop ro.build.version.sdk
device_shell wm size
device_shell dumpsys package "$pkg" | grep -E 'versionCode=|versionName='
case "$mode" in
 inspect) ;;
 cold)
    # Run outside active playback. Stops the app but preserves saved state.
    device_shell am force-stop "$pkg"
    device_shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n "$component"
    ;;
 warm)
    # Put the visible Home screen in the background, then bring back its task.
    device_shell input keyevent KEYCODE_HOME
    device_shell am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n "$component"
    ;;
 *) echo "Choose inspect, cold, or warm" >&2;exit 2;;
esac
device_shell dumpsys meminfo "$pkg" | grep -E 'TOTAL|Native Heap|Java Heap|Graphics|Activities:|Views:|ViewRootImpl:' || true
device_shell dumpsys gfxinfo "$pkg" | grep -Ei 'total frames rendered|janky frames|percentile|missed vsync|slow UI thread|slow bitmap uploads' || true
