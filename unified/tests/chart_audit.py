"""Compare the two published Tudum pages against the official US chart export captured by provider_inventory.py."""
import concurrent.futures,json,re,sys,urllib.request
from pathlib import Path
out=Path(sys.argv[1])
raw=json.loads((out/'chart-rows.json').read_text())
def clean(s):return '' if (s or '').strip().lower() in ('','n/a','null','-') else s.strip()
def tree(o):
    if isinstance(o,list):
        for v in o:yield from tree(v)
    if isinstance(o,dict):
        if isinstance(o.get('top10Video'),dict) and o.get('top10'):yield o
        else:
            for v in o.values():yield from tree(v)
def decode(s):
    return re.sub(r"\\(u[0-9a-fA-F]{4}|x[0-9a-fA-F]{2}|.)",lambda m:chr(int(m[1][1:],16)) if m[1][0] in 'ux' else {'n':'\n','r':'\r','t':'\t','f':'\f','b':'\b'}.get(m[1],m[1]),s)
rows=[]
for kind,filename in [('Films','netflix-film'),('TV','netflix-tv')]:
    h=(out/(filename+'.raw')).read_text()
    graph=re.search(r"netflix.reactContext.models.graphql = JSON.parse\('(.*?)'\);",h,re.S)[1]
    items=list(tree(json.loads(decode(graph))['data']))
    for row in raw:
        if row['category']!=kind:continue
        rank=int(row['weekly_rank']);name=clean(row['season_title']) or row['show_title'];m=next((j for j in items if j['top10']['weekEndDate']==row['week'] and j['top10']['category']==('MOVIES' if kind=='Films' else 'SERIES') and any(v['countryId']=='US' and v['rank']==rank for v in j.get('countryRanks',[])) and name.lower() in (j['top10Video']['title'].lower(),j['top10Video']['title'].lower().replace(': '+str(j['top10Video'].get('releaseYear'))+' - ',': '))),None)
        pic=''
        if m:
            for k in ('sdpArt','storyArt'):
                art=m['artwork'].get(k) or {}
                pic=next((v['url'] for a in art.values() if isinstance(a,list) for v in a if v.get('url','').startswith('https://dnm.nflximg.net/')),'')
                if pic:break
        rows.append(dict(type=kind,rank=rank,name=name,week=row['week'],officialId=m['top10Video']['videoId'] if m else None,pic=pic))
def probe(row):
    u=row.pop('pic')
    if not u:row['imageHTTP']=None;return
    try:
        with urllib.request.urlopen(urllib.request.Request(u,headers={'User-Agent':'Mozilla/5.0'}),timeout=12) as r:
            row['imageHTTP']=r.status;row['imageType']=r.headers.get_content_type();row['decodableHeader']=r.read(16).startswith((b'\xff\xd8',b'\x89PNG',b'RIFF'))
    except Exception as e:row['imageHTTP']=getattr(e,'code',None)
with concurrent.futures.ThreadPoolExecutor(3) as ex:list(ex.map(probe,rows))
(out/'netflix-audit.json').write_text(json.dumps(rows,indent=2,ensure_ascii=False));print(len(rows),sum(bool(x['officialId']) for x in rows),sum(bool(x.get('decodableHeader')) for x in rows))

