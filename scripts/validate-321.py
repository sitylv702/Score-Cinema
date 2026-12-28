#!/usr/bin/env python3
"""Focused v3.0.21 source gate; no provider requests, signing credentials or APK compilation."""
import ast
import hashlib
import json
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
def require(condition, message):
    if not condition:
        raise SystemExit('Validation failed: ' + message)
def read(path):
    return (ROOT / path).read_text()

build = read('unified/app/build.gradle')
require("applicationId 'com.niteowltv.player'" in build, 'original application ID')
require("versionName '3.0.21-beta'; versionCode 321" in build, '3.0.21 version and code')
sign = read('scripts/sign-classic-release.sh')
require("versionCode='321' versionName='3.0.21-beta'" in sign, 'signed APK verification version')
require('expected=9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837' in sign, 'original signer check')
require('NiteOwl-$label-3.0.21-beta.apk' in sign, 'APK filenames')
workflow = read('.github/workflows/banner-release.yml')
require('on: workflow_dispatch' in workflow, 'existing manual release trigger')
require('NiteOwl-3.0.21-signed' in workflow and 'NiteOwl-3.0.21-ui-checks' in workflow, 'artifact names')
require('platforms;android-35 platforms;android-36 build-tools;35.0.0' in workflow, 'explicit SDK configuration')
require(not re.search(r'packages:.*(?:^|\s)tools(?:\s|$)', workflow), 'obsolete SDK package')
require('gh release create' not in workflow and 'softprops/action-gh-release' not in workflow, 'private artifact workflow')

preserved = json.loads(read('tests/epg321/preserved.json'))
for name, expected in preserved.items():
    path = ROOT / name
    require(path.is_file() and hashlib.sha256(path.read_bytes()).hexdigest() == expected,
            'approved file changed: ' + name)
for script in ('scripts/build-unified.sh', 'scripts/sign-classic-release.sh'):
    subprocess.run(['bash', '-n', str(ROOT / script)], check=True)
for path in (ROOT / 'tests/epg321').rglob('*.py'):
    ast.parse(path.read_text(), filename=str(path))
print('PASS: v3.0.21/code 321, application/signing identity, manual signed workflow, preserved artwork and On Demand source, source-script syntax.')
print('Android compilation, signed APK verification and physical device testing are separate checks.')
