"""Compile production ReleaseCalendar.kt with fixture providers; no network downloads."""
from pathlib import Path
import os
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[2]
location = sys.argv[1] if len(sys.argv) == 2 else os.environ.get('NITEOWL_TEST_TOOLCHAIN')
if len(sys.argv) > 2 or not location:
    raise SystemExit('Usage: NITEOWL_TEST_TOOLCHAIN=/path/to/jars python3 tests/premium320/calendar-native.py [jar-directory]')
libs = Path(location).resolve()
for name in ('kotlin-compiler-embeddable-2.3.0.jar', 'kotlin-stdlib-2.3.0.jar',
             'json-20240303.jar', 'annotations-13.0.jar'):
    if not (libs / name).is_file():
        raise SystemExit('Missing test dependency: ' + name)
jsoup = root / 'app/libs/jsoup-1.24.1.jar'
if not jsoup.is_file():
    raise SystemExit('Missing project dependency: app/libs/jsoup-1.24.1.jar')
classpath = os.pathsep.join(str(p) for p in sorted(libs.glob('*.jar')) + [jsoup])
with tempfile.TemporaryDirectory(prefix='niteowl-calendar-tests-') as out:
    subprocess.run([
        'java', '-cp', classpath, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
        '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-classpath', classpath,
        '-d', out,
        str(root / 'unified/app/src/main/java/com/niteowltv/ondemand/ReleaseCalendar.kt'),
        str(root / 'tests/premium320/calendar-native-fixture.kt'),
    ], check=True)
    subprocess.run([
        'java', '-cp', out + os.pathsep + classpath,
        'com.niteowltv.ondemand.Calendar_native_fixtureKt',
    ], check=True)
