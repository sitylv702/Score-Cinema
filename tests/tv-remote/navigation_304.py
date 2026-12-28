"""Exercise delayed TV catalog pagination and Back using the installed APK's own assets."""
import os
import sys
from pathlib import Path
from zipfile import ZipFile
from playwright.sync_api import sync_playwright

def verify(page, apk):
    assets={name[7:]:apk.read(name) for name in apk.namelist() if name.startswith("assets/")}
    def serve(request):
        name=request.request.url.rsplit("/",1)[-1]
        if name not in assets: return request.abort()
        mime={".js":"application/javascript",".css":"text/css",".html":"text/html"}
        request.fulfill(body=assets[name],content_type=mime.get(Path(name).suffix,"image/webp"))
    page.route("https://fixture.test/**",serve)
    page.add_init_script("""window.Niteowl={session:()=>'test',tv:()=>true,get:()=>'',set:()=>{},cached:()=>'',
      call:(t,id,op,s)=>{const values={lineup:{services:[]},profileState:{rows:[],choose:false},networks:[],
      featuredSnapshot:{items:[],fresh:true},releaseNotification:null,notificationRoute:null,charts:{items:[]}};
      setTimeout(()=>onReply(id,{ok:true,value:values[op]||[]}),0)}};""")
    page.goto("https://fixture.test/index.html")
    page.wait_for_selector("#main .pageHead, #main .eyebrow",state="attached")
    page.evaluate("""()=>{window.calls=[];window.loads=[];const native=call;
      call=(op,a={})=>{if(op==='addons')return Promise.resolve([{id:'cinema',enabled:true,system:true}]);
      if(op==='manifest')return Promise.resolve({catalogs:[{id:'top',type:'movie',extra:[{name:'skip'}]}]});
      if(op==='catalog'){const skip=Number(a.extra.skip||0);calls.push(skip);
      return new Promise(resolve=>loads.push(n=>resolve({items:Array.from({length:n},(_,j)=>({id:'id'+(skip+j),type:'movie',name:'Title '+(skip+j)})),rawCount:n})))}
      return native(op,a)};navTo('Movies')}""")
    def until(test):
        for i in range(100):
            if page.evaluate(test):return
            page.wait_for_timeout(40)
        raise AssertionError((test,page.evaluate("[calls, main.scrollTop,main.clientHeight,route.name]")))
    until("loads.length===1")
    page.evaluate("""()=>{const search=Array.from(main.querySelectorAll('button')).find(b=>b.textContent==='Search');
      search.focus();main.scrollTop=main.scrollHeight;}""")
    page.keyboard.press("ArrowDown");page.wait_for_timeout(100)
    page.evaluate("loads.shift()(1)")
    until("calls.join()==='0,1'")
    for i in range(3):page.keyboard.press("ArrowDown")
    page.evaluate("loads.shift()(44)")
    until("main.textContent.includes('45 titles')")
    assert page.evaluate("calls.join()==='0,1'"),"repeated Down duplicated or drained a catalog request"
    page.evaluate("main.scrollTop=main.scrollHeight")
    until("calls.join()==='0,1,45'")
    page.evaluate("loads.shift()(0)")
    until("!main.querySelector('.pageContinuation')")
    assert page.get_by_role("button",name="Load more",exact=True).count()==0
    page.keyboard.press("Escape")
    assert page.evaluate("nav.contains(document.activeElement) && document.activeElement.dataset.name==='Movies'")
    print("PASS: Down before the first continuation was available loads the next page. An open list scrolls to 45 titles and stops on an empty response, with no duplicate request or Load More press.")

with ZipFile(sys.argv[1]) as apk, sync_playwright() as driver:
    browser=driver.chromium.launch(executable_path=os.environ.get("TEST_CHROME"),args=["--no-sandbox","--disable-dev-shm-usage"])
    verify(browser.new_page(viewport={"width":1280,"height":720}),apk)
    browser.close()
