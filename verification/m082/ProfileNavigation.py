from playwright.sync_api import sync_playwright
from pathlib import Path
from urllib.parse import urlparse
import os, mimetypes
U,S,D=[Path(os.environ[x])for x in ['U','S','D']]
def check(browser,flavor,w,h):
 tv=flavor=='tv'
 roots=[U/flavor/'assets', U/'main/assets', S/'app/src/main/assets']
 page=browser.new_page(viewport={'width':w,'height':h},has_touch=not tv)
 errors=[];page.set_default_timeout(18000)
 page.on("pageerror",lambda e:errors.append(str(e)))
 def serve(r):
  n=urlparse(r.request.url).path.lstrip('/')
  if not n or '..' in n or urlparse(r.request.url).hostname!='niteowl.invalid':return r.abort()
  for root in roots:
   f=root/n
   if f.is_file():return r.fulfill(path=str(f),content_type=mimetypes.guess_type(n)[0] or 'application/octet-stream')
  return r.abort()
 page.route('**/*',serve)
 page.add_init_script("window.Niteowl={session:()=>'test',tv:()=>%s,get:()=>'',set:()=>{},cached:()=>false,call:()=>{},searchKeyboard:()=>{}}"%str(tv).lower())
 page.goto("https://niteowl.invalid/index.html")
 try:
  state=page.evaluate("""async()=>{const ids=['owl','moon','star','sun','mountain','planet','wave','comet'];
   window.saved={active:'10',remember:true,avatars:ids,rows:['owl','comet','sun','star','mountain'].map((k,i)=>({id:String(10+i),name:['Primary','Viewer two','Family','Sports','Kids'][i],avatar:k}))};
   window.actionsLog=[];window.call=async(op,a)=>{if(op==='profileState')return structuredClone(saved);
    if(op==='profileEdit')Object.assign(saved.rows.find(v=>v.id===a.id),a);
    if(op==='profileAdd')saved.rows.push({...a,id:'15'});
    actionsLog.push([op,a]);return {}};
   document.body.classList.add('choosingProfile');clear(main);window.panel=el('div','page');add(main,panel);await profilePage(panel,{});
   return ids.map(k=>avatarBadge(k).querySelector('img').getAttribute('src'))
  }""")
  assert len(set(state))==7 and state[5]==state[7],state
  page.wait_for_function("()=>Array.from(document.querySelectorAll('.profileCard img')).every(i=>i.naturalWidth>=512)")

  for i in range(11):
   sample=page.evaluate('''async()=>{const button=document.querySelector(".profileTools button")
   if(button.textContent!=="Manage Profiles")throw Error("page state")
   await new Promise(requestAnimationFrame)
   const start=performance.now()
   button.click()
   const images=Array.from(document.querySelectorAll(".profileCard img"))
   if(images.length<5)throw Error("cards")
   const box=document.querySelector(".profileCard").getBoundingClientRect()
   const elapsed=performance.now()-start
   await Promise.all(images.map(el=>el.decode()))
   const back=document.querySelector(".profileTools button")
   if(!box.width||back.textContent!=="Done")throw Error("layout")
   back.click()
   return elapsed}''')
   if i>0:print('NAV',release,flavor,sample,flush=True)
  assert not errors, errors
 finally:page.close()
with sync_playwright() as p:
 browser=p.chromium.launch(executable_path=str(Path(os.environ['W'])/'chromium/headless'),args=['--no-sandbox','--disable-dev-shm-usage','--disable-gpu'])
 for release in ['pre','post','post','pre']:
  S=Path(os.environ['B' if release=='pre' else 'S'])
  U=S/'unified/app/src'
  for args in [('tv',1920,1080),('mobile',412,892)]:check(browser,*args)
 browser.close()
