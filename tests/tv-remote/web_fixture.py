"""Focused D-pad layout checks against the assets in the signed APK. Offline test bridge."""
import os, sys, zipfile
from pathlib import Path
from playwright.sync_api import sync_playwright

apk = zipfile.ZipFile(sys.argv[1])
assets = {n[7:]: apk.read(n) for n in apk.namelist() if n.startswith('assets/')}
with sync_playwright() as driver:
 browser = driver.chromium.launch(executable_path=os.environ.get('TEST_CHROME'),args=['--no-sandbox','--disable-dev-shm-usage'])
 for width,height in [(800,450),(1280,720)]:
  page = browser.new_page(viewport={'width':width,'height':height})
  page.route('**/*', lambda r: r.fulfill(body=assets.get(r.request.url.rsplit('/',1)[-1],b''),content_type={'html':'text/html','js':'application/javascript','css':'text/css'}.get(r.request.url.split('.')[-1],'image/webp')) if r.request.url.startswith('https://fixture.test/') else r.abort())
  page.add_init_script("""const values={};window.Niteowl={session:()=>'test',tv:()=>true,get:(t,k)=>values[k]||'',set:(t,k,v)=>values[k]=v,cached:()=>'',call:(t,n,op,args)=>{const f=window.rows||[];const v=({lineup:{services:[]},networks:[],profileState:{choose:false,rows:[]},notificationRoute:null,releaseNotification:null,featuredSnapshot:{items:f,fresh:true},addons:[],providers:[],calendarSources:['maze'],calendarRead:{items:f,fresh:true},catalog:{items:[]},charts:{items:[]}})[op];setTimeout(()=>window.onReply(n,{ok:true,value:v===undefined?[]:v}),0)}};""")
  page.goto('https://fixture.test/index.html')
  page.wait_for_function("typeof route!=='undefined' && route && route.name==='Home'")
  page.evaluate("""()=>{window.rows=Array.from({length:14},(_,n)=>({item:{id:'title'+n,type:'movie',name:'Fixture '+n,trailerId:'abcdefghijk',releaseInfo:'2026',position:61000,duration:7200000},day:pacificDay(),kinds:[],eventId:String(n),source:'Fixture'}));openPage('Home',{},true)}""")
  page.wait_for_selector('.featureActions:visible')
  def until(expr):
   for _ in range(120):
    if page.evaluate(expr): return
    page.wait_for_timeout(50)
   raise AssertionError((expr,page.evaluate("[window.skips,window.disco,main.scrollTop,main.scrollHeight,main.clientHeight,document.activeElement.className,main.innerText.slice(-280),document.querySelector('.pageContinuation')&&document.querySelector('.pageContinuation').getBoundingClientRect().top]")))
  def is_active(css): return page.evaluate('(selector)=>document.activeElement.matches(selector)', css)
  def key(k):page.keyboard.press(k)
  def active():return page.evaluate('document.activeElement.textContent')
  def go(name):page.evaluate('name=>navTo(name)',name)
  assert is_active('.featuredCarousel')
  key('ArrowRight'); assert page.locator('.featuredCarousel h1').inner_text()=='Fixture 1'
  key('ArrowDown'); assert active()=='More Info'
  key('ArrowRight'); assert active()=='Watch Trailer'
  key('ArrowRight'); assert 'My List' in active()
  key('ArrowRight'); key('ArrowRight');assert active()=='Remind Me'
  key('ArrowUp');key('ArrowUp');assert is_active('#menu')
  key('Enter');assert is_active('.navitem');key('ArrowRight');assert is_active('.featuredCarousel')
  page.evaluate("window.testExitCount=0;const bridgeCall=Niteowl.call;Niteowl.call=(t,n,op,a)=>{if(op==='exit')testExitCount++;return bridgeCall(t,n,op,a)}")
  page.evaluate('window.drawerOrigin=document.activeElement')
  key('Escape');assert is_active('.navitem.current')
  assert page.evaluate("route.name==='Home' && testExitCount===0")
  key('Escape');assert page.evaluate('testExitCount===0 && !navigationOpen() && document.activeElement===drawerOrigin')
  go('Settings')
  for idx,(size,expected) in enumerate(zip(['Compact','Dense','Standard','Balanced','Comfort','Large'],[104,112,120,126,134,140])):
   page.get_by_label('Poster size',exact=True).focus();key('Enter')
   option=page.locator('.tvOption').filter(has_text=size);option.focus();key('Enter')
   assert is_active('[aria-label="Poster size"]') and page.evaluate('tvRemote.posterWidth()')==expected
   assert page.evaluate("getComputedStyle(document.documentElement).getPropertyValue('--tv-poster-width').trim()")==str(expected)+'px'
   actual=page.evaluate('''()=>{const host=el('div');add(main,host);const strip=el('div','strip'),grid=el('div','grid');add(host,strip,grid);add(strip,card(rows[0].item));add(grid,card(rows[0].item));const v=virtualGrid(host);v.set(rows.map(x=>x.item));const widths=Array.from(host.querySelectorAll('.strip .tile,.grid .tile,.virtualGrid .tile:first-child')).map(x=>x.getBoundingClientRect().width);v.dispose();host.remove();return widths}''')
   assert actual==[expected]*3,(size,actual)

  go('Home')
  page.evaluate("""()=>{const p=section(root,'Fixture shelf'), strip=el('div','strip');add(p,strip);rows.forEach(r=>add(strip,card(r.item)));const sample=tvRemote.resumeCard(rows[0].item);add(strip,sample);strip.firstChild.focus();window.testStrip=strip;}""")
  normal=page.locator('.strip .tile').first.locator('.photo').bounding_box()
  assert abs(normal['height']/normal['width']-1.5)<.02
  resume=page.locator('.tvResume .photo').bounding_box()
  assert abs(resume['height']/resume['width']-9/16)<.02
  assert page.locator('.tvRemaining').inner_text()=='1h 59m left'
  for n in range(17):key('ArrowRight')
  assert is_active('.tvResume')
  assert page.evaluate("testStrip.lastChild.getBoundingClientRect().right <= testStrip.getBoundingClientRect().right-2")
  key('ArrowLeft'); assert is_active('.tile:not(.tvResume)')
  go('Release Calendar');page.wait_for_selector('.releaseCard')
  page.locator('.releaseCard').first.focus();key('ArrowRight')
  assert is_active('.releaseCard') and page.evaluate('document.activeElement.dataset.eventId')!='0'
  key('ArrowDown');assert is_active('.releaseCard')
  key('Enter');assert is_active('.releaseOpen')
  key('ArrowDown');assert is_active('.releaseCommands button')
  key('Escape');assert is_active('.releaseCard[aria-expanded=false]')
  trigger=page.get_by_label('Release type',exact=True);trigger.focus();key('Enter')
  assert page.locator('.tvPicker').is_visible()
  assert page.locator('.tvPicker select').count()==0
  key('Escape');assert is_active('[aria-label="Release type"]')
  # Select a new date in the in-app calendar and return to the originating field.
  page.get_by_label('Select date',exact=True).focus();key('Enter');assert is_active('.tvPicker .monthDay')
  key('Enter');assert is_active('[aria-label="Select date"]')
  # Use the actual Movies catalog, virtual grid and continuation request path.
  page.evaluate("""()=>{
   const base=call;
   window.skips=[];
   call=(op,a={})=>{
    if(op==='addons')return Promise.resolve([{id:'cinema',enabled:true,system:true}]);
    if(op==='manifest')return Promise.resolve({catalogs:[{id:'top',name:'Popular',type:'movie',extra:[{name:'skip'}]}]});
    if(op==='catalog'&&a.id==='top'){
     const skip=+(a.extra.skip||0);skips.push(skip);
     const count=skip<84?42:0,items=Array.from({length:count},(_,n)=>({id:'catalog-'+(skip+n),type:'movie',name:'Catalog '+(skip+n)}));
     return new Promise(resolve=>setTimeout(()=>resolve({items,rawCount:count}),150));
    }
    return base(op,a);
   };navTo('Movies');
  }""")
  page.wait_for_selector('.virtualGrid .tile')
  assert page.evaluate('skips.join()')=='0'
  page.evaluate("main.scrollTop=main.scrollHeight")
  until('skips.includes(42)')
  page.evaluate("window.anchor=document.querySelector('.virtualGrid [data-index=\"41\"]');anchor.focus()")
  key('ArrowDown')
  until("document.querySelector('.empty').textContent.includes('84 titles')")
  assert page.evaluate("skips.join()==='0,42' && anchor.isConnected && document.activeElement===anchor")
  page.evaluate('main.scrollTop=main.scrollHeight')
  until('skips.includes(84)')
  until("!document.querySelector('.pageContinuation')")
  assert page.evaluate("skips.join()==='0,42,84' && !Array.from(main.querySelectorAll('button')).some(b=>b.textContent==='Load more')")
  page.evaluate('window.drawerOrigin=document.activeElement')
  key('Escape');assert is_active('.navitem.current')
  assert page.evaluate("document.activeElement.dataset.name==='Movies'")
  key('Escape');assert page.evaluate('testExitCount===0 && !navigationOpen() && document.activeElement===drawerOrigin')
  # Calendar groups progressively render local cards before requesting further dates.
  page.evaluate("""()=>{window.rows=Array.from({length:36},(_,n)=>({item:{id:'day'+n,name:'Day movie '+n,type:'movie'},eventId:'day'+n,day:pacificDay(),source:'fixture',kinds:[]}));
   const prev=call;call=(op,a)=>op==='calendarRead'?Promise.resolve({items:rows,fresh:true}):prev(op,a);navTo('Release Calendar')}""")
  until("main.querySelectorAll('.releaseCard').length===16")
  page.evaluate('main.scrollTop=main.scrollHeight')
  until("main.querySelectorAll('.releaseCard').length===32")
  page.evaluate('main.scrollTop=main.scrollHeight')
  until("main.querySelectorAll('.releaseCard').length===36 && !main.querySelector('.pageContinuation')")
  # Previously failed pages wait for an explicit retry; repeated provider pages stop.
  page.evaluate("""()=>{const prev=call;window.disco=0;call=(op,a)=>{if(op!=='discovery')return prev(op,a);
   disco++;if(disco===2)return Promise.reject(Error('Fixture offline'));return Promise.resolve({items:rows.map(r=>r.item),more:true})};
   openPage('Discovery',{mode:'Person',type:'movie',person:1,parent:'Movies'})}""")
  until('window.disco===1 && !!main.querySelector(".pageContinuation")')
  page.evaluate('main.scrollTop=main.scrollHeight')
  until('window.disco===2 && !main.querySelector(".pageContinuation")')
  page.locator('#main button').filter(has_text='Retry').click()
  until('window.disco===3 && !main.querySelector(".pageContinuation")')
  # A TV service hub shows calendar entry buttons only, even with releases available.
  page.evaluate("""()=>{const original=call;window.scheduleReads=[];window.fixtureService={id:'fixture',label:'Test Service'};
   call=(op,a)=>{if(['calendarSources','calendarRead','calendarPage'].includes(op)){
    scheduleReads.push(op);return Promise.resolve(op==='calendarSources'?['maze']:{fresh:true,items:[{
     eventId:'episode',item:{id:'show',type:'series',name:'Fixture premiere'},day:a.day,service:'fixture',
     kinds:['Episode','Season premiere'],source:'fixture'}]})}
    if(op==='service')return Promise.resolve({items:[]});return original(op,a)};
  }""")
  for label,kind in [('New episodes','New episodes'),('Season premieres','Season premiere')]:
   page.evaluate("()=>{scheduleReads.length=0;openPage('Hub',{service:fixtureService,parent:'Streaming Services'})}")
   assert page.get_by_role('button',name='Upcoming releases',exact=True).count()==0
   action=page.get_by_role('button',name=label,exact=True)
   action.scroll_into_view_if_needed();action.focus();page.wait_for_timeout(240)
   assert page.evaluate("scheduleReads.length===0 && route.name==='Hub' && !main.querySelector('.releaseCard')")
   key('Enter')
   until("route.name==='Release Calendar' && scheduleReads.includes('calendarRead') && !!main.querySelector('.releaseCard')")
   assert page.evaluate("kind=>route.serviceId==='fixture' && route.range==='Upcoming week' && route.kind===kind",kind)
  # The same opt-in rule applies to network pages, followed shows and the TV release browser.
  page.evaluate("""()=>{window.airingCalls=0;window.followedRequests=0;const prev=call;
   call=(op,a)=>{if(op==='airings')airingCalls++;if(op==='meta'&&a.id==='follow-fixture')followedRequests++;return prev(op,a)};
   write('following',[{id:'follow-fixture',type:'series',name:'Follow fixture'}]);scheduleReads.length=0;
   openPage('Network',{network:{id:'n',label:'Network fixture',categories:[]},parent:'TV Networks'});}""")
  network=page.get_by_role('button',name='New episodes',exact=True);network.focus();page.wait_for_timeout(250)
  assert page.evaluate('!scheduleReads.length')
  key('Enter');until("route.kind==='New episodes' && route.networkId==='n' && scheduleReads.includes('calendarRead')")
  go('Home')
  action=page.get_by_role('button',name='New episodes',exact=True)
  action.scroll_into_view_if_needed();action.focus();page.wait_for_timeout(250)
  assert page.evaluate("followedRequests===0 && route.name==='Home'")
  key('Enter');until("route.name==='Episodes' && followedRequests>0")
  page.evaluate("""()=>{const original=call;call=(op,a)=>op==='manifest'?Promise.resolve({catalogs:[{id:'year',name:'Year',type:'series',extra:[]}]}):original(op,a);navTo('New Release TV Shows')}""")
  premiere=page.get_by_role('button',name='Season premieres',exact=True)
  premiere.focus();page.wait_for_timeout(200)
  assert page.evaluate('airingCalls===0')
  key('Enter');until("route.kind==='Season premiere' && route.name==='Release Calendar'")
  # Exact episode IDs distinguish a partial watch, a completed episode and a fresh one.
  page.evaluate("""()=>{window.show={id:'resume-fixture',type:'series',name:'Resume fixture'};
   window.recordKey='series|resume-fixture|';
   window.videos=['First','Second','Third'].map((title,n)=>({id:'ep'+n,title,season:1,episode:n+1}));
   write('progress:'+recordKey+'ep0',{position:746000,duration:1500000});write('progress:'+recordKey+'ep1',{position:1500000,duration:1500000,finished:true});
   window.plays=[];const prev=call;call=(op,a)=>{if(op==='meta'&&a.id===show.id)return Promise.resolve({...show,videos});
    if(op==='enrich')return Promise.resolve({});if(op==='matchedSources')return Promise.resolve({items:[{name:'Fixture source',provider:'Test',token:'test',instance:'test',full:true}]});
    if(op==='play'){plays.push(a);return Promise.resolve(true)}return prev(op,a)};
   openPage('Details',{item:show,parent:'TV Shows'});
  }""")
  until("document.querySelectorAll('.episodes button').length===3")
  rows=page.locator('.episodes button')
  assert 'Return' in rows.nth(0).inner_text() and '✓ Watched' in rows.nth(1).inner_text() and 'Return' not in rows.nth(2).inner_text()
  for choice,expected in [('Return · 12:26',746000),('Start from beginning',0)]:
   rows.nth(0).focus();key('Enter')
   until("!shade.hidden && dialog.textContent.includes('Return · 12:26')")
   page.get_by_role('button',name=choice,exact=True).click()
   page.get_by_role('button',name='Fixture source',exact=False).click()
   until("shade.hidden")
   assert page.evaluate("([id,time])=>plays.at(-1).entry===recordKey+id && plays.at(-1).start===time",['ep0',expected])
  rows.nth(0).click();key('Escape')
  assert page.evaluate('plays.length===2 && shade.hidden')
  rows.nth(2).click();page.get_by_role('button',name='Fixture source',exact=False).click()
  assert page.evaluate("plays.at(-1).entry===recordKey+'ep2' && plays.at(-1).start===0")
  page.evaluate("""()=>openPage('Details',{item:{...show,episodeId:'ep0',remotePercent:40},autoplay:true})""")
  page.get_by_role('button',name='Start from beginning',exact=True).click()
  until("plays.length===4")
  assert page.evaluate("plays.at(-1).start===0 && !JSON.parse(plays.at(-1).item).remotePercent")
  print(f'PASS {width}x{height}: episode badges, Return at 12:26, restart at zero, cancel, fresh episode and Continue Watching replay')
  print(f'PASS {width}x{height}: service, network, followed-show and new-TV-release schedule visibility')
  print(f'PASS {width}x{height}: service schedule stays closed on scroll and focus, both buttons opens its filtered calendar on OK')
  print(f'PASS {width}x{height}: automatic calendar expansion and controlled recovery from a failed discovery request')
  print(f'PASS {width}x{height}: catalog auto-pagination, concurrent Down, stable poster focus, exhaustion, hidden tabs and two-step exit')
  print(f'PASS {width}x{height}: banner, drawer, six poster widths, ratios, clipping, strip edges, calendar, dropdown and date focus')
  page.close()
 browser.close()
