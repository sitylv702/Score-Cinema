"""Public live checks. Never writes credential values, cookies or configured manifest URLs."""
import csv,io,json,re,urllib.request,urllib.error,pathlib,sys,concurrent.futures
from html.parser import HTMLParser
out=pathlib.Path(sys.argv[1]);out.mkdir(parents=True,exist_ok=True)
def get(u):
 req=urllib.request.Request(u,headers={'User-Agent':'NITEOWL On Demand/1.1 (Android; development verification)','Accept':'*/*'})
 with urllib.request.urlopen(req,timeout=35) as res:return res.read()
cases={'netflix-film':'https://www.netflix.com/tudum/top10/united-states','netflix-tv':'https://www.netflix.com/tudum/top10/united-states/tv','weekly':'https://www.netflix.com/tudum/top10/data/all-weeks-countries.tsv','tvmaze':'https://api.tvmaze.com/search/shows?q=Baddies','cinemeta':'https://v3-cinemeta.strem.io/manifest.json','tmdb':'https://api.themoviedb.org/3/configuration','omdb':'https://www.omdbapi.com/?s=Sintel','watchmode':'https://api.watchmode.com/v1/sources/?regions=US','thetvdb':'https://api4.thetvdb.com/v4/search?query=Sintel','mdblist':'https://api.mdblist.com/imdb/movie/tt1727587','trakt':'https://api.trakt.tv/movies/trending','trakt-spec':'https://developer.trakt.tv/openapi.json','jw-doc':'https://apis.justwatch.com/docs/api/','tvdb-spec':'https://raw.githubusercontent.com/thetvdb/v4-api/main/docs/swagger.yml','mdblist-doc':'https://api.mdblist.com/openapi.json'}
def probe(pair):
 k,u=pair
 try:
  data=get(u);status=200
 except urllib.error.HTTPError as e:data=e.read(3000);status=e.code
 except Exception as e:return k,{'error':type(e).__name__}
 if k=='weekly' and status==200:
  rows=[r for r in csv.DictReader(io.StringIO(data.decode('utf-8-sig')),delimiter='\t') if r['country_iso2']=='US'];day=max(r['week'] for r in rows);rows=[r for r in rows if r['week']==day];(out/'chart-rows.json').write_text(json.dumps(rows));return k,{'http':status,'week':day,'positions':len(rows),'missingEdition':sum(r['season_title'] in ('N/A','') for r in rows)}
 if k in ['netflix-film','netflix-tv','trakt-spec','jw-doc','tvdb-spec','mdblist-doc'] and status==200:(out/(k+'.raw')).write_bytes(data)
 return k,{'http':status,'bytes':len(data)}
with concurrent.futures.ThreadPoolExecutor(4) as pool: result=dict(pool.map(probe,cases.items()))
(out/'endpoints.json').write_text(json.dumps(result,indent=2));print(result)
