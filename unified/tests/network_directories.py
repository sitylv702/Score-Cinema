"""Verify first pages for the six programming hubs using the same IDs and selectors as Feeds.kt."""
import concurrent.futures,json,subprocess,sys,urllib.request
from pathlib import Path
from tempfile import TemporaryDirectory
targets={'vh1':55,'ae':29,'history':53,'national-geographic':42,'espn':39}
def get(pair):
    slug,n=pair
    field='network_id'
    url=f'https://www.tvmaze.com/shows?Show%5B{field}%5D={n}&Show%5Bsort%5D=1&page=1'
    r={'service':slug,'url':url}
    try:
        with urllib.request.urlopen(urllib.request.Request(url,headers={'User-Agent':'NITEOWL-On-Demand/1.0 (Android; Stremio)'}),timeout=18) as resp: data=resp.read()
        with TemporaryDirectory() as d:
            f=Path(d)/'page.html';f.write_bytes(data)
            output=subprocess.check_output(['java','-cp',sys.argv[1],str(Path(__file__).with_name('DirectoryCheck.java')),str(f)],text=True).splitlines()
        r.update(titles=int(output[0]),hasNext=output[1]=='true',sample=output[2:5])
    except Exception as err:r['error']=type(err).__name__+' '+str(getattr(err,'code',''))
    return r
with concurrent.futures.ThreadPoolExecutor(2) as pool: print(json.dumps(list(pool.map(get,targets.items())),indent=2))

