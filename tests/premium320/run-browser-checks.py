"""Run the offline production-asset UI checks once in the existing release build.

Screenshots/logs are private Actions artifacts. The exact Dune: Part Three photograph
is required; other photographs are optional. Downloads stay in temporary test storage
and are never included in either APK or the source patch.
"""
import hashlib
import json
import io
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request
from PIL import Image

root = Path(__file__).resolve().parents[2]
output = root / 'ui-checks'
output.mkdir(exist_ok=True)
environment = os.environ.copy()
chrome = environment.get('TEST_CHROME') or environment.get('CHROME_BIN') or shutil.which('google-chrome') or shutil.which('chromium')
if chrome:
    environment['TEST_CHROME'] = chrome
    environment['CHROME_BIN'] = chrome
environment.setdefault('NITEOWL_BASE_REF', 'HEAD^')
photos = {
    'last-of-us.jpg': 'https://m.media-amazon.com/images/S/pv-target-images/d078709af40fe50466f54abf6e7cbf3a89176cac23ce43517e379693d87f2d88.jpg',
    'dune-part-three.jpg': 'https://image.tmdb.org/t/p/w1280/Ab0xvjvnZIbqKUItfX08jf1qH17.jpg',
}
required_photos = {
    'dune-part-three.jpg': {
        'sha256': '51ba8fb40d26c36961c83ed1401dfabd842731e9ca788c545e866289f8e8d232',
        'size': (1280, 720),
    },
}

def validate_photo(name, data):
    if len(data) > 5_000_000:
        raise ValueError('Artwork exceeds the review size limit')
    digest = hashlib.sha256(data).hexdigest()
    required = required_photos.get(name)
    if required and digest != required['sha256']:
        raise ValueError('Required artwork SHA-256 does not match the reviewed image')
    with Image.open(io.BytesIO(data)) as photo:
        size = photo.size
        if required and size != required['size']:
            raise ValueError('Required artwork must measure 1280 x 720 pixels')
        if photo.width / photo.height < 1.45:
            raise ValueError('A landscape review image is required')
        photo.verify()
    return {'sha256': digest, 'width': size[0], 'height': size[1]}

results = []
with tempfile.TemporaryDirectory(prefix='niteowl-art-review-') as directory:
    artwork = Path(directory)
    downloaded = []
    for name, address in photos.items():
        try:
            request = urllib.request.Request(address, headers={'User-Agent': 'Mozilla/5.0'})
            with urllib.request.urlopen(request, timeout=20) as response:
                data = response.read(5_000_001)
            evidence = validate_photo(name, data)
            (artwork / name).write_bytes(data)
            downloaded.append({'file': name, 'source': address, **evidence})
            if name in required_photos:
                results.append({'test': 'Photographic fixture: ' + name, 'status': 'passed', **evidence})
        except Exception as error:
            results.append({'test': 'Photographic fixture: ' + name,
                            'status': 'failed' if name in required_photos else 'unavailable',
                            'detail': type(error).__name__ + ': ' + str(error)})
    (output / 'photographs.json').write_text(json.dumps(downloaded, indent=2) + '\n')
    for name in required_photos.keys() - {row['file'] for row in downloaded}:
        if not any(row['test'] == 'Photographic fixture: ' + name for row in results):
            results.append({'test': 'Photographic fixture: ' + name, 'status': 'failed', 'detail': 'Required fixture is missing'})
    if any(row['status'] == 'failed' for row in results):
        (output / 'results.json').write_text(json.dumps(results, indent=2) + '\n')
        raise SystemExit('Required photographic fixture failed. Browser checks were not run; APK compilation is blocked.')
    tests = [
        ('banners', ['banners.py', '--art-dir', str(artwork), '--output', str(output / 'banners')]),
        ('calendar', ['calendar-browser.py']),
        ('coming-soon', ['comingsoon-browser.py']),
        ('performance', ['performance-browser.py']),
    ]
    for label, arguments in tests:
        log = output / (label + '.log')
        command = [sys.executable, str(root / 'tests/premium320' / arguments[0]), *arguments[1:]]
        print('Checking ' + label + '…', flush=True)
        with log.open('w') as stream:
            try:
                test_environment = dict(environment, NITEOWL_TEST_OUTPUT=str(output / label))
                run = subprocess.run(command, cwd=root, env=test_environment, stdout=stream, stderr=subprocess.STDOUT, timeout=180)
                status = 'passed' if run.returncode == 0 else 'failed'
            except subprocess.TimeoutExpired:
                stream.write('\nFAILED: UI check exceeded 180 seconds.\n')
                status = 'failed'
        results.append({'test': label, 'status': status, 'log': log.name})
        print(log.read_text(), flush=True)

(output / 'results.json').write_text(json.dumps(results, indent=2) + '\n')
if any(row['status'] == 'failed' for row in results):
    raise SystemExit('UI checks failed. Review the private ui-checks artifact before compiling an APK.')
if len(downloaded) < 2:
    print('NOTE: An optional photographic example was unavailable. The required Dune: Part Three fixture was verified.')
print('PASS: Production-asset browser checks. Physical device approval is still required.')
