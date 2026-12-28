"""Read the shipped US catalog IDs and sample its live discovery pages. No private add-on configuration used."""
import base64,csv,json,urllib.parse,urllib.request,concurrent.futures,re,sys
from html.parser import HTMLParser
from pathlib import Path
root=Path(__file__).resolve().parents[1];out=Path(sys.argv[1])
code={'netflix':'nfx','prime-video':'amp','disney-plus':'dnp','hbo-max':'hbm','apple-tv-plus':'atp','paramount-plus':'pmp','peacock':'pcp','starz':'stz','discovery-plus':'dpe'}
network={'vh1':55,'ae':29,'history':53,'national-geographic':42,'espn':39}
cfg=urllib.parse.quote(base64.b64encode(b'nfx,amp,dnp,hbm,atp,pmp,pcp,stz,dpe::US:1:0:0:').decode(),safe='')
base='https://7a82163c306e-stremio-netflix-catalog-addon.baby-beamup.club/'+cfg
def fetch(url):
    r=urllib.request.Request(url,headers={'User-Agent':'Mozilla/5.0 (NITEOWL 1.1 development compatibility)'})
    with urllib.request.urlopen(r,timeout=17) as v:return v.read()
class Shows(HTMLParser):
    def __init__(self):super().__init__();self.ids=set();self.depth=0
    def handle_starttag(self,tag,pairs):
        a=dict(pairs)
        if tag=='a' and re.fullmatch('/shows/[0-9]+/[^/?#]+',a.get('href','')):self.ids.add(a['href'].split('/')[2])
def probe(s):
    id=s['id'];row={'service':s['label'],'id':id}
    if id in network:
        field='network_id'
        page='https://www.tvmaze.com/shows?'+urllib.parse.urlencode({'Show['+field+']':network[id],'Show[sort]':1,'page':1})
        try:
            data=fetch(page);h=Shows();h.feed(data.decode());row['linkedShowIDs']=len(h.ids);row['directory']='US network programming'
        except Exception as e:row['directoryError']=type(e).__name__
    else:
        for t in ('movie','series'):
            if id=='discovery-plus' and t=='movie':continue
            try:
                j=json.loads(fetch(base+'/catalog/'+t+'/'+code[id]+'.json'));row[t]=len({v['id'] for v in j['metas'] if v.get('id') and v.get('name')})
            except Exception as e:row[t+'Error']=type(e).__name__
    return row
services=json.loads((root/'app/src/main/assets/services.json').read_text())['services']
with concurrent.futures.ThreadPoolExecutor(3) as pool:rows=list(pool.map(probe,services))
(out/'services-live.json').write_text(json.dumps(rows,indent=2));print(len(rows))

