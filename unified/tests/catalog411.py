"""Offline WebView-asset interaction checks. Isolated local bridge with synthetic titles.
Run with Python Playwright and Chromium. Does not connect to any provider."""
import sys, json, os, mimetypes, time, re
from pathlib import Path
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright
BASE=Path(__file__).resolve().parents[1]/'app/src'
DRAW=BASE.parents[2]/'app/src/main/res/drawable-nodpi'
OUT=Path(os.environ.get('C','/tmp'))
STUB=r'''
const calls=[],keys=[],counts={},saved=new Map(),failedOnce=new Set();
let injectFailure=false;
window.Niteowl={session:()=>'test',tv:()=>TV_FLAG,get:()=>'',set:()=>{},cached:()=>'',cancel:()=>{},
searchKeyboard:(token,flag)=>keys.push(flag),call:(token,n,op,args)=>{
 const a=JSON.parse(args),page=a.page||1,tag=[op,a.id,a.type,a.source||a.provider,a.mode,page,a.extra?.skip].join('|');
 calls.push([op,a]);counts[tag]=(counts[tag]||0)+1;
 const done=(value,ms=1)=>setTimeout(()=>{if(a.viewKey)saved.set(a.viewKey,value);window.onReply(n,{ok:true,value})},ms);
 if(op==='catalogSnapshot')return done(saved.has(a.key)?{data:saved.get(a.key),time:Date.now()}:null);
 if(op==='providers')return done(['maze','tmdb'].map((id,priority)=>({id,enabled:true,hasKey:true,priority})));
 if(op==='addons')return done([{id:'cinema',enabled:true,system:true}]);
 if(op==='manifest')return done({catalogs:['movie','series'].map(type=>({type,id:'top',extra:[{name:'skip'},{name:'search'},{name:'genre',options:['Drama']}]}))});
 if(op==='profileState')return done({choose:false,rows:[]});
 if(op==='providerIds')return done([]);
 if(op==='networks')return done([{id:'testing',label:'Testing'}]);
 if(op==='lineup')return done({services:[]});
 if(op==='language')return done('English');
 if(op==='mazeExplore'&&a.mode==='Factual')return done({shows:[],episodes:[],more:false});
 if(op==='discovery'&&a.mode==='Factual')return done({candidates:[],more:page<3,page:page+1,offset:0});
 if(['catalog','service','discovery','networkCatalog','mazeExplore','lookup','indexSearch'].includes(op)){
  if(injectFailure&&op==='service'&&page===2&&!failedOnce.has(tag)){
   failedOnce.add(tag);return setTimeout(()=>window.onReply(n,{ok:false,error:'Provider timeout'}),10)
  }
  const from=Number(a.extra?.skip||0)+(page-1)*64;
  const owner=a.source||a.owner||a.provider||op;
  const items=Array.from({length:64},(_,i)=>{
   const id=from+i+(owner==='discovery'?32:0)+(owner==='mazeExplore'?12:0);
   return {id:'tt'+id,type:a.type||'series',owner,releaseInfo:'2020',genres:['Drama'],language:'English',name:'Title '+String(id).padStart(4,'0')};
  });
  return done({items,rawCount:from>=128?0:64,next:page+1,more:page<3},65);
 }
 return done(null);
}};
'''
def run(browser,edition,tv):
 width,height=(1920,1080) if tv else (412,892)
 page=browser.new_page(viewport={'width':width,'height':height},has_touch=not tv,is_mobile=not tv)
 page.set_default_timeout(4400)
 errors=[]
 page.on('pageerror',lambda exc:errors.append(str(exc)))
 def intercept(route):
  u=urlparse(route.request.url)
  if u.hostname!='niteowl.invalid':return route.abort()
  path=u.path.lstrip('/')
  file=BASE/'main/assets'/path
  variant=BASE/('tv' if tv else 'mobile')/'assets'/path
  if variant.is_file():file=variant
  if path=='art/edition-elite.jpg':file=DRAW/'refined_home.jpg'
  if path=='art/edition-signature.webp':file=DRAW/'vegas_panorama_hd.webp'
  if not file.is_file():return route.fulfill(status=404,body='')
  data=file.read_bytes()
  if path=='index.html' and edition!='classic':data=data.replace(b'</head>',f'<link id="editionTheme" href="{edition}.css" rel="stylesheet"></head>'.encode())
  return route.fulfill(body=data,content_type=(mimetypes.guess_type(path)[0] or 'application/octet-stream')+('; charset=UTF-8' if path.endswith(('.css','.js','.html')) else ''))
 page.route('**/*',intercept)
 page.add_init_script(STUB.replace('TV_FLAG',str(tv).lower())+';Object.assign(window,{calls,saved,keys,counts,failedOnce});Object.defineProperty(window,"injectFailure",{set(v){injectFailure=v}})')
 page.goto('https://niteowl.invalid/index.html')
 ev=page.evaluate
 def wait(s):
  until=time.monotonic()+6
  while not ev(s):
   if time.monotonic()>until:raise AssertionError(s)
   page.wait_for_timeout(40)
 def tiles():wait("root.querySelectorAll('.virtualGrid .tile').length>1")
 def enter(name,params={}):
  ev('([name,params])=>{window.begin=performance.now();openPage(name,params,true)}',[name,params])
 def art(name):
  wait("!!root.querySelector('.hero')")
  value=ev("""()=>{const h=root.querySelector('.hero');return [getComputedStyle(h).backgroundImage,getComputedStyle(h,'::before').backgroundImage,h.offsetHeight]}""")
  assert {'classic':'art/skyline.webp','signature':'art/edition-signature.webp','elite':'art/edition-elite.jpg'}[name] in str(value),value
  if name!='classic':assert 'art/skyline.webp' not in str(value)
  return value[2]
 def near():
  ev("""()=>{const host=root.querySelector('.virtualGrid'),tile=host.querySelector('button');
   const row=Math.ceil(parseFloat(tile.style.width)*1.5+55);
   main.scrollTop+=host.getBoundingClientRect().bottom-main.getBoundingClientRect().bottom-1.75*row}""")
 def keyboard():
  q=page.locator('#main input').first
  q.focus()
  if tv:
   assert q.evaluate("e=>e.readOnly&&e.inputMode==='none'") and not ev("keys.at(-1)===true")
   page.keyboard.press('ArrowDown')
   assert ev("!!document.activeElement.closest('.virtualGrid')"),ev('document.activeElement.outerHTML.slice(0,100)')
   q.focus();page.keyboard.press('Enter')
   assert q.evaluate("e=>!e.readOnly&&e===document.activeElement") and ev("keys.at(-1)===true")
   page.keyboard.press('Escape')
   assert q.evaluate("e=>e===document.activeElement&&e.readOnly")
   page.keyboard.press('Enter');ev("window.onSearchDismissed()")
   assert q.evaluate("e=>e===document.activeElement&&e.readOnly")
   page.keyboard.press('ArrowDown');assert ev("!!document.activeElement.closest('.virtualGrid')")
  else:
   q.tap()
   assert q.evaluate("e=>!e.readOnly&&e===document.activeElement")
 try:
  wait("typeof route!=='undefined'&&route&&route.name==='Home'")
  page.wait_for_timeout(100)
  errors.clear()
  ev("calls.length=0;saved.clear()")
  enter('Movies');tiles();cold=round(ev('performance.now()-begin'),1)
  h=art(edition);keyboard()
  enter('TV Shows');tiles();art(edition);keyboard()
  enter('Movies');tiles();warm=round(ev('performance.now()-begin'),1)
  assert not ev("calls.some(([op,a])=>op==='catalog'&&a.extra?.skip)")
  page.wait_for_timeout(130);near()
  wait("calls.some(([op,a])=>op==='catalog'&&a.extra?.skip==='64')")
  ev("""()=>{const t=Array.from(root.querySelectorAll('.virtualGrid .tile')).find(n=>n.getBoundingClientRect().top>main.getBoundingClientRect().top);
    t.focus({preventScroll:true});window.mark=t;window.before=main.scrollTop}""")
  page.wait_for_timeout(240)
  assert ev("document.activeElement===mark&&Math.abs(main.scrollTop-before)<3"),ev('[before,main.scrollTop,mark.isConnected,document.activeElement.className]')
  assert ev("calls.filter(([op,a])=>op==='catalog'&&a.extra?.skip==='64').length===1")
  assert ev("root.querySelectorAll('.tile').length<100")
  assert ev("root.textContent.includes('160 titles loaded')"),ev('root.innerText.slice(0,200)')
  for skin in ['elite','signature','classic',edition]:
   ev('skin=>setOwlEdition(skin)',skin);page.wait_for_timeout(100)
   assert art(skin)==h
  for name in ['Reality TV','True Crime']:
   enter(name);tiles();art(edition);keyboard();page.wait_for_timeout(130)
   count=ev("parseInt(root.querySelector('.factualStatus').textContent)")
   assert count>=48
   near();wait(f"parseInt(root.querySelector('.factualStatus').textContent)>{count}")
   assert not ev("/load more|more from tmdb/i.test(root.textContent)")
  for name,args,op in [('Network Shows',{'network':{'id':'abc','label':'ABC'}},'networkCatalog'),('Discovery',{'type':'series','mode':'Genres','genre':'Drama'},'mazeExplore'),('Discovery',{'type':'series','mode':'A–Z'},'discovery'),('Discovery',{'type':'series','mode':'Popular','provider':12},'discovery')]:
   ev("calls.length=0");enter(name,args);tiles();art(edition)
   if name=='Network Shows':keyboard()
   page.wait_for_timeout(150);near()
   wait("calls.some(([op,a])=>op==='"+op+"'&&a.page===2)")
   page.wait_for_timeout(120)
   if args.get('mode')=='A–Z':assert ev("(()=>{const rows=Array.from(root.querySelectorAll('.tile')).sort((a,b)=>a.dataset.index-b.dataset.index).map(t=>t.catalogItem.name);return rows.every((name,n)=>!n||name>rows[n-1])})()")
  ev("injectFailure=true;calls.length=0")
  enter('Browse',{'service':{'id':'stream','label':'Stream'},'type':'movie'})
  tiles();art(edition);near();page.locator('#main button',has_text='Retry').first.click()
  wait("root.innerText.includes('128 titles loaded')")
  assert ev("calls.filter(([op,a])=>op==='service'&&a.page===1).length===1")
  enter('Search',{'query':'Title'});tiles();keyboard()
  if not tv:
   page.set_viewport_size({'width':892,'height':412});page.wait_for_timeout(100);art(edition);tiles()
  assert not errors,errors[:3]
  print(json.dumps(dict(edition=edition,variant='tv' if tv else 'mobile',coldMs=cold,warmMs=warm,height=h,result='PASS')),flush=True)
 except Exception:
  print('FAIL',edition,tv,errors[:4],ev('document.body.innerText.slice(0,320)'),ev("(window.calls||[]).slice(-3).map(([op,a])=>op+' '+a.page)"),flush=True)
  raise
 finally:page.close()
if __name__=='__main__':
 with sync_playwright() as pw:
  browser=pw.chromium.launch(executable_path=os.getenv('CHROME','/usr/bin/chromium'),args=['--no-sandbox','--disable-dev-shm-usage'])
  for skin in ['signature','classic','elite']:
   for tv in [True,False]:run(browser,skin,tv)
  browser.close()
