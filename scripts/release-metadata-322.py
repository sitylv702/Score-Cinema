#!/usr/bin/env python3
"""Record the exact Git commit and independently verify both signed release APKs."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'signed-apks'
TOOLS = Path(os.environ['ANDROID_HOME']) / 'build-tools/35.0.0'
CERT = '9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837'
source = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
if not re.fullmatch(r'[0-9a-f]{40}', source):
    raise SystemExit('Cannot identify release source commit')
rows = []
for label, flavor in (('Shield', 'tv'), ('Phone', 'mobile')):
    name = 'NiteOwl-' + label + '-3.0.22-beta.apk'
    path = OUTPUT / name
    verification = subprocess.check_output([str(TOOLS / 'apksigner'), 'verify', '--verbose', '--print-certs', str(path)], text=True)
    expected = 'Signer #1 certificate SHA-256 digest: ' + CERT
    if expected not in verification.splitlines():
        raise SystemExit('Original certificate mismatch: ' + name)
    badging = subprocess.check_output([str(TOOLS / 'aapt'), 'dump', 'badging', str(path)], text=True)
    if "package: name='com.niteowltv.player' versionCode='322' versionName='3.0.22-beta'" not in badging:
        raise SystemExit('Package/version mismatch: ' + name)
    if 'application-debuggable' in badging or 'application-testOnly' in badging:
        raise SystemExit('Non-release APK: ' + name)
    rows.append({'file': name, 'flavor': flavor, 'bytes': path.stat().st_size,
                 'package': 'com.niteowltv.player', 'version_name': '3.0.22-beta', 'version_code': 322,
                 'sha256': hashlib.sha256(path.read_bytes()).hexdigest(),
                 'signer_sha256': CERT, 'signature_verified': True})
repository = os.environ.get('GITHUB_REPOSITORY', '')
if repository != 'sitylv702/Private-project':
    raise SystemExit('Unexpected release source repository')
report = {'schema_version': 1, 'version_name': '3.0.22-beta', 'version_code': 322,
          'source_repository': repository, 'source_commit': source,
          'source_tree': subprocess.check_output(['git', 'rev-parse', 'HEAD^{tree}'], cwd=ROOT, text=True).strip(),
          'workflow_run_id': os.environ.get('GITHUB_RUN_ID'), 'apks': rows,
          'physical_device_testing': 'pending', 'connected_trakt_account_testing': 'pending'}
OUTPUT.mkdir(exist_ok=True)
(OUTPUT / 'release-metadata.json').write_text(json.dumps(report, indent=2) + '\n')
print(json.dumps(report, indent=2))
