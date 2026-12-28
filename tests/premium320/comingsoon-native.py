"""Compile production ComingSoon.kt against minimal engine fixtures and real dependency jars."""
from pathlib import Path
import subprocess,sys,tempfile
root=Path(__file__).resolve().parents[2]
if len(sys.argv)!=2:
 raise SystemExit('Usage: python3 tests/premium320/comingsoon-native.py /absolute/path/to/kotlin-and-dependency-jars')
libs=Path(sys.argv[1]).resolve()
required=['kotlin-compiler-embeddable-2.3.0.jar','kotlin-stdlib-2.3.0.jar','json-20240303.jar','gson-2.11.0.jar','okhttp-4.12.0.jar','okio-jvm-3.6.0.jar']
for jar in required:
 if not (libs/jar).is_file():raise SystemExit('Missing test dependency: '+jar)
cp=':'.join(str(p) for p in libs.glob('*.jar'))
with tempfile.TemporaryDirectory(prefix='niteowl-coming-tests-') as out:
 subprocess.run(['java','-cp',cp,'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler','-no-stdlib','-no-reflect','-jvm-target','17','-classpath',cp,'-d',out,str(root/'unified/app/src/main/java/com/niteowltv/ondemand/ComingSoon.kt'),str(root/'tests/premium320/comingsoon-fixtures.kt')],check=True)
 subprocess.run(['java','-cp',out+':'+cp,'com.niteowltv.ondemand.Comingsoon_fixturesKt'],check=True)
