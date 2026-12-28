#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TASK="$(mktemp -d)"; trap 'rm -rf "$TASK"' EXIT
command -v kotlinc >/dev/null || { echo 'Kotlin compiler unavailable; JVM test deferred to CI Android tests' >&2; exit 2; }
kotlinc "$ROOT/unified/app/src/main/java/com/niteowltv/ondemand/CinemaHealthPolicy.kt" "$ROOT/tests/cinema-pro/CinemaHealthPolicyChecks.kt" -include-runtime -d "$TASK/cinema-tests.jar"
java -jar "$TASK/cinema-tests.jar"
