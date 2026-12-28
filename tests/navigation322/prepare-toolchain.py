#!/usr/bin/env python3
"""Fetch the already-used JVM fixture toolchain, with exact byte checks, for CI only."""
from concurrent.futures import ThreadPoolExecutor
import hashlib
import os
from pathlib import Path
import sys
import urllib.request

ARTIFACTS = (
    ('org/jetbrains/kotlin/kotlin-compiler-embeddable/2.3.0', 'kotlin-compiler-embeddable-2.3.0.jar', '8dbd882fa58c3d17e683a27390288315f8b490f8e3e3b1be4dc3e280d37e285a', 57669576),
    ('org/jetbrains/kotlin/kotlin-stdlib/2.3.0', 'kotlin-stdlib-2.3.0.jar', '887587c91713250ad52fe14ad9166d042c33835049890e9437f355ffc5a195b1', 1796996),
    ('org/jetbrains/kotlin/kotlin-script-runtime/2.3.0', 'kotlin-script-runtime-2.3.0.jar', 'db826961371d6605318d9c4e4bfcdbfac94c3a0892cdcabd55224870fead57f1', 44940),
    ('org/jetbrains/kotlin/kotlin-reflect/1.6.10', 'kotlin-reflect-1.6.10.jar', '3277ac102ae17aad10a55abec75ff5696c8d109790396434b496e75087854203', 3038560),
    ('org/jetbrains/kotlin/kotlin-daemon-embeddable/2.3.0', 'kotlin-daemon-embeddable-2.3.0.jar', '39bcb02d8c293aa678554c8b49d7ff84657021709283c6186e3a40806af9bd10', 348228),
    ('org/jetbrains/kotlinx/kotlinx-coroutines-core-jvm/1.8.0', 'kotlinx-coroutines-core-jvm-1.8.0.jar', '9860906a1937490bf5f3b06d2f0e10ef451e65b95b269f22daf68a3d1f5065c5', 1548360),
    ('org/jetbrains/annotations/13.0', 'annotations-13.0.jar', 'ace2a10dc8e2d5fd34925ecac03e4988b2c0f851650c94b8cef49ba1bd111478', 17536),
    ('org/json/json/20240303', 'json-20240303.jar', '3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed', 78332),
)


def main():
    destination = Path(os.environ.get('NITEOWL_TOOLCHAIN') or (sys.argv[1] if len(sys.argv) > 1 else ''))
    if not str(destination) or str(destination) == '.':
        raise SystemExit('Set NITEOWL_TOOLCHAIN to a temporary fixture-tool directory.')
    destination.mkdir(parents=True, exist_ok=True)

    def prepare(record):
        group, name, expected, size = record
        path = destination / name
        if path.is_file() and not path.is_symlink() and path.stat().st_size == size and hashlib.sha256(path.read_bytes()).hexdigest() == expected:
            return name
        if path.exists():
            raise SystemExit('Existing fixture tool has unexpected bytes: ' + name)
        request = urllib.request.Request('https://repo.maven.apache.org/maven2/' + group + '/' + name,
                                         headers={'User-Agent': 'NITEOWL-3.0.22-fixture-check'})
        with urllib.request.urlopen(request, timeout=45) as response:
            data = response.read(size + 1)
        if len(data) != size or hashlib.sha256(data).hexdigest() != expected:
            raise SystemExit('Fixture tool checksum mismatch: ' + name)
        temporary = path.with_name(name + '.partial')
        temporary.write_bytes(data)
        temporary.replace(path)
        return name

    with ThreadPoolExecutor(max_workers=4) as pool:
        for name in pool.map(prepare, ARTIFACTS):
            print('Verified fixture tool: ' + name)


if __name__ == '__main__':
    main()
