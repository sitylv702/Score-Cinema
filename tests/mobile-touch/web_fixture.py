"""Focused D-pad layout checks against the assets in the signed APK. Offline test bridge."""
import os, sys, zipfile
from pathlib import Path
from playwright.sync_api import sync_playwright

apk = zipfile.ZipFile(sys.argv[1])
assets = {n[7:]: apk.read(n) for n in apk.namelist() if n.startswith('assets/')}
with sync_playwright() as driver:
 browser = driver.chromium.launch(executable_path=os.environ.get('TEST_CHROME'),args=['--no-sandbox','--disable-dev-shm-usage'])
 for width,height in [(412,915),(915,412)]:
  page = browser.new_page(has_touch=True,is_mobile=True,viewport={'width':width,'height':height})
  page.route('**/*', lambda r: r.fulfill(body=assets.get(r.request.url.rsplit('/',1)[-1],b''),content_type={'html':'text/html','js':'application/javascript','css':'text/css'}.get(r.request.url.split('.')[-1],'image/webp')) if r.request.url.startswith('https://fixture.test/') else r.abort())
  page.add_init_script("""const values={};window.Niteowl={session:()=>'test',tv:()=>false,get:(t,k)=>values[k]||'',set:(t,k,v)=>values[k]=v,cached:()=>'',call:(t,n,op,args)=>{const f=window.rows||[];const v=({lineup:{services:[]},networks:[],profileState:{choose:false,rows:[]},notificationRoute:null,releaseNotification:null,featuredSnapshot:{items:f,fresh:true},addons:[],providers:[],calendarSources:['maze'],calendarRead:{items:f,fresh:true},catalog:{items:[]},charts:{items:[]}})[op];setTimeout(()=>window.onReply(n,{ok:true,value:v===undefined?[]:v}),0)}};""")
  page.goto('https://fixture.test/index.html')
  page.wait_for_function("typeof route!=='undefined' && route && route.name==='Home'")
  page.evaluate("""()=>{window.rows=Array.from({length:14},(_,n)=>({item:{id:'title'+n,type:'movie',name:'Fixture '+n,trailerId:'abcdefghijk',releaseInfo:'2026',position:61000,duration:7200000},day:pacificDay(),kinds:[],eventId:String(n),source:'Fixture'}));openPage('Home',{},true)}""")
  page.wait_for_selector('.featureActions:visible')
  assert page.evaluate("!Owl.tv() && !rail.offsetWidth && document.body.classList.contains('odPhone')")
  page.locator('.featureArrow.next').tap()
  assert page.locator('.featuredCarousel h1').inner_text()=='Fixture 1'
  page.locator('#menu').tap()
  page.locator('[data-name=Settings]').tap()
  setting=page.get_by_label('Poster size',exact=True)
  for option,w in zip(['Compact','Dense','Standard','Balanced','Comfort','Large'],[104,112,120,126,134,140]):
   setting.tap();page.locator('.tvOption').filter(has_text=option).tap()
   assert page.evaluate('tvRemote.posterWidth()')==w
  page.locator('#menu').tap();page.locator('[data-name="Release Calendar"]').tap()
  page.wait_for_selector('.releaseCard')
  page.locator('.releaseCard').first.tap()
  assert page.locator('.releaseCard').first.get_attribute('aria-expanded')=='true'
  page.get_by_label('Release type',exact=True).tap();assert page.locator('.tvPicker').is_visible()
  page.locator('.tvOption').filter(has_text='Movies only').tap()
  assert page.get_by_label('Release type',exact=True).inner_text().strip()=='Movies only'
  page.evaluate("navTo('Home');const strip=el('div','strip');add(root,strip);add(strip,card(rows[0].item),tvRemote.resumeCard(rows[0].item))")
  portrait=page.locator('.strip .tile:not(.tvResume) .photo').last.bounding_box()
  landscape=page.locator('.tvResume .photo').bounding_box()
  assert portrait['width']==140 and abs(portrait['height']/portrait['width']-1.5)<.02
  assert abs(landscape['height']/landscape['width']-9/16)<.02
  assert page.locator('.tvResume .tvRemaining').inner_text()=='1h 59m left'
  assert page.evaluate('document.documentElement.scrollWidth<=window.innerWidth')
  print(f'PASS {width}x{height}: touchscreen banner, menu and Settings; all six persisted width choices; calendar and filter taps; portrait and landscape artwork; remaining-time label')
  page.close()
 browser.close()
