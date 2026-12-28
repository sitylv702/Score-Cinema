"""Production WebView assets with an offline bridge: calendar layout, paging and focus."""
from pathlib import Path
from urllib.parse import urlparse
import json, os, tempfile
from playwright.sync_api import sync_playwright
from ui_wait import wait_until
root=Path(__file__).resolve().parents[2]
output=Path(os.environ.get('NITEOWL_TEST_OUTPUT') or tempfile.mkdtemp(prefix='niteowl-calendar-'));output.mkdir(parents=True,exist_ok=True)
bridge="""
const values={};window.calendarCalls=[];window.calendarReplies=[];window.calendarNetworkDelay=10;window.fixtureRows=[];window.fixtureFresh=true;
window.Niteowl={session:()=>'calendar-test',tv:()=>TV_TEST,get:(t,k)=>values[k]||'',set:(t,k,v)=>values[k]=v,cached:()=>'',cancel:()=>{},call:(t,n,op,args)=>{
 const a=JSON.parse(args||'{}');let v=({lineup:{services:[]},networks:[],profileState:{choose:false,rows:[]},notificationRoute:null,releaseNotification:null,featuredSnapshot:{items:[],fresh:true},addons:[],providers:[],catalog:{items:[]},charts:{items:[]},calendarSources:['maze'],releaseReminders:[]})[op];
 if(op==='calendarRead'||op==='calendarPage'){calendarCalls.push({op,args:a});v={fresh:fixtureFresh,items:fixtureRows.filter(x=>x.day===a.day),more:false};}
 if(op==='meta')v={id:a.id,type:a.type,name:'Details fixture',videos:[]};
 setTimeout(()=>{if(op==='calendarRead'||op==='calendarPage')calendarReplies.push({op,args:a});window.onReply(n,{ok:true,value:v===undefined?[]:v});},op==='calendarPage'?calendarNetworkDelay:0);
}};
"""
with sync_playwright() as driver:
 browser=driver.chromium.launch(executable_path=os.environ.get('TEST_CHROME') or os.environ.get('CHROME_BIN'),args=['--no-sandbox','--disable-dev-shm-usage'])
 for tv,width,height in [(True,1280,720),(True,1920,1080),(False,412,915)]:
  assets={}
  for directory in [root/'unified/app/src/main/assets',root/f'unified/app/src/{"tv" if tv else "mobile"}/assets']:
   assets.update({str(p.relative_to(directory)):p.read_bytes() for p in directory.rglob('*') if p.is_file()})
  assert 'calendar-compact.css' in assets['index.html'].decode(),'Production index must load compact calendar styles'
  page=browser.new_page(viewport={'width':width,'height':height})
  errors=[];page.on('pageerror',lambda e: errors.append(str(e)))
  def route(req):
   u=urlparse(req.request.url)
   if u.netloc=='fixture.test':
    n=u.path.lstrip('/');req.fulfill(body=assets.get(n,b''),content_type={'html':'text/html','js':'application/javascript','css':'text/css','webp':'image/webp','png':'image/png'}.get(n.rsplit('.',1)[-1],'application/octet-stream'))
   else:req.abort()
  page.route('**/*',route);page.add_init_script(bridge.replace('TV_TEST','true' if tv else 'false'));page.goto('https://fixture.test/index.html')
  wait_until(page,"typeof route!=='undefined'&&route&&route.name==='Home'")
  page.evaluate("""()=>{window.fixtureRows=Array.from({length:80},(_,n)=>({eventId:'event:'+n,day:pacificDay(),at:Date.now()+n*60000,releaseRegion:'US',regionVerified:true,showType:'Scripted',item:{id:'tt'+n,type:'series',name:'Entertainment '+String(n).padStart(2,'0')},kinds:['Episode'],season:1,number:n+1,channel:'Test Network'}));fixtureRows.push({...fixtureRows[0],eventId:'news',item:{id:'news',type:'series',name:'Morning News'},showType:'News'});navTo('Release Calendar')}""")
  page.wait_for_selector('.releaseListing')
  assert not page.locator('.calendarBoard').is_visible()
  assert page.locator('.calendarWeek .calendarDay').count()==7
  assert page.locator('.releaseListing').count()==16
  assert page.locator('.releaseListing').filter(has_text='Morning News').count()==0
  assert page.evaluate('calendarCalls.filter(x=>x.op==="calendarPage").length')==0
  page.get_by_role('button',name='Choose month or date',exact=True).click()
  assert page.locator('.calendarBoard').is_visible()
  page.locator('.monthDay[aria-pressed=true]').click()
  assert not page.locator('.calendarBoard').is_visible()
  assert page.locator('.calendarWeek .calendarDay').count()==7
  # Existing cached source page is reused by same-date navigation.
  assert page.evaluate('calendarCalls.filter(x=>x.op==="calendarRead").length')==1
  page.evaluate("window.retainedCalendarCard=main.querySelector('.releaseListing');retainedCalendarCard.firstElementChild.focus()")
  page.get_by_role('button',name='Refresh release calendar',exact=True).click()
  wait_until(page,"calendarReplies.filter(x=>x.op==='calendarPage').length===1&&!document.querySelector('.calendarStatus').textContent.includes('Updating')")
  assert page.evaluate('window.retainedCalendarCard===main.querySelector(".releaseListing")')
  assert page.locator('.releaseListing').count()==16
  page.evaluate('main.scrollTop=main.scrollHeight')
  wait_until(page,'document.querySelectorAll(".releaseListing").length>16')
  assert page.locator('.releaseListing').count()<=48
  # Direct click/Enter opens Details, and Back preserves the same calendar DOM.
  page.locator('.releaseListingOpen').first.focus()
  page.keyboard.press('Enter')
  wait_until(page,"route.name==='Details'")
  page.evaluate('back()')
  assert page.evaluate("route.name==='Release Calendar'&&document.activeElement.classList.contains('releaseListingOpen')")
  assert page.evaluate('window.retainedCalendarCard===main.querySelector(".releaseListing")')
  page.locator('.releaseListing .calendarIcon').first.click()
  assert page.get_by_role('button',name='Remind me',exact=True).count()==1
  page.get_by_role('button',name='Close',exact=True).click()
  page.get_by_role('button',name='Calendar filters',exact=True).click()
  assert page.locator('.calendarFilterPanel').is_visible()
  page.get_by_role('button',name='Programming',exact=True).click()
  page.locator('.tvOption').filter(has_text='Include news and daily talk').click()
  page.get_by_role('button',name='Apply',exact=True).click()
  # Filter changes do not re-query a fresh already-loaded day.
  assert page.evaluate('calendarCalls.filter(x=>x.op==="calendarRead").length')==2
  assert '81 releases' in page.locator('.calendarStatus').inner_text()
  page.evaluate('main.scrollTop=0')
  page.wait_for_timeout(80)
  screenshot=output/f'calendar-{width}x{height}.png';page.screenshot(path=str(screenshot))
  dims=page.evaluate("({header:main.querySelector('.sectionHero').getBoundingClientRect().height,entry:main.querySelector('.releaseListing').getBoundingClientRect().height,toolbar:main.querySelector('.calendarDashboard').getBoundingClientRect().height,visible:[...main.querySelectorAll('.releaseListing')].filter(e=>{const r=e.getBoundingClientRect();return r.bottom<innerHeight&&r.top>main.getBoundingClientRect().top}).length})")
  assert dims['header']<=100 and dims['entry']<=115,dims
  assert not errors,errors
  print(f'PASS {"TV" if tv else "Mobile"} {width}x{height}: hidden month, seven dates, 16 initial entries, cached queries reused, direct Details and Back focus, options/reminder, news filter, progressive scroll. Geometry {dims}')
  page.close()
 browser.close()
