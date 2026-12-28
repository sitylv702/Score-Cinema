#!/usr/bin/env bash
# Run on the explicitly selected disposable device. Host and guest use the same package for both flavors.
set -euo pipefail
: "${ADB:=adb}"
package=com.niteowltv.player
target=$package/.MainActivity
"$ADB" shell input keyevent KEYCODE_HOME
for i in 1 2 3 4 5; do
    "$ADB" shell am force-stop "$package"
    echo "cold $i"
    "$ADB" shell am start -W -n "$target"
    pid=$("$ADB" shell pidof "$package" | tr -d '\r')
    "$ADB" shell input keyevent KEYCODE_HOME
    echo "warm $i"
    "$ADB" shell am start -f 0x10008000 -W -n "$target"
    current=$("$ADB" shell pidof "$package" | tr -d '\r')
    test -n "$pid" && test "$pid" = "$current"
    "$ADB" shell input keyevent KEYCODE_HOME
    echo "hot $i"
    "$ADB" shell am start -W -n "$target"
done
