#!/usr/bin/env python3
"""Optional Shield M08.4.3 check. Requires Python 3, Pillow and authorized adb.
Set connectivity yourself BEFORE each run. For offline, unplug Ethernet and turn
off Wi-Fi first, using USB adb. Keep the Shield awake, unlocked and untouched.
Use the Shield serial from 'adb devices' and a new folder for each run.

python ShieldColdLaunch.py SERIAL connected run1
python ShieldColdLaunch.py SERIAL offline run2

Force-stops this app only. No install, data reset, input or settings changes.
Only the Home header and cards are saved. Review images for correct artwork.
"""
import argparse
import io
import re
import subprocess
import time
from pathlib import Path
from PIL import Image, ImageStat

pkg = 'com.niteowltv.player'
cli = argparse.ArgumentParser(description=__doc__)
cli.add_argument('serial')
cli.add_argument('condition', choices=('connected', 'offline'), help='Condition set by tester')
cli.add_argument('out', type=Path)
args = cli.parse_args()

def adb(*cmd):
    return subprocess.check_output(['adb', '-s', args.serial, *cmd], timeout=25)

def shell(*cmd):
    return adb('shell', *cmd).decode(errors='replace').strip()

def network():
    dump = shell('dumpsys', 'connectivity')
    match = re.search(r'(?im)^\s*Active default network:\s*(\d+|none|null)\s*$', dump)
    status = 'undetermined'
    if match:
        net = match[1]
        if not net.isdigit():
            status = 'no default network'
        elif any('NetworkAgentInfo' in line and re.search(r'\bVALIDATED\b', line)
                 and re.search(r'(?:network\{| - )' + net + r'[}\]]', line) for line in dump.splitlines()):
            status = 'validated default network'
    print('Tester selected', args.condition, '| Android reports', status)
    if (args.condition == 'offline' and status == 'validated default network') or (
            args.condition == 'connected' and status == 'no default network'):
        raise SystemExit('Connectivity conflicts with requested run.')
    if status == 'undetermined':
        print('Connectivity is tester-reported only.')
    return status

def textured(frame, area):
    # 960 x 540 layout units. Ignore labels, card borders and the status bar.
    crop = frame.crop(tuple(round(n * frame.width / 960) for n in area)).convert('L')
    # Contrast plus horizontal detail separates photographs from a vertical gradient.
    contrast = ImageStat.Stat(crop).stddev[0]
    span = crop.width // 40
    pixels = crop.load()
    jumps = [abs(pixels[x, y] - pixels[x+span, y]) for x in range(0, crop.width-span, span)
             for y in range(0, crop.height, max(1, crop.height//24))]
    return contrast > 8 and sum(jumps) / len(jumps) > 2.5

if adb('get-state').strip() != b'device':
    raise SystemExit('Select one authorized device.')
model = shell('getprop', 'ro.product.model').upper()
if (shell('getprop', 'ro.product.manufacturer').upper() != 'NVIDIA' or 'SHIELD' not in model
        or 'android.software.leanback' not in shell('pm', 'list', 'features')):
    raise SystemExit('Expected an NVIDIA Shield.')
details = shell('dumpsys', 'package', pkg)
if not (re.search(r'\bversionCode=460\b', details) and re.search(r'\bversionName=4\.1\.13-M08\.4\.3\s', details)):
    raise SystemExit('Install the Shield M08.4.3 build 460 before running this check.')
network()
args.out.mkdir(parents=True, exist_ok=False)
shell('am', 'force-stop', '--user', 'current', pkg)
if shell('pidof', pkg, '||', 'true'):
    raise SystemExit('Process still present. Stopping the test.')
start = time.monotonic()
result = shell('am', 'start', '--user', 'current', '-a', 'android.intent.action.MAIN',
               '-c', 'android.intent.category.LEANBACK_LAUNCHER', '-n', pkg+'/.MainActivity')
if 'Error' in result or 'Warning' in result:
    raise SystemExit(result)
captures = 0
complete = True
for target in (3, 8, 18):
    time.sleep(max(0, start + target - time.monotonic()))
    state = shell('dumpsys', 'activity', 'activities')
    if not re.search(r'(?im)^.*(?:ResumedActivity|Resumed:|mFocusedActivity).*' + re.escape(pkg) + r'/(?:com\.niteowltv\.player)?\.MainActivity\b', state):
        print(target, 's target skipped. Home not confirmed in foreground.')
        continue
    elapsed = time.monotonic() - start
    frame = Image.open(io.BytesIO(adb('exec-out', 'screencap', '-p')))
    if frame.width < 960 or abs(frame.width / frame.height - 16/9) > 0.02:
        raise SystemExit('Expected a 16:9 landscape Shield display.')
    frame.crop((0, 0, frame.width, round(258*frame.width/960))).save(args.out / f'home-{target}s.png')
    captures += 1
    banner = [(12, 10, 150, 86), (220, 10, 740, 86), (810, 10, 948, 86)]
    found = {'banner': all(textured(frame, area) for area in banner)}
    for index, label in enumerate(('Live TV', 'Sports Center', 'MultiView Pro', 'On Demand')):
        left = 15 + 234.5 * index
        found[label] = textured(frame, (left+12, 140, left+214, 201))
    complete = complete and all(found.values())
    print(f'{elapsed:.2f}s after launch request', found)
network()
print(captures, "of 3 images saved. Review the PNGs for correct artwork. Stats only flag blank areas.")
raise SystemExit(0 if captures == 3 and complete else 1)
