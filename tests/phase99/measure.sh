#!/usr/bin/env bash
# Run from the Android project root after compiling the tvDebug variant.
set -euo pipefail
classes="${1:-app/build/tmp/kotlin-classes/tvDebug}"
deps="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
classpath="$classes"
for module in org.jetbrains.kotlin/kotlin-stdlib com.squareup.okio/okio-jvm org.json/json; do
    jar=$(find "$deps/$module" -name '*.jar' -print -quit)
    test -n "$jar"
    classpath="$classpath:$jar"
done
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -cp "$classpath" -d "$out" tests/phase99/*.java
for harness in Profile ScreenProfile; do
    java -Xms256m -Xmx512m -cp "$out:$classpath" "$harness"
done
