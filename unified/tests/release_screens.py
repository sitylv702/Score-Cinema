"""Accessibility and launcher smoke test on an isolated Android emulator. No private add-on configuration required."""
import json, os,re,subprocess,sys,time,xml.etree.ElementTree as ET
from pathlib import Path
out=Path(os.environ['QA_OUTPUT'])
flavor=sys.argv[1]
def adb(*args):
    return subprocess.check_output(['adb',*args],timeout=35)
def shell(*args):return adb('shell',*args).decode(errors='replace')
def snapshot(name): (out/(flavor+'-'+name+'.png')).write_bytes(adb('exec-out','screencap','-p'))
def dump():
    shell('uiautomator','dump','/sdcard/niteowl-qa.xml')
    return ET.fromstring(shell('cat','/sdcard/niteowl-qa.xml'))
def labels(tree):
    return [(n.get('text','') or n.get('content-desc',''),n.get('bounds','')) for n in tree.iter('node')]
def tap(tree,text,side=False):
    rows=[(name,bounds) for name,bounds in labels(tree) if text.lower() in name.lower()]
    for name,bb in rows:
        b=[int(v) for v in re.findall(r'\d+',bb)]
        if len(b)!=4:continue
        x,y=(b[0]+b[2])//2,(b[1]+b[3])//2
        if side and x>230:continue
        shell('input','tap',str(x),str(y));return True
    return False
def go_menu():
    if flavor=='Mobile':
        t=dump()
        if not tap(t,'Navigation'):shell('input','tap','27','48')
        time.sleep(0.7)
result={'flavor':flavor}
time.sleep(7);t=dump();names=[x[0] for x in labels(t) if x[0]]
result['homeWatchNow']=any('Watch Now' in s for s in names);result['homeNodeCount']=len(names);snapshot('Home')
go_menu();t=dump();result['serviceNavigation']=tap(t,'Streaming Services',True)
time.sleep(6);t=dump();names=[x[0] for x in labels(t) if x[0]]
result['seenServices']=[s for s in ['Netflix','Prime Video','Disney+','HBO Max','Apple TV+','Paramount+','Peacock','STARZ','Discovery+'] if any(s.lower() in x.lower() for x in names)]
snapshot('Services')
if flavor=='TV':
    if tap(t):
        time.sleep(7);t=dump();result['zeusTitles']=[x for x,b in labels(t) if any(w in x.lower() for w in ('baddies','cabaret','bad boys'))][:6]
        if result['zeusTitles']:snapshot('Zeus-Hub')
    shell('input','keyevent','4')
(out/(flavor+'-release-smoke.json')).write_text(json.dumps(result,indent=2))

