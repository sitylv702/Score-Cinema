#!/usr/bin/env python3
"""Run real GuidePreferences against JVM-only storage and Keystore adapters.

Usage: python3 tests/epg321/preferences/run.py /path/to/toolchain /path/to/output
The toolchain directory must already contain the Kotlin compiler/runtime,
OkHttp/Okio and org.json jars. This script performs no downloads.
"""
from pathlib import Path
import subprocess
import sys

here = Path(__file__).resolve().parent
repo = here.parents[2]
toolchain = Path(sys.argv[1]).resolve()
output = Path(sys.argv[2]).resolve()
output.mkdir(parents=True, exist_ok=True)
classpath = ':'.join(str(p) for p in sorted(toolchain.glob('*.jar')))
assert classpath, 'Provide the existing Kotlin toolchain directory'
production = repo / 'app/src/main/java/com/niteowltv/player/GuidePreferences.kt'
sources = [production, *sorted(here.glob('*.kt'))]
subprocess.run(['java', '-cp', classpath, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
                '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', classpath,
                '-d', str(output), *map(str, sources)], check=True)
subprocess.run(['java', '-cp', str(output) + ':' + classpath,
                'com.niteowltv.player.PreferencesCheckKt'], check=True)
