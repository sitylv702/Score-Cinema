#!/usr/bin/env python3
"""Fast source gate for the incremental update. Does not compile/sign or contact providers."""
import ast
import hashlib
import json
import pathlib
import re
import shutil
import subprocess
from html.parser import HTMLParser

ROOT=pathlib.Path(__file__).resolve().parents[1]
def require(value,message):
    if not value:raise SystemExit('Validation failed: '+message)
def read(path):return (ROOT/path).read_text()

build=read('unified/app/build.gradle')
require("applicationId 'com.niteowltv.player'" in build,'package identity')
require("versionName '3.0.20-beta'; versionCode 320" in build,'version metadata')
sign=read('scripts/sign-classic-release.sh')
require("versionCode='320' versionName='3.0.20-beta'" in sign,'APK verification version')
require('expected=9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837' in sign,'original signing certificate')
workflow=read('.github/workflows/banner-release.yml')
require('on: workflow_dispatch' in workflow,'manual release trigger')
require('NiteOwl-3.0.20-signed' in workflow,'release artifact name')
require('platforms;android-35 platforms;android-36 build-tools;35.0.0' in workflow,'explicit Android SDK packages')
require(not re.search(r'packages:.*(?:^|\s)tools(?:\s|$)',workflow),'obsolete SDK tools package')
require('gh release create' not in workflow,'no public publishing')

class References(HTMLParser):
    def __init__(self):super().__init__();self.paths=[]
    def handle_starttag(self,tag,attrs):
        attrs=dict(attrs)
        if tag=='script' and attrs.get('src'):self.paths.append(attrs['src'])
        if tag=='link' and attrs.get('href'):self.paths.append(attrs['href'])

scripts=set()
for flavor in ('tv','mobile'):
    main=ROOT/'unified/app/src/main/assets';specific=ROOT/f'unified/app/src/{flavor}/assets'
    parser=References();parser.feed((specific/'index.html').read_text())
    for name in parser.paths:
        require(not name.startswith(('http:','https:')),'unexpected remote executable asset')
        path=specific/name if (specific/name).is_file() else main/name
        require(path.is_file(),flavor+' missing asset '+name)
        if path.suffix=='.js':scripts.add(path)
    if flavor=='mobile':require('tv-cinema.css' not in parser.paths and 'tv-cinema.js' not in parser.paths,'TV rendering must stay TV-only')
    else:require(parser.paths.index('tv-cinema.css')>parser.paths.index('cinema.css'),'TV cascade order')
    require('comingSoon(p,r)' in (specific/'programming.js' if (specific/'programming.js').exists() else main/'programming.js').read_text(),'dedicated Coming Soon route')
    activity=read(f'unified/app/src/{flavor}/java/com/niteowltv/ondemand/MainActivity.kt')
    require(all('"'+op+'"->engine.comingSoon.' in activity for op in ('comingSources','comingRead','comingPage')),'Coming Soon bridge operations')

# Fixed hashes of approved mobile banner styles. UI behavior is also compared in the browser fixture.
manifest=json.loads(read('tests/premium320/preserved-mobile.json'))
for path,digest in manifest.items():require(hashlib.sha256((ROOT/path).read_bytes()).hexdigest()==digest,'approved mobile banner style changed: '+path)
for path in (ROOT/'tests/premium320').glob('*.py'):ast.parse(path.read_text(),filename=str(path))
node=shutil.which('node')
if node:
    for path in sorted(scripts):subprocess.run([node,'--check',str(path)],check=True,capture_output=True)
    for test in ('calendar-unit.js','comingsoon-model.cjs','performance-unit.js'):
        subprocess.run([node,str(ROOT/'tests/premium320'/test)],cwd=ROOT,check=True)
    print('PASS: JavaScript syntax and focused behavior fixtures.')
else:print('NOTE: Node is unavailable here; JavaScript checks will run in GitHub Actions.')
for script in ('scripts/build-unified.sh','scripts/sign-classic-release.sh'):
    subprocess.run(['bash','-n',str(ROOT/script)],check=True)
print('PASS: 3.0.20/code 320, package/signing expectations, both asset graphs, TV-only rendering, preserved mobile styles, workflow and shell syntax.')
