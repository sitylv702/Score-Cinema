"""Offline production WebView tests: focus retention, cancellation and paginated search."""
from pathlib import Path
from urllib.parse import urlparse
import os
from playwright.sync_api import sync_playwright
from ui_wait import wait_until
root=Path(__file__).resolve().parents[2]
bridge="""
const values={};window.fixtureCalls=[];window.fixtureCancels=[];window.fixtureOldReplies=[];
window.Niteowl={session:()=>'performance-test',tv:()=>TV_TEST,get:(t,k)=>values[k]||'',set:(t,k,v)=>values[k]=v,cached:()=>'',cancel:(t,n)=>fixtureCancels.push(n),call:(t,n,op,args)=>{
 const a=JSON.parse(args||'{}');fixtureCalls.push({n,op,args:a});let delay=0;
 let v=({lineup:{services:[]},networks:[],profileState:{choose:false,rows:[]},notificationRoute:null,releaseNotification:null,featuredSnapshot:{items:[],fresh:true},providers:[],calendarSources:[],releaseReminders:[]})[op];
 if(op==='addons')v=[{id:'cinema',enabled:true,system:true}];
 if(op==='manifest')v={catalogs:['movie','series'].map(type=>({id:'top',type,extra:[{name:'search'},{name:'skip'}]}))};
 if(op==='indexSearch')v={items:a.page===1?[{id:'tt-cache-'+a.query,type:'movie',name:a.query+' cached result'}]:[],more:false};
 if(op==='catalog'){
  const q=(a.extra||{}).search;delay=q?30:0;
  v={items:q&&!(a.extra||{}).skip?[{id:'tt-'+q+'-'+a.type,type:a.type,name:q+' '+a.type}]:[],rawCount:q&&!(a.extra||{}).skip?1:0};
 }
 if(op==='meta')v={id:a.id,type:a.type,name:'Details fixture',videos:[]};
 const reply=()=>window.onReply(n,{ok:true,value:v===undefined?[]:v});
 if(op==='catalog'&&(a.extra||{}).search==='old')fixtureOldReplies.push(reply);else setTimeout(reply,delay);
}};
"""
with sync_playwright() as driver:
 browser=driver.chromium.launch(executable_path=os.environ.get('TEST_CHROME') or os.environ.get('CHROME_BIN'),args=['--no-sandbox','--disable-dev-shm-usage'])
 for tv,width,height in [(True,1280,720),(False,412,915)]:
  assets={}
  for directory in [root/'unified/app/src/main/assets',root/f'unified/app/src/{"tv" if tv else "mobile"}/assets']:
   assets.update({str(p.relative_to(directory)):p.read_bytes() for p in directory.rglob('*') if p.is_file()})
  page=browser.new_page(viewport={'width':width,'height':height});errors=[];page.on('pageerror',lambda e:errors.append(str(e)))
  def route(req):
   u=urlparse(req.request.url)
   if u.netloc!='fixture.test':req.abort();return
   n=u.path.lstrip('/');req.fulfill(body=assets.get(n,b''),content_type={'html':'text/html','js':'application/javascript','css':'text/css','webp':'image/webp','png':'image/png'}.get(n.rsplit('.',1)[-1],'application/octet-stream'))
  page.route('**/*',route);page.add_init_script(bridge.replace('TV_TEST','true' if tv else 'false'));page.goto('https://fixture.test/index.html')
  wait_until(page,"typeof route!=='undefined'&&route&&route.name==='Home'")
  # Setting appended pages preserves the same focused cell on both platforms.
  dims=page.evaluate("""()=>{
   navTo('Search');const holder=el('div');add(root,holder);window.fixtureGrid=virtualGrid(holder);
   window.fixtureItems=Array.from({length:12000},(_,n)=>({id:'tt-grid-'+n,type:'movie',name:'Grid '+n}));fixtureGrid.set(fixtureItems);
   window.fixtureCell=holder.querySelector('.tile');fixtureCell.focus({preventScroll:true});window.fixtureHolder=holder;
   const before=holder.querySelectorAll('.tile').length;
   fixtureGrid.set(fixtureItems.concat([{id:'tt-extra',type:'movie',name:'Extra'}]));
   return {before,after:holder.querySelectorAll('.tile').length,same:fixtureCell===holder.querySelector('.tile'),focus:document.activeElement===fixtureCell};
  }""")
  assert dims['same'] and dims['focus'],dims
  assert dims['after']==dims['before'] and dims['after']<100,dims
  # Updated item metadata redraws only its cell and keeps focus on the replacement.
  assert page.evaluate("""()=>{const v=fixtureItems.slice();v[0]={...v[0],name:'Updated title'};fixtureGrid.set(v);return document.activeElement===fixtureHolder.querySelector('.tile')&&document.activeElement.textContent.includes('Updated title')}""")
  page.evaluate("fixtureGrid.dispose();fixtureHolder.remove();navTo('Home');navTo('Search')")
  search=page.get_by_role('searchbox',name='Find a movie or TV show')
  search.fill('old');search.press('Enter')
  wait_until(page,"fixtureCalls.some(x=>x.op==='catalog'&&x.args.extra&&x.args.extra.search==='old')")
  search.fill('new')
  wait_until(page,"document.querySelector('#main .empty').textContent==='3 results'")
  # Explicitly deliver obsolete native replies after the new query has completed.
  # This avoids relying on CPU speed or a wall-clock delay to create the race.
  assert page.evaluate('fixtureOldReplies.length')>=1
  page.evaluate('fixtureOldReplies.splice(0).forEach(reply=>reply())')
  labels=page.locator('#main .virtualGrid .caption').all_text_contents()
  assert len(labels)==3 and all('new' in label for label in labels),labels
  assert page.evaluate('fixtureCancels.length')>=1
  assert page.evaluate("fixtureCalls.filter(x=>x.op==='catalog'&&x.args.extra&&x.args.extra.search==='new').length")==4
  # Route disposal cleans lazy observers instead of retaining prior catalog trees.
  counts=[]
  for _ in range(5):
   page.evaluate("navTo('Home');navTo('Search')")
   counts.append(page.evaluate('deferredRows.size'))
  assert max(counts)<=1,counts
  assert not errors,errors
  print(f'PASS {"TV" if tv else "Mobile"}: 12,000-title grid rendered {dims["before"]} cells; append/focus/updated metadata, debounced search, stale cancellation, full paginated results, observer disposal')
  page.close()
 browser.close()
