#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
kotlinc "$ROOT/unified/app/src/main/java/com/niteowltv/ondemand/CinemaAutoFailoverPolicy.kt" "$ROOT/tests/cinema-pro/CinemaAutoFailoverChecks.kt" -include-runtime -d "$TMP/auto-failover.jar"
java -jar "$TMP/auto-failover.jar"
