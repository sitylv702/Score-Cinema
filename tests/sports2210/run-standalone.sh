#!/usr/bin/env bash
# Runs the production pure Kotlin code with only Android-free extracted helper definitions.
# Does not replace Gradle, device tests, or provider checks.
set -euo pipefail
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
export NITEOWL_TEST_TMP="$tmp"
python3 - <<'PY'
from pathlib import Path
import os
p=Path('app/src/main/java/com/niteowltv/player')
out=Path(os.environ['NITEOWL_TEST_TMP'])
g=(p/'GameSchedule.kt').read_text();b=(p/'GameBroadcasts.kt').read_text();q=(p/'QuickSwitch.kt').read_text();catalog=(p/'Catalog.kt').read_text()
# Unchanged scheduling/date and team matching functions are extracted from the source,
# with only their unrelated Android/provider integration omitted.
cal=g[g.index('internal data class Side'):g.index('private fun JSONArray?.objects')]
score=g[g.index('internal object Scoreboards'):g.index('    fun parse(league:String')]+ '\n}\n'
normal=b[b.index('    private val separators='):b.index('    internal fun titleAllowed')]+b[b.index('    internal fun normal'):b.index('    private val sep=')]
teams=b[b.index('    class Teams('):b.index('        fun feed(s:Station)')]+ '\n    }\n'
station=catalog[catalog.index('data class Station('):catalog.index('    internal var directoryKey')].rstrip().removesuffix('{').rstrip()
quick=q[q.index('internal object QuickChannels'):q.index('internal class QuickSwitch')]
(out/'Support.kt').write_text('package com.niteowltv.player\nimport java.util.*\nimport java.text.SimpleDateFormat\nimport kotlin.math.abs\n'+station+'\n'+cal+score+'internal object GameBroadcasts {\n'+normal+teams+'}\n'+quick+'\ninternal object ScheduleDates { fun key(day:Long)=GameCalendar.format(day,"yyyyMMdd") }\ninternal data class HomeEvent(val league:String)\ninternal object SportsCatalog { const val ALL="All Sports";const val DAY="Game Day" }\ninternal const val FIGHT="Fight Night & PPV"\n')
PY
kotlinc -cp app/libs/jsoup-1.24.1.jar "$tmp/Support.kt" \
 app/src/main/java/com/niteowltv/player/{HighlightFreshness,HighlightCatalog,ScheduleSports,FightArtworkPolicy}.kt \
 tests/sports2210/StandaloneChecks.kt -include-runtime -d "$tmp/checks.jar"
java -cp "$tmp/checks.jar:app/libs/jsoup-1.24.1.jar" com.niteowltv.player.StandaloneChecksKt
