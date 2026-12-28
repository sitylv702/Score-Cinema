"""Run actual Trakt/Calendar Kotlin against controlled transport/store fixtures; no downloads."""
from pathlib import Path
import os
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
location = os.environ.get('NITEOWL_TOOLCHAIN')
if not location:
    raise SystemExit('Set NITEOWL_TOOLCHAIN to the directory containing the pinned Kotlin and JSON test jars.')
libs = Path(location).resolve()
names = (
    'kotlin-compiler-embeddable-2.3.0.jar', 'kotlin-stdlib-2.3.0.jar',
    'kotlin-script-runtime-2.3.0.jar', 'kotlin-reflect-1.6.10.jar',
    'kotlin-daemon-embeddable-2.3.0.jar', 'kotlinx-coroutines-core-jvm-1.8.0.jar',
    'annotations-13.0.jar', 'json-20240303.jar',
)
for name in names:
    if not (libs / name).is_file():
        raise SystemExit('Missing test dependency: ' + name)
classpath = os.pathsep.join(str(libs / name) for name in names)
native = root / 'unified/app/src/main/java/com/niteowltv/ondemand'
provider_source = (native / 'Providers.kt').read_text()
# Compile the exact production error/Retry-After implementation, with a fake transport.
api_status = provider_source[provider_source.index('class ApiStatus('):provider_source.index('class Providers(')]
with tempfile.TemporaryDirectory(prefix='niteowl-trakt-calendar-') as out:
    output = Path(out)
    (output / 'ApiStatus.kt').write_text('package com.niteowltv.ondemand\n' + api_status)
    subprocess.run([
        'java', '-cp', classpath, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
        '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', classpath,
        '-d', out, str(native / 'Trakt.kt'), str(native / 'TraktCalendar.kt'),
        str(output / 'ApiStatus.kt'),
        str(root / 'tests/navigation322/trakt-calendar-fixture.kt'),
        str(root / 'tests/navigation322/trakt-calendar-android-fixture.kt'),
    ], check=True)
    subprocess.run([
        'java', '-cp', out + os.pathsep + classpath,
        'com.niteowltv.ondemand.Trakt_calendar_fixtureKt',
    ], check=True, timeout=60)
