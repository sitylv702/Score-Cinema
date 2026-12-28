"""Test category Back paths on signed TV builds using offline catalog data."""
import os
import sys
from pathlib import Path
from zipfile import ZipFile
from playwright.sync_api import sync_playwright

with ZipFile(sys.argv[1]) as apk:
    assets = {n[7:]: apk.read(n) for n in apk.namelist() if n.startswith('assets/')}
with sync_playwright() as driver:
    browser = driver.chromium.launch(executable_path=os.environ.get('TEST_CHROME'),args=['--no-sandbox'])
    page = browser.new_page(viewport={'width':960,'height':540})
    def serve(route):
        name=route.request.url.rsplit('/',1)[-1]
        if name not in assets: return route.abort()
        mime={'.js':'application/javascript','.css':'text/css','.html':'text/html'}
        route.fulfill(body=assets[name],content_type=mime.get(Path(name).suffix,'image/webp'))
    page.route('**/*',serve)
    page.add_init_script("""window.Niteowl={session:()=>'test',tv:()=>true,get:()=>'',set:()=>{},cached:()=>'',
      call:(t,id,op,args)=>{const v={releaseNotification:null,notificationRoute:false,lineup:{services:[]},profileState:{rows:[],choose:false},networks:[],
      featuredSnapshot:{items:[],fresh:true},service:{items:[],more:false},networkCatalog:{items:[],more:false},
      calendarRead:{fresh:true,items:[]},calendarSources:['maze'],ranks:{items:[],label:'Local rankings'}};
      setTimeout(()=>onReply(id,{ok:true,value:op in v?v[op]:[]}),0)}}""")
    page.goto('https://fixture.test/index.html')
    page.wait_for_function("()=>typeof route!=='undefined' && route && route.name==='Home'")
    def check(expression):
        assert page.evaluate(expression), (expression,page.evaluate("[route.name, navigationOpen(), document.activeElement.textContent.slice(0,50),main.scrollTop,window.y]"))
    for category,source,labels,sidebar in [
        ('Hub',"{service:{id:'disney-plus',label:'Disney+'},parent:'Streaming Services'}",
         ['All Movies','New episodes','Season premieres'],'Streaming Services'),
        ('Network',"{network:{id:'example',label:'Example',categories:[]},parent:'TV Networks'}",
         ['All TV Shows','New episodes','Season premieres','Season finales'],'TV Networks')]:
        page.evaluate("openPage(%r,%s)" % (category,source))
        for label in labels:
            button=page.get_by_role('button',name=label,exact=True).first
            button.focus()
            page.evaluate("window.y=main.scrollTop;window.trigger=document.activeElement;window.parentNodeBefore=root")
            page.keyboard.press('Enter')
            check("root!==parentNodeBefore && !navigationOpen()")
            page.keyboard.press('Escape')
            check("root===parentNodeBefore && !navigationOpen() && document.activeElement===trigger && Math.abs(main.scrollTop-y)<=1")
            page.keyboard.press('Escape')
            check("navigationOpen() && document.activeElement.dataset.name===%r" % sidebar)
            page.keyboard.press('ArrowRight')
            check("document.activeElement===trigger && !navigationOpen()")
            print(f'PASS {sidebar} / {label}: parent page, original focus, scroll position, then sidebar.')
    browser.close()
