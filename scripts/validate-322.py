#!/usr/bin/env python3
"""Check only the v3.0.22 navigation/calendar release and its preserved baseline."""
import argparse
import ast
import hashlib
import json
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--base', default='HEAD^', help='Actual parent commit, not a reconstructed reference')
parser.add_argument('--commit', help='Check a completed commit instead of the working tree')
args = parser.parse_args()


def require(condition, message):
    if not condition:
        raise SystemExit('Validation failed: ' + message)


def read(name):
    if args.commit:
        return subprocess.check_output(['git', 'show', args.commit + ':' + name], cwd=ROOT).decode()
    return (ROOT / name).read_text()


scope = json.loads(read('tests/navigation322/scope.json'))
allowed = set(scope['modified'] + scope['added'])
require(not any(name.startswith('app/') for name in allowed), 'Live TV / EPG / Guardian must be outside this update')
build = read('unified/app/build.gradle')
require("applicationId 'com.niteowltv.player'" in build, 'original application ID')
require("versionName '3.0.22-beta'; versionCode 322" in build, '3.0.22 version and code')
sign = read('scripts/sign-classic-release.sh')
require("versionCode='322' versionName='3.0.22-beta'" in sign, 'signed APK version assertion')
require('expected=9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837' in sign, 'original signing certificate')
require('NiteOwl-$label-3.0.22-beta.apk' in sign, 'versioned APK names')
workflow = read('.github/workflows/banner-release.yml')
require('on: workflow_dispatch' in workflow, 'existing manual release trigger')
require('NiteOwl-3.0.22-signed' in workflow and 'NiteOwl-3.0.22-ui-checks' in workflow, 'versioned artifacts')
require('platforms;android-35 platforms;android-36 build-tools;35.0.0' in workflow, 'existing SDK configuration')
require('NITEOWL_KEYSTORE_BASE64' in workflow and 'NITEOWL_KEY_ALIAS' in workflow, 'existing signing secrets')
require(workflow.count('bash scripts/build-unified.sh') == 1, 'one release build invocation')
require(workflow.count('bash scripts/sign-classic-release.sh') == 1, 'one signing invocation')

# The previous preservation manifest stays intact. Only this release's explicitly
# allowed source paths are exempt; all unrelated artwork/UI bytes remain checked.
preserved = json.loads(read('tests/epg321/preserved.json'))
for name, expected in preserved.items():
    if name in allowed:
        continue
    if args.commit:
        actual = subprocess.check_output(['git', 'show', args.commit + ':' + name], cwd=ROOT)
    else:
        path = ROOT / name
        require(path.is_file() and not path.is_symlink(), 'missing approved file: ' + name)
        actual = path.read_bytes()
    require(hashlib.sha256(actual).hexdigest() == expected, 'approved file changed: ' + name)

for name, expected in {
    'unified/app/src/tv/assets/tv-cinema.js': '1bebc68bb5ec14313f4ed323907c153395762c09d8fe1c631ad53527c38dc043',
    'unified/app/src/tv/assets/tv-cinema.css': '7701d13cfe7c6eabf9cb897ac57e23f92c270ab4e06f7073a7e6a7ae083e63e0',
}.items():
    require(name not in allowed, 'approved banner cannot be an update target')
    require(hashlib.sha256(read(name).encode()).hexdigest() == expected, 'approved banner bytes: ' + name)

command = ['git', 'diff', '--name-only', args.base]
if args.commit:
    command.append(args.commit)
changed = set(subprocess.check_output(command, cwd=ROOT, text=True).splitlines())
if not args.commit:
    changed.update(subprocess.check_output(
        ['git', 'ls-files', '--others', '--exclude-standard'], cwd=ROOT, text=True).splitlines())
require(not (changed - allowed), 'unrelated source changes: ' + ', '.join(sorted(changed - allowed)))
require(not any(name.startswith('app/') for name in changed), 'EPG / Guardian source differs from actual parent')
for flavor in ('tv', 'mobile'):
    activity = read('unified/app/src/' + flavor + '/java/com/niteowltv/ondemand/MainActivity.kt')
    require('"traktCalendarRead"->engine.trakt.calendarRead(a)' in activity, flavor + ' local calendar bridge')
    require('"traktCalendarRefresh"->engine.trakt.calendarRefresh(a)' in activity, flavor + ' refresh bridge')
    local = re.search(r'private val localReads=setOf\(([^\n]+)\)', activity).group(1)
    require('"traktCalendarRead"' in local and '"traktCalendarRefresh"' not in local, flavor + ' playback-deferred network classification')
    cancellable = re.search(r'private val cancellableReads=setOf\(([^\n]+)\)', activity).group(1)
    require('"traktCalendarRead"' in cancellable and '"traktCalendarRefresh"' in cancellable, flavor + ' calendar cancellation')
for name in sorted(allowed):
    if name.endswith('.py'):
        ast.parse(read(name), filename=name)
for name in ('scripts/build-unified.sh', 'scripts/sign-classic-release.sh'):
    subprocess.run(['bash', '-n'], input=read(name), text=True, check=True)
print('PASS: v3.0.22/code 322, scoped changes, original signer assertions, approved banner, preserved source, both calendar bridges.')
print('Android compilation, connected-account sync and physical device testing require their separate verification steps.')
