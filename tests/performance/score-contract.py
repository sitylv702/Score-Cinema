"""Read-only public scoreboard smoke test. Log schema and status, never private data."""
import json
import urllib.request
from datetime import datetime, timezone
from zoneinfo import ZoneInfo
from concurrent.futures import ThreadPoolExecutor

def fetch(url):
    request=urllib.request.Request(url,headers={'Accept':'application/json','User-Agent':'NiteOwlTV/1.0'})
    with urllib.request.urlopen(request,timeout=6) as r:
        return json.load(r)

def check(pair):
    name,url=pair
    try:
        feed=fetch(url)
        if name.startswith("ESPN"):
            games=feed['events']
            game=games[0] if games else {}
            row=game.get("competitions",[{}])[0]
            info=dict(games=len(games),event=game.get("status"),competition=row.get("status"))
        elif name=="NBA":
            games=feed['scoreboard']['games']
            info=dict(games=len(games),columns=list(games[0]) if games else [])
        else:
            games=feed if isinstance(feed,list) else feed.get('games',[])
            row=games[0] if games else {}
            info=dict(games=len(games),columns=list(row),sample={k:row[k] for k in row if k in (
                "status","metadata","date","start_time","time","game_date","home","away","home_score","away_score","quarter","clock")})
        print(name,str(info)[:1200],flush=True)
    except Exception as e:
        print(name,"unavailable",type(e).__name__,getattr(e,"code",""),flush=True)

now=datetime.now(ZoneInfo("America/Los_Angeles"))
date=now.strftime("%Y%m%d")
checks={name:f"https://{host}/apis/site/v2/sports/football/nfl/scoreboard?dates={date}&limit=500" for name,host in [("ESPN","site.api.espn.com"),("ESPN-secondary","site.web.api.espn.com")]}
checks["NBA"]="https://cdn.nba.com/static/json/liveData/scoreboard/todaysScoreboard_00.json"
checks["Score"]="https://api.thescore.com/nfl/events?game_date.in="+now.date().isoformat()
try:
    state=fetch("https://api.sleeper.app/v1/state/nfl")
    year,phase,week=state["season"],state["season_type"],state["week"]
    checks["SleeperSchedule"]=f"https://api.sleeper.app/schedule/nfl/{phase}/{year}/{week}"
    checks["SleeperScores"]=f"https://api.sleeper.com/scores/nfl/{year}/{phase}/{week}"
except Exception as e:
    print("NFL state unavailable",type(e).__name__)
with ThreadPoolExecutor(max_workers=3) as pool:
    list(pool.map(check,checks.items()))
