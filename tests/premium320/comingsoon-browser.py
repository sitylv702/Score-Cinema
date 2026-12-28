"""Coming Soon production assets, deterministic offline provider bridge. No real API keys or playback."""
from pathlib import Path
from urllib.parse import urlparse
import os, tempfile
from playwright.sync_api import sync_playwright
from ui_wait import wait_until
ROOT=Path(__file__).resolve().parents[2]
OUTPUT=Path(os.environ.get('NITEOWL_TEST_OUTPUT',tempfile.mkdtemp(prefix='niteowl-coming-')));OUTPUT.mkdir(parents=True,exist_ok=True)
BRIDGE=r"""
const values={};window.comingCalls=[];window.fixtureMode='cold';window.fixtureDelay=3;
window.fixtureEvent=(n,type='movie',offset=3)=>({eventId:'coming:'+type+':tmdb:'+n,item:{id:'tmdb:'+n,tmdb:n,type,owner:'tmdb',name:'Fixture '+type+' '+n,poster:'https://fixture.test/poster.svg',upcomingRelease:{day:pacificDay(offset),region:'US',kind:type==='movie'?'Theatrical release':'Series premiere'}},day:pacificDay(offset),verifiedUs:true,region:'US',firstUsRelease:type==='movie',season:type==='series'?1:0,number:type==='series'?1:0,kinds:[type==='movie'?'Theatrical release':'Series premiere'],popularity:n,anticipation:type==='series'?n:0,rankSource:'Trakt anticipation'});
window.Niteowl={session:()=>'coming-test',tv:()=>TV_TEST,get:(t,k)=>values[k]||'',set:(t,k,v)=>values[k]=v,cached:()=>'',cancel:(...a)=>comingCalls.push({op:'cancel'}),call:(t,n,op,args)=>{
 const a=JSON.parse(args||'{}');let v=({lineup:{services:[]},networks:[],profileState:{choose:false,rows:[]},notificationRoute:null,releaseNotification:null,featuredSnapshot:{items:[],fresh:true},addons:[],providers:[],catalog:{items:[],rawCount:0},charts:{items:[]},releaseReminders:[],reminderSave:'Reminder saved'})[op];
 if(op.startsWith('coming'))comingCalls.push({op,args:a});
 if(op==='comingSources')v=fixtureMode==='missing'?[]:[{source:'tmdb-movies',kind:'movie'},{source:'trakt-series',kind:'series'}];
 if(op==='comingRead')v=fixtureMode==='cached'?{items:[fixtureEvent(a.source==='tmdb-movies'?91:92,a.source==='tmdb-movies'?'movie':'series')],fresh:true,more:false}:{items:[],fresh:false};
 if(op==='comingPage'){
  const series=a.source==='trakt-series';const page=a.page||1;
  if(series)v={items:[fixtureEvent(101,'series'),fixtureEvent(102,'series'),{...fixtureEvent(103,'series'),season:2},{...fixtureEvent(104,'series'),region:'GB'}],more:false,fingerprint:'series'};
  else if(page===1)v={items:[],more:true,next:{page:2},fingerprint:'filtered-page-one'};
  else{const start=(page-2)*8;const items=Array.from({length:8},(_,k)=>fixtureEvent(start+k+1));if(page===2)items.push(fixtureEvent(1),{...fixtureEvent(901),verifiedUs:false},fixtureEvent(902,'movie',-1),{...fixtureEvent(903),firstUsRelease:false});v={items,more:page<6,next:{page:page+1},fingerprint:'movies-page-'+page};}
 }
 if(op==='meta')v={id:a.id,type:a.type,owner:'tmdb',name:'Fixture '+a.type+' '+a.id.split(':').pop(),videos:[],trailers:[{site:'YouTube',type:'Trailer',key:'abcdefghijk'}]};
 setTimeout(()=>window.onReply(n,{ok:true,value:v===undefined?[]:v}),op==='comingPage'?fixtureDelay:0);
}};
"""
with sync_playwright() as driver:
 browser=driver.chromium.launch(executable_path=os.environ.get('TEST_CHROME') or os.environ.get('CHROME_BIN'),args=['--no-sandbox','--disable-dev-shm-usage'])
 for tv,width,height in [(True,1920,1080),(False,412,915)]:
  assets={}
  for directory in [ROOT/'unified/app/src/main/assets',ROOT/f'unified/app/src/{"tv" if tv else "mobile"}/assets']:
   assets.update({str(p.relative_to(directory)):p.read_bytes() for p in directory.rglob('*') if p.is_file()})
  assets['poster.svg']=b'<svg xmlns="http://www.w3.org/2000/svg" width="300" height="450"><rect width="300" height="450" fill="#453359"/><circle cx="150" cy="150" r="65" fill="#cbbf9b"/></svg>'
  page=browser.new_page(viewport={'width':width,'height':height})
  errors=[];page.on('pageerror',lambda e: errors.append(str(e)))
  def serve(req):
   u=urlparse(req.request.url)
   if u.netloc!='fixture.test':return req.abort()
   n=u.path.lstrip('/');req.fulfill(body=assets.get(n,b''),content_type={'html':'text/html','js':'application/javascript','css':'text/css','webp':'image/webp','svg':'image/svg+xml'}.get(n.rsplit('.',1)[-1],'application/octet-stream'))
  page.route('**/*',serve);page.add_init_script(BRIDGE.replace('TV_TEST','true' if tv else 'false'));page.goto('https://fixture.test/index.html');wait_until(page,"typeof route!=='undefined'&&route&&route.name==='Home'")
  # Cold discovery must advance past a candidate page that has zero qualifying releases.
  page.evaluate("navTo('Coming Soon')");wait_until(page,"document.querySelectorAll('[data-coming-row=movies] .comingPoster').length>=12")
  assert page.evaluate("comingCalls.some(c=>c.op==='comingPage'&&c.args.page===2)")
  assert page.locator('[data-coming-row=series] .comingPoster').count()==2
  titles=page.locator('[data-coming-row=movies] .caption').all_text_contents()
  assert len(titles)==len(set(titles)) and not any(x in ' '.join(titles) for x in ['901','902','903'])
  art=page.locator('.comingPoster .photo').first.bounding_box();assert abs(art['height']/art['width']-1.5)<0.025,art
  assert page.locator('button').filter(has_text='Load more dates').count()==0
  page.screenshot(path=str(OUTPUT/f'coming-soon-{width}x{height}.png'))
  # Existing focused cards survive incremental source updates and repaint.
  first=page.locator('[data-coming-row=movies] .tile').first;first.focus();page.evaluate("window.savedComingFocus=document.activeElement;document.querySelector('[aria-label=\"Refresh Coming Soon\"]').onclick()")
  wait_until(page,"comingCalls.filter(c=>c.op==='comingPage'&&c.args.source==='tmdb-movies'&&c.args.page===3).length>=2");page.evaluate("()=>new Promise(done=>requestAnimationFrame(()=>requestAnimationFrame(done)))");assert page.evaluate('document.activeElement===savedComingFocus')
  # Enter opens details, Back restores the exact card, and new grid route retains data.
  first.click();wait_until(page,"route.name==='Details'");page.evaluate('back()');wait_until(page,"route.name==='Coming Soon'");assert page.evaluate('document.activeElement===savedComingFocus')
  page.locator('[data-coming-row=movies] .comingOptions').first.click();page.get_by_role('button',name='+ My List',exact=True).click();assert page.get_by_role('button',name='✓ My List',exact=True).count()==1
  assert page.get_by_role('button',name='Remind Me',exact=True).count()==1
  page.get_by_role('button',name='Close',exact=True).click()
  page.locator('[data-coming-row=movies] .viewAll').click();wait_until(page,"route.viewAll===true && document.querySelectorAll('.virtualGrid .tile').length>0")
  page.evaluate("main.scrollTop=main.scrollHeight;main.dispatchEvent(new Event('scroll'))")
  wait_until(page,"comingCalls.some(c=>c.op==='comingPage'&&c.args.page>=4)")
  # Metadata-only results have no watch action in the Coming Soon screen itself.
  assert page.get_by_role('button',name='Watch Now',exact=True).count()==0
  # Cached opening performs no network page calls.
  page.evaluate("fixtureMode='cached';comingCalls=[];openPage('Coming Soon',{},true)")
  page.wait_for_selector('[data-coming-row=movies] .tile');page.wait_for_timeout(80)
  assert not page.evaluate("comingCalls.some(c=>c.op==='comingPage')")
  # Disabled/unconfigured providers get an honest, actionable empty state.
  page.evaluate("fixtureMode='missing';comingCalls=[];openPage('Coming Soon',{},true)")
  wait_until(page,"document.querySelector('.comingStatus').textContent.includes('No Coming Soon source')")
  assert page.get_by_role('button',name='Metadata Providers',exact=True).count()==1
  # In-flight discovery is canceled on leave and cannot continue crawling off-screen.
  page.evaluate("fixtureMode='cold';fixtureDelay=350;comingCalls=[];openPage('Coming Soon',{},true)")
  wait_until(page,"comingCalls.some(c=>c.op==='comingPage')")
  page.evaluate("navTo('Settings')");before=page.evaluate("comingCalls.filter(c=>c.op==='comingPage').length")
  page.wait_for_timeout(450);assert page.evaluate("comingCalls.filter(c=>c.op==='comingPage').length")==before
  assert not errors,errors
  print(f'PASS {"TV" if tv else "Mobile"}: cold/empty-page pagination, verified US filtering, dedup, poster aspect, focus/back, options/watchlist, View All paging, cached no-network, missing providers, leave cancellation')
  page.close()
 browser.close()
