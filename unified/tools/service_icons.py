"""Resolve service-owned brand artwork references. Artwork stays on the service's host/CDN."""
import json, urllib.parse, pathlib, concurrent.futures, urllib.request, re
from html.parser import HTMLParser
class Links(HTMLParser):
    def __init__(self): super().__init__(); self.tags=[]
    def handle_starttag(self,tag,attrs):
        if tag=='link': self.tags.append(dict(attrs))
def get(url):
    return urllib.request.urlopen(urllib.request.Request(url,headers={'User-Agent':'Mozilla/5.0'}),timeout=12)
p=pathlib.Path(__file__).resolve().parents[1]/'app/src/main/assets/services.json'
data=json.loads(p.read_text())
sites=['www.netflix.com','www.primevideo.com','www.disneyplus.com','www.hbomax.com','tv.apple.com','www.paramountplus.com','www.peacocktv.com','www.starz.com','www.vh1.com','www.aetv.com','www.history.com','www.nationalgeographic.com','www.thezeusnetwork.com','www.discoveryplus.com','www.espn.com']
colors=['961222','15487a','203669','382d8f','303849','103f9c','293238','4c3b49','692458','213541','573d20','473e1d','39264e','173f5e','661c27']
def resolve(spec):
    row,host,color=spec
    base='https://'+host
    row.update(website=base,accent='#'+color)
    try:
        r=get(base); soup=Links(); soup.feed(r.read(2000000).decode(errors='ignore'))
        found=[]
        for link in [x for x in soup.tags if x.get('href')]:
            rel=link.get('rel','').lower()
            if 'icon' in rel and 'mask' not in rel:
                sizes=re.findall(r'\d+',link.get('sizes','')); score=(int(sizes[0]) if sizes else 96 if 'apple' in rel else 32)
                found.append((score,urllib.parse.urljoin(r.url,link['href'])))
        for _,url in sorted(found+[(0,base+'/favicon.ico')],reverse=True):
            if not url.startswith('https://'):continue
            try: x=get(url)
            except OSError: continue
            if (x.headers.get('Content-Type','').startswith('image/') or x.read(4)==b'\x00\x00\x01\x00'):
                row['logo']=url;break
    except (OSError,ValueError): pass
    return row
with concurrent.futures.ThreadPoolExecutor(max_workers=5) as ex: data['services']=list(ex.map(resolve,zip(data['services'],sites,colors)))
p.write_text(json.dumps(data,indent=2)+'\n')
print([(s['label'],bool(s.get('logo'))) for s in data['services']])
