"""Offline production assets: v3.0.22 drawer/menu and personal Trakt Calendar.

Run in the existing GitHub Actions browser gate. This script was not run in the
local environment, where browser execution is unavailable.
"""
import json
import os
from pathlib import Path
import shutil
import tempfile
from urllib.parse import urlparse
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parents[2]
OUTPUT = Path(os.environ.get('NITEOWL_TEST_OUTPUT') or tempfile.mkdtemp(prefix='niteowl-navigation322-'))
OUTPUT.mkdir(parents=True, exist_ok=True)
EXPECTED = ['Home', 'Search', 'Trakt', 'Continue Watching', 'Movies', 'TV Shows',
            'New Release Movies', 'New Release TV Shows', 'Coming Soon', 'Release Calendar',
            'Streaming Services', 'TV Networks', 'Favorites', 'Settings', 'Profiles']
BRIDGE = r"""
const values={};window.fixtureCalls=[];window.fixtureCancels=[];window.fixtureHeld=[];
window.fixtureMode='fresh';window.fixtureConnected=true;window.fixtureAccount='viewer-a';window.fixtureLabel='Personal show';window.fixtureExits=0;
function fixtureDay(day,n){const d=new Date(day+'T12:00:00Z');d.setUTCDate(d.getUTCDate()+n);return d.toISOString().slice(0,10)}
function fixtureCalendar(a){
 const items=fixtureConnected&&fixtureMode!=='empty'?Array.from({length:3},(_,n)=>{
  const day=fixtureDay(a.day,a.days===1?0:n*3);
  return {eventId:fixtureAccount+':episode:'+n,day,at:Date.parse(day+'T19:00:00Z'),season:2,number:n+1,
   title:'Episode '+(n+1),channel:'Example channel',source:'Trakt',watchedState:['watched','unwatched','unknown'][n],
   item:{id:'tt-example-'+n,type:'series',name:fixtureLabel+' '+(n+1),poster:'https://fixture.test/poster.svg'}};
 }):[];
 return {connected:fixtureConnected,account:fixtureConnected?fixtureAccount:'',accountName:fixtureConnected?'Calendar viewer':'',
  day:a.day,days:a.days,timeZone:'America/Los_Angeles',items,savedAt:Date.now()-1000,
  fresh:fixtureMode==='fresh'||fixtureMode==='empty',stale:fixtureMode!=='fresh',refreshing:false,retryAt:0};
}
window.Niteowl={session:()=>'navigation-322-test',tv:()=>TV_TEST,get:(t,k)=>values[k]||'',set:(t,k,v)=>values[k]=v,cached:()=>'',
 cancel:(t,n)=>fixtureCancels.push(n),call:(t,n,op,args)=>{
 const a=JSON.parse(args||'{}');fixtureCalls.push({n,op,args:a});
 let v=({lineup:{services:[]},networks:[],profileState:{choose:false,rows:[]},notificationRoute:null,releaseNotification:null,
  featuredSnapshot:{items:[],fresh:true},addons:[],providers:[],catalog:{items:[]},charts:{items:[]},calendarSources:[],
  releaseReminders:[],traktRows:[],traktStatus:{connected:fixtureConnected,account:'Calendar viewer',mode:'Development',last:1}})[op];
 if(op==='traktCalendarRead'||op==='traktCalendarRefresh')v=fixtureCalendar(a);
 if(op==='traktCalendarRefresh'&&fixtureMode==='error'){
  setTimeout(()=>onReply(n,{ok:false,error:'Trakt is temporarily unavailable.'}),0);return;
 }
 if(op==='meta')v={id:a.id,type:'series',name:'Episode details',videos:[{id:'provider-episode',season:2,episode:1,title:'Episode one'}]};
 if(op==='enrich')v={};
 if(op==='exit')fixtureExits++;
 const reply=()=>onReply(n,{ok:true,value:v===undefined?[]:v});
 if(op==='traktCalendarRefresh'&&fixtureMode==='hold')fixtureHeld.push(reply);else setTimeout(reply,0);
 }};
"""


def wait(page, expression):
    page.wait_for_function(expression, timeout=15000)


results = []
with sync_playwright() as driver:
    browser = driver.chromium.launch(
        executable_path=(os.environ.get('TEST_CHROME') or os.environ.get('CHROME_BIN')
                         or shutil.which('google-chrome') or shutil.which('chromium')),
        args=['--no-sandbox', '--disable-dev-shm-usage'])
    for television, width, height in [(True, 1280, 720), (True, 1920, 1080), (False, 412, 915)]:
        assets = {}
        for folder in [ROOT / 'unified/app/src/main/assets',
                       ROOT / f'unified/app/src/{"tv" if television else "mobile"}/assets']:
            assets.update({str(p.relative_to(folder)): p.read_bytes() for p in folder.rglob('*') if p.is_file()})
        html = assets['index.html'].decode()
        assert 'trakt-calendar.js' in html and 'trakt-calendar.css' in html
        context = browser.new_context(viewport={'width': width, 'height': height}, timezone_id='Asia/Tokyo', bypass_csp=True)
        page = context.new_page()
        errors = []
        page.on('pageerror', lambda error: errors.append(str(error)))

        def serve(request):
            parsed = urlparse(request.request.url)
            if parsed.netloc != 'fixture.test':
                request.abort()
                return
            name = parsed.path.lstrip('/')
            if name == 'poster.svg':
                request.fulfill(content_type='image/svg+xml', body='<svg xmlns="http://www.w3.org/2000/svg" width="120" height="180"><rect width="120" height="180" fill="#534269"/></svg>')
                return
            mime = {'html': 'text/html', 'js': 'application/javascript', 'css': 'text/css',
                    'webp': 'image/webp', 'png': 'image/png', 'svg': 'image/svg+xml'}
            request.fulfill(body=assets.get(name, b''), content_type=mime.get(name.rsplit('.', 1)[-1], 'application/octet-stream'))

        page.route('**/*', serve)
        page.add_init_script(BRIDGE.replace('TV_TEST', 'true' if television else 'false'))
        page.goto('https://fixture.test/index.html')
        wait(page, "typeof route!=='undefined'&&route&&route.name==='Home'")
        assert page.locator('#nav .navitem').evaluate_all('(nodes)=>nodes.map(n=>n.dataset.name)') == EXPECTED
        if television:
            page.evaluate("window.homeOrigin=document.activeElement")
            page.keyboard.press('Escape')
            assert page.evaluate("navigationOpen()&&document.activeElement.dataset.name==='Home'&&fixtureExits===0")
            for key, names in [('ArrowDown', EXPECTED[1:]), ('ArrowUp', list(reversed(EXPECTED[:-1])))]:
                for name in names:
                    page.keyboard.press(key)
                    wait(page, 'document.activeElement.dataset.name===' + json.dumps(name))
                    assert page.evaluate("""()=>{
                        const item=document.activeElement.getBoundingClientRect(),bounds=rail.getBoundingClientRect();
                        return item.top>=bounds.top-1&&item.bottom<=bounds.bottom+1;
                    }"""), name
            assert page.locator('#nav .navitem').evaluate_all("""nodes=>nodes.every(node=>
                node===document.activeElement||getComputedStyle(node).outlineStyle==='none'
                ||getComputedStyle(node).outlineWidth==='0px')""")
            page.keyboard.press('Escape')
            assert page.evaluate("!navigationOpen()&&document.activeElement===homeOrigin&&fixtureExits===0")
            # Closing via Right and Back share the same content-focus restoration.
            page.keyboard.press('Escape')
            page.keyboard.press('ArrowRight')
            assert page.evaluate("!navigationOpen()&&document.activeElement===homeOrigin")
        else:
            assert page.evaluate('back()') is False
        page.evaluate("navTo('Trakt')")
        page.get_by_role('button', name='Calendar', exact=True).click()
        wait(page, "route.name==='Trakt Calendar'&&document.querySelectorAll('.traktCalendarEntry').length===3")
        wait(page, "document.querySelector('[aria-label=\"Refresh Trakt calendar\"]').getAttribute('aria-busy')==='false'")
        assert page.evaluate("fixtureCalls.filter(x=>x.op==='traktCalendarRefresh').length") == 0
        assert page.locator('.traktCalendarWatched').all_text_contents() == ['Watched', 'Unwatched', 'Watch status unavailable']
        assert page.locator('.traktCalendarArt img').evaluate_all("nodes=>nodes.every(n=>n.loading==='lazy')")
        assert page.evaluate("fixtureCalls.find(x=>x.op==='traktCalendarRead').args.day===pacificDay()")
        # A personal date opens existing details with episode identity, then returns to the same row.
        page.locator('.traktCalendarEntry').first.focus()
        page.evaluate("window.calendarRoot=root;window.calendarRow=document.activeElement")
        page.keyboard.press('Enter')
        wait(page, "route.name==='Details'")
        assert page.evaluate("route.item.episodeSeason===2&&route.item.episodeNumber===1")
        page.evaluate('back()')
        wait(page, "root===calendarRoot&&document.activeElement===calendarRow")
        if television:
            # The date control uses the existing TV picker and restores its exact trigger.
            page.get_by_role('button', name='Trakt calendar date', exact=True).focus()
            page.keyboard.press('Enter')
            assert page.locator('.tvPicker').is_visible()
            page.keyboard.press('Escape')
            assert page.evaluate("document.activeElement.getAttribute('aria-label')==='Trakt calendar date'&&!navigationOpen()")
        page.get_by_role('button', name='Show upcoming in Trakt calendar', exact=True).click()
        wait(page, "fixtureCalls.filter(x=>x.op==='traktCalendarRead').at(-1).args.days===7")
        assert page.evaluate("fixtureCalls.filter(x=>x.op==='traktCalendarRead').at(-1).args.day===addDays(pacificDay(),1)")
        page.get_by_role('button', name='Show previous in Trakt calendar', exact=True).click()
        wait(page, "fixtureCalls.filter(x=>x.op==='traktCalendarRead').at(-1).args.day===addDays(pacificDay(),-7)")
        page.get_by_role('button', name='Go to today', exact=True).click()
        wait(page, "fixtureCalls.filter(x=>x.op==='traktCalendarRead').at(-1).args.days===1")
        wait(page, "document.querySelector('[aria-label=\"Refresh Trakt calendar\"]').getAttribute('aria-busy')==='false'")
        page.get_by_role('button', name='Refresh Trakt calendar', exact=True).focus()
        selected = page.locator('.traktCalendarTabs [aria-pressed=true]')
        assert selected.evaluate("n=>getComputedStyle(n).borderTopColor") == 'rgb(181, 160, 197)'
        assert page.evaluate("Array.from(document.querySelectorAll('.traktCalendarEntry')).every(n=>n.getBoundingClientRect().right<=main.getBoundingClientRect().right+1)")
        page.screenshot(path=str(OUTPUT / f'trakt-calendar-{width}x{height}.png'))
        # A failed refresh retains saved real events.
        page.evaluate("fixtureMode='error'")
        page.get_by_role('button', name='Refresh Trakt calendar', exact=True).click()
        wait(page, "document.querySelector('.traktCalendarStatus').textContent.includes('temporarily unavailable')")
        assert page.locator('.traktCalendarEntry').count() == 3
        # Deliver an obsolete response only after the next window is visible.
        page.evaluate("fixtureMode='hold';fixtureLabel='Old response'")
        page.get_by_role('button', name='Refresh Trakt calendar', exact=True).click()
        wait(page, 'fixtureHeld.length===1')
        page.evaluate("fixtureMode='fresh';fixtureLabel='New period'")
        page.get_by_role('button', name='Next calendar period', exact=True).click()
        wait(page, "!!document.querySelector('.traktCalendarEntry')?.textContent.includes('New period')")
        page.evaluate('fixtureHeld.splice(0).forEach(reply=>reply())')
        assert 'Old response' not in page.locator('.traktCalendarList').inner_text()
        assert page.evaluate('fixtureCancels.length') > 0
        # Empty is authoritative; disconnected state cannot retain another account's rows.
        page.evaluate("fixtureMode='empty'")
        page.get_by_role('button', name='Refresh Trakt calendar', exact=True).click()
        wait(page, "document.querySelectorAll('.traktCalendarEntry').length===0&&!document.querySelector('.traktCalendar .empty').hidden")
        assert 'No episodes' in page.locator('.traktCalendar .empty').inner_text()
        wait(page, "document.querySelector('[aria-label=\"Refresh Trakt calendar\"]').getAttribute('aria-busy')==='false'")
        page.evaluate("fixtureConnected=false;fixtureMode='fresh'")
        page.get_by_role('button', name='Refresh Trakt calendar', exact=True).click()
        wait(page, "document.querySelector('.traktCalendar .empty').textContent.includes('Connect Trakt')")
        assert page.locator('.traktCalendarEntry').count() == 0
        page.evaluate("fixtureConnected=true;fixtureAccount='viewer-b';fixtureLabel='Other account'")
        page.get_by_role('button', name='Refresh Trakt calendar', exact=True).click()
        wait(page, "document.querySelector('.traktCalendarEntry')&&document.querySelector('.traktCalendarEntry').textContent.includes('Other account')")
        assert 'New period' not in page.locator('.traktCalendarList').inner_text()
        wait(page, "document.querySelector('[aria-label=\"Refresh Trakt calendar\"]').getAttribute('aria-busy')==='false'")
        page.evaluate("fixtureMode='hold'")
        page.get_by_role('button', name='Refresh Trakt calendar', exact=True).click()
        wait(page, 'fixtureHeld.length===1')
        page.evaluate("navTo('Release Calendar');fixtureHeld.splice(0).forEach(reply=>reply())")
        wait(page, "route.name==='Release Calendar'")
        assert page.locator('.traktCalendar').count() == 0
        assert not errors, errors
        results.append({'flavor': 'tv' if television else 'mobile', 'width': width, 'height': height,
                        'status': 'passed', 'scope': 'Offline production-asset browser; physical remote/device remains separate.'})
        print(f'PASS {results[-1]["flavor"]} {width}x{height}: menu, drawer focus, personal Trakt Calendar, dates, details, cache/error/account/cancellation behavior.')
        context.close()
    browser.close()
(OUTPUT / 'results.json').write_text(json.dumps(results, indent=2) + '\n')
