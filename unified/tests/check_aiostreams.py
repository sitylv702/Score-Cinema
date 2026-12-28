"""New open-film probes. Keep all configured paths and credentials in memory."""
import base64, json, secrets, urllib.parse, urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ORIGIN = "https://aiostreams.elfhosted.com"
def request(url, method="GET", data=None, auth=None):
    headers={"Content-Type":"application/json","User-Agent":"NITEOWL-On-Demand/1.0 (Android; Stremio)"}
    if auth: headers["Authorization"]="Basic "+base64.b64encode(auth.encode()).decode()
    r=urllib.request.Request(url,method=method,headers=headers,data=json.dumps(data).encode() if data is not None else None)
    with urllib.request.urlopen(r,timeout=40) as response: return json.load(response)

def main():
    password=secrets.token_urlsafe(32)
    upstream="https://archive-addon.onrender.com"
    cfg={"addonName":"NiteOwl QA","sortCriteria":{"global":[]},"formatter":{"id":"prism"},"presets":[{"type":"custom","instanceId":"open-films","enabled":True,"options":{"name":"Open film lookup","manifestUrl":upstream+"/manifest.json","timeout":18000}}]}
    created=request(ORIGIN+"/api/v1/user","POST",{"password":password,"config":cfg})["data"]
    fixed=ORIGIN+"/stremio/"+urllib.parse.quote(created["uuid"],safe="")+"/"+urllib.parse.quote(created["encryptedPassword"],safe="")
    out={}
    try:
        mf=request(fixed+"/manifest.json")
        out["manifestResources"]=[r if isinstance(r,str) else r.get("name") for r in mf.get("resources",[])]
        def probe(case):
            title,mid=case
            path="/stream/movie/"+urllib.parse.quote(mid,safe="")+".json"
            ret={"title":title,"resource":"stream","type":"movie","id":mid}
            for key,base in [("directAddon",upstream),("configuredAIOStreams",fixed)]:
                try:
                    rows=request(base+path)["streams"]; results={"returned":len(rows),"directHTTPS":0,"externalPlayback":0,"diagnostics":0,"other":0}
                    for row in rows:
                        target=row.get("url") or row.get("externalUrl") or ""
                        addr=urllib.parse.urlsplit(target)
                        if addr.hostname in {"github.com","discord.com","discord.gg","ko-fi.com","patreon.com"}:results["diagnostics"]+=1
                        elif addr.scheme=="https":results["directHTTPS" if row.get("url") else "externalPlayback"]+=1
                        else:results["other"]+=1
                    ret[key]=results
                except Exception as e:ret[key]={"error":type(e).__name__,"status":getattr(e,"code",None)}
            return ret
        with ThreadPoolExecutor(2) as ex:out["films"]=list(ex.map(probe,[("Sintel","tt1727587"),("Tears of Steel","tt2285752")]))
    finally:
        request(ORIGIN+"/api/v1/user","DELETE",auth=created["uuid"]+":"+password)
        out["testConfigurationRemoved"]=True
    print(json.dumps(out,indent=2))
if __name__=="__main__":main()
