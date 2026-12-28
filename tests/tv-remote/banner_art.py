"""Exercise artwork presentation in the packaged TV page with offline provider images."""
import io
import os
import sys
from pathlib import Path
from zipfile import ZipFile
from PIL import Image, ImageDraw
from playwright.sync_api import sync_playwright

origin = 'https://fixture.test/'
def artwork(width, height):
    image = Image.new('RGB', (width, height), '#604770')
    draw = ImageDraw.Draw(image)
    for x in (.1, .9):
        for y in (.08, .92):
            px, py = int(width*x), int(height*y)
            draw.rectangle((px-8,py-8,px+8,py+8),fill='#00ff00')
    out = io.BytesIO()
    image.save(out, format='PNG')
    return out.getvalue()

fixtures = {name: artwork(w,h) for name,w,h in [
    ('wide',640,360), ('cinema',900,400), ('portrait',180,270)]}
with ZipFile(sys.argv[1]) as apk:
    assets = {n[7:]:apk.read(n) for n in apk.namelist() if n.startswith('assets/')}

bridge = """const values={};window.Niteowl={session:()=>'fixture',tv:()=>true,get:(t,k)=>values[k]||'',
 set:(t,k,v)=>values[k]=v,cached:()=>'',call:(t,n,op,a)=>{
 const data=({lineup:{services:[]},networks:[],profileState:{choose:false,rows:[]},notificationRoute:null,
 releaseNotification:null,featuredSnapshot:{items:window.artRows||[],fresh:true},addons:[],providers:[],
 catalog:{items:[]},charts:{items:[]}})[op];setTimeout(()=>onReply(n,{ok:true,value:data===undefined?[]:data}),0)}};"""
with sync_playwright() as driver:
    browser = driver.chromium.launch(executable_path=os.environ.get('TEST_CHROME'),
        args=['--no-sandbox','--disable-dev-shm-usage'])
    for width,height in [(800,450),(1280,720),(1920,1080)]:
        page = browser.new_page(viewport={'width':width,'height':height},reduced_motion='reduce')
        delayed = []
        def serve(route):
            address = route.request.url
            name = address[len(origin):] if address.startswith(origin) else ''
            if name == 'delayed': delayed.append(route)
            elif name in fixtures: route.fulfill(content_type='image/png',body=fixtures[name])
            elif address.startswith(origin) and name in assets:
                typ = {'html':'text/html','js':'application/javascript','css':'text/css','png':'image/png','webp':'image/webp'}.get(name.split('.')[-1],'application/octet-stream')
                route.fulfill(content_type=typ,body=assets[name])
            else: route.fulfill(status=404,body='')
        page.route('**/*',serve)
        page.add_init_script(bridge)
        page.goto(origin+'index.html')
        page.wait_for_function("()=>typeof route!=='undefined' && route && route.name==='Home'")
        page.evaluate("""()=>{const base='https://fixture.test/';window.artRows=[
            {background:'wide'}, {background:'portrait',landscapePoster:'cinema'}, {background:'missing',banner:'wide'},
            {background:'portrait'}, {background:'delayed'}, {background:'cinema'}
        ].map((art,n)=>({eventId:'row'+n,day:pacificDay(),kinds:[],item:Object.assign(
            {id:'title'+n,type:'movie',name:'Fixture '+n,trailerId:'abcdefghijk'},
            Object.fromEntries(Object.entries(art).map(([k,v])=>[k,base+v])))}));
            openPage('Home',{},true)}""")
        hero = page.locator('.featuredCarousel')
        def expect_image(name):
            page.wait_for_function("name=>{const a=document.querySelector('.featuredCarousel .heroArt');return a&&!a.hidden&&a.complete&&a.src.endsWith('/'+name)}",arg=name)
        def key(k):page.keyboard.press(k)
        def check_geometry(host):
            h=host.bounding_box()
            art=host.locator('.heroArt')
            a=art.bounding_box()
            assert max(abs(h[k]-a[k]) for k in ['x','y','height','width'])<=2,(h,a)
            assert host.locator('.detailPoster').count()==0 and art.count()==1
            assert art.evaluate("e=>getComputedStyle(e).objectFit==='cover'")
            native=art.evaluate('e=>e.naturalWidth/e.naturalHeight')
            ratio=a['width']/a['height']
            assert min(native/ratio,ratio/native)>.77,(ratio,native)
            text=host.locator('.heroText').bounding_box()
            assert h['y']<=text['y'] and text['y']+text['height']<=h['y']+h['height']+1
            assert text['x']<a['x']+a['width']/2
        expect_image('wide');check_geometry(hero)
        for name in ['cinema','wide']:
            key('ArrowRight');expect_image(name);check_geometry(hero)
        key('ArrowRight')
        page.wait_for_function("()=>!document.querySelector('.featuredCarousel .heroArt')")
        key('ArrowRight');key('ArrowRight');expect_image('cinema')
        for request in delayed:request.fulfill(content_type='image/png',body=fixtures['wide'])
        expect_image('cinema')
        print(f'PASS {width}x{height}: full-width single image and title overlay, reference 2.25:1, bounded 16:9 crop, portrait rejection and late artwork.')
        key('ArrowDown')
        assert page.evaluate("document.activeElement.textContent==='More Info'")
        key('ArrowRight')
        assert page.evaluate("document.activeElement.textContent==='Watch Trailer'")
        key('ArrowRight')
        assert page.evaluate("document.activeElement.textContent.includes('My List')")
        key('Escape')
        assert page.evaluate("navigationOpen()")
        nav_names=page.locator('#nav .navitem').evaluate_all("(rows)=>rows.map(r=>r.dataset.name)")
        assert nav_names and 'Top 10' not in nav_names
        assert nav_names[nav_names.index('Release Calendar')+1]=='Streaming Services'
        assert page.evaluate("optionalRows.includes('Top 10 Movies Today') && optionalRows.includes('Top 10 TV Shows Today')")
        key('ArrowRight')
        print('PASS TV sidebar omits Top 10, and both configurable Home ranking rows remain available.')
        page.evaluate("""()=>{
            const a={type:'movie',id:'fixture-film',name:'Film',position:30000,duration:180000};
            const b={type:'series',id:'fixture-show',name:'Show',episodeId:'ep1',position:23000,duration:180000};
            write('progressIndex',['film','episode']);
            write('progress:film',a);write('progress:episode',b);
            const legacy='Continue Your Series',current='Continue Watching';
            for(const [old,now,expected] of [[true,true,true],[true,false,true],[false,false,false],[true,null,true]]){
                const layout=[{name:legacy,on:old},...optionalRows.filter(n=>n!==current).map(name=>({name,on:false}))];
                if(now!==null)layout.push({name:current,on:now});
                write('homeLayout',layout);
                const prefs=rowPrefs();
                if(prefs.filter(r=>r.name===current).length!==1 || prefs.some(r=>r.name===legacy)
                  || prefs.find(r=>r.name===current).on!==expected)throw Error('Legacy home layout');
                const host=document.createElement('div');homeSections(host);
                if(host.querySelectorAll('.tvResume').length!==(expected?2:0))throw Error('Resume card count');
                if(read('progress:episode',{}).position!==23000)throw Error('Episode bookmark');
            }
        }""")
        print('PASS mixed movie and episode progress, legacy row preferences, and saved episode position.')
        page.evaluate("""()=>{const before=call;
            call=(op,a)=>op==='meta'?Promise.resolve({id:a.id,type:a.type,name:'Order fixture',
                background:'https://fixture.test/cinema',poster:'https://fixture.test/portrait',
                description:'Long plot fixture. '.repeat(140),director:['Director fixture'],
                offers:{flatrate:[{provider_name:'Provider fixture'}]},
                cast:[{name:'Actor',personId:7}],videos:a.type==='series'?[{id:'ep1',title:'First',season:1,episode:1,overview:'Long episode summary'}]:[],
                moreLikeThis:[{id:'rec',name:'Recommendation',type:a.type}]}):
                op==='enrich'?Promise.resolve({tmdbScore:7.85,omdbImdb:'8.2',omdbMeta:81,omdbRatings:[{Source:'Rotten Tomatoes',Value:'93%'}],cast:[{name:'Enriched cast',personId:8}],awards:'Award fixture'}):before(op,a);
        }""")
        for kind in ['movie','series']:
            page.evaluate("(type)=>openPage('Details',{item:{id:'detail-'+type,type,name:'Order fixture'},parent:'Home'})",kind)
            page.wait_for_function("()=>root.querySelectorAll('.ratingScore').length===4 && !root.textContent.includes('Award fixture') && root.textContent.includes('Recommendation')")
            section_names=page.locator('#main h2').all_text_contents()
            assert section_names[-1]=='More Like This' and section_names.count('More Like This')==1,section_names
            assert page.evaluate("root.lastElementChild.contains(root.querySelector('h2:last-of-type') || root.lastElementChild) || root.lastElementChild.textContent.includes('Recommendation')")
            text=page.locator('#main').inner_text()
            assert not any(x in text for x in ['Enriched cast','US availability','Director fixture','Provider fixture','Award fixture'])
            assert 'Long plot fixture' in text and page.locator('.titleSynopsis button').is_visible()
            if kind=='series':
                assert page.locator('.episodeSummary[aria-hidden=true]').inner_text()=='Long episode summary'
            assert section_names==(['Episodes','More Like This'] if kind=='series' else ['More Like This']),section_names
            page.locator('.hero').scroll_into_view_if_needed()
            page.wait_for_function("()=>{const art=main.querySelector('.heroArt');return art&&art.complete&&!art.hidden}")
            check_geometry(page.locator('.hero'))
            assert [b.get_attribute('title') for b in page.locator('.ratingScore').all()]==['IMDb 8.2/10','TMDB 7.9/10','Rotten Tomatoes 93%','Metacritic 81/100']
            page.locator('.ratingRow').scroll_into_view_if_needed()
            page.wait_for_function("()=>[...main.querySelectorAll('.ratingScore img')].every(i=>i.complete&&i.naturalWidth>0)")
            if kind=='series':
                assert section_names.index('Episodes')<section_names.index('More Like This')
                assert page.evaluate("document.querySelector('.episodes').getBoundingClientRect().bottom<=root.lastElementChild.getBoundingClientRect().top+1")
        print('PASS More Like This is last on movie and series pages after metadata enrichment; episode controls come first.')
        page.evaluate("""()=>{const before=call;
            call=(op,a)=>op==='service'?Promise.resolve({items:[{id:'fixture',type:'movie',banner:'https://fixture.test/wide',name:'Service title'}]}):before(op,a);
            openPage('Hub',{service:{id:'disney-plus',label:'Disney+'},parent:'Streaming Services'})}""")
        page.wait_for_function("()=>{const a=main.querySelector('.heroArt');return a&&a.complete&&a.naturalWidth>0}")
        page.locator('.heroArt').scroll_into_view_if_needed()
        check_geometry(page.locator('.hero'))
        page.evaluate("""()=>{const before=call;
            call=(op,a)=>op==='networkCatalog'?Promise.resolve({items:[{id:'show',type:'series',name:'Network show',poster:'https://fixture.test/portrait'}]}):before(op,a);
            openPage('Network',{network:{id:'test',label:'Network',categories:[]},parent:'TV Networks'})}""")
        page.wait_for_selector('.hero[role=region]')
        assert not page.locator('.detailPoster,.networkFeaturePoster').count()
        page.evaluate('''()=>{const tmp=el('div');titleRatings(tmp,{imdbRating:8.5,owner:'maze',mdbRatings:[
             {source:'tomatoesaudience',value:99},{source:'metacritic',value:'N/A'},{source:'tmdb',value:76},
             {source:'imdb',value:8.9,votes:0}],omdbRatings:[{Source:'Rotten Tomatoes',Value:'8/10'}]});
             if(tmp.children.length)throw Error('Invalid or unattributed ratings');}''')
        print('PASS source-specific ratings, logo assets, absent scores, cast removal, service and network feature rendering.')
        from title_details import check_details
        check_details(page)
        page.close()
    browser.close()
