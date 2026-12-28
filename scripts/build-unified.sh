#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
bash ./gradlew :app:bundleTvReleaseAar :app:bundleMobileReleaseAar
(cd unified && bash ./gradlew :app:assembleTvRelease :app:assembleMobileRelease "$@")
