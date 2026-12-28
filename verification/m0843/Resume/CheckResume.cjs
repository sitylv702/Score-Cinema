'use strict';
// With Playwright installed: CHROMIUM=/path/to/chromium node verification/m0843/Resume/CheckResume.cjs /tmp/resume-verification
// Tests production WebView JavaScript. The native fixture provides two saved entries,
// offline metadata and local fake source tokens. Playback is observed at the bridge.
const {chromium} = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const source = path.resolve(__dirname, '../../..');
const modules = path.join(source, 'unified/app/src');
assert(process.argv[2], 'Specify a temporary output directory.');
const proof = path.resolve(process.argv[2]);
fs.mkdirSync(proof, {recursive:true});
const mime = {'.html':'text/html; charset=UTF-8','.js':'application/javascript; charset=UTF-8',
  '.css':'text/css; charset=UTF-8','.webp':'image/webp','.png':'image/png','.json':'application/json'};
const origin = 'https://niteowl.invalid';
const movie = {type:'movie',id:'tt9900001',name:'Saved Movie',owner:'cinema',
  entryKey:'movie|tt9900001',position:3723456,duration:6300000,at:1234};
const episode = {type:'series',id:'tt9900002',name:'Saved Series',owner:'cinema',
  episodeId:'tt9900002:2:7',episodeSeason:2,episodeNumber:7,episodeLabel:'S2 E7',episodeTitle:'Test Seven',
  entryKey:'series|tt9900002|tt9900002:2:7',position:765432,duration:2580000,at:1235};
const titles = [movie,episode];
const captures = [];
const only=process.env.RESUME_CASE; // e.g. tv-library-series
const trace=(...args)=>{if(process.env.TRACE_RESUME)console.log(...args)};
function fixture({tv,items}) {
  const query=new URL(location.href).searchParams, native=query.get('native'), chosen=items.find(i=>i.type===native);
  const progress=Object.fromEntries(items.map(i=>['progress:'+i.entryKey,JSON.stringify(i)]));
  const prefs={...progress,progressIndex:JSON.stringify(items.map(i=>i.entryKey)),
    'episode:series|tt9900002':JSON.stringify({id:'tt9900002:1:1',season:1}),
    sourceMode:query.get('sourceMode'),preferredInstance:'chosen'};
  const trakt=query.has('trakt')?items.map(item=>({
    id:item.id,playId:item.id,name:item.name,type:item.type,owner:'trakt',
    remotePercent:32.625,remoteTime:'2026-01-25T15:25:00Z',
    episodeLabel:item.episodeLabel,episodeSeason:item.episodeSeason,episodeNumber:item.episodeNumber
  })):[];
  const profile = {active:'viewer',choose:false,remember:true,avatars:['owl','moon'],
    rows:[{id:'primary',name:'Primary',avatar:'owl'},{id:'viewer',name:'Viewer',avatar:'moon'}]};
  const replies = {lineup:{services:[]},networks:[],profileState:profile,providers:[],addons:[],
    catalog:{items:[]},featuredSnapshot:{items:[],fresh:true},ranks:{items:[],label:''},
    notificationRoute:false,traktRows:trakt,enrich:{description:'Offline details fixture'},
    matchedSources:{items:[
      {token:'alt',name:'Other 1080p',instance:'other',provider:'Alternative',full:true},
      {token:'main',name:'Preferred 1080p',instance:'chosen',provider:'Preferred',full:true}
    ]}};
  const episodes=[{id:'tt9900002:1:1',season:1,episode:1,title:'Other season'},
    {id:'tt9900002:2:7',season:2,episode:7,title:'Test Seven'},
    {id:'tt9900002:2:8',season:2,episode:8,title:'Next'}];
  window.probe={calls:[],writes:[],progress,prefs,focus:[],escape:[]};
  document.addEventListener('focusin',event=>{
    const modal=document.querySelector('#shade:not([hidden]) #dialog.resumePrompt');
    if(modal){
      if(!modal.contains(event.target))probe.escape.push(event.target.id||event.target.tagName);
      else probe.focus.push(event.target.textContent);
    }
  },true);
  let consumed=false;
  window.Niteowl={
    session:()=>'fixture-session',tv:()=>tv,get:(_,key)=>prefs[key]??'',
    set:(_,key,value)=>{probe.writes.push(key);prefs[key]=value},
    cached:()=>'',cancel:()=>{},
    homeEntry:()=>{
      if(!chosen || consumed)return '';
      consumed=true;
      return JSON.stringify({item:chosen,autoplay:true});
    },
    call(_session,n,op,json) {
      const args=JSON.parse(json||'{}');
      probe.calls.push({op,args});
      let value=structuredClone(replies[op]??null);
      if(op==='meta'){
        const item=items.find(i=>i.id===args.id);
        value={id:args.id,owner:item.owner,type:item.type,name:item.name,videos:item.type==='series'?episodes:[]};
      }
      const reply=()=>window.onReply(n,{ok:true,value});
      if(document.readyState==='loading')addEventListener('DOMContentLoaded',reply,{once:true});
      else setTimeout(reply,0);
    }
  };
}

async function run(browser,flavor,area) {
  const tv=flavor==='tv';
  const roots=[path.join(modules,flavor,'assets'),path.join(modules,'main/assets'),path.join(source,'app/src/main/assets')];
  const errors=[],assetCache=new Map();
  const page=await browser.newPage({viewport:tv?{width:1920,height:1080}:{width:432,height:936},
    deviceScaleFactor:1,hasTouch:!tv,isMobile:!tv,serviceWorkers:'block'});
  page.setDefaultTimeout(25000);
  await page.route('**/*',async r=>{
    const u=new URL(r.request().url()),key=u.pathname.slice(1);
    if(u.origin===origin && !key.includes('..') && key){
      for(const folder of roots){
        const file=path.join(folder,key);
        if(!assetCache.has(file)){
          const body=fs.existsSync(file)&&fs.statSync(file).isFile()?fs.readFileSync(file):null;
          assetCache.set(file,body);
        }
        const body=assetCache.get(file);
        if(body)return r.fulfill({body,contentType:mime[path.extname(file)]||'application/octet-stream'});
      }
    }
    errors.push('Unexpected fetch '+u.origin+u.pathname);
    return r.abort();
  });
  page.on('pageerror',e=>errors.push(String(e)));
  await page.addInitScript(fixture,{tv,items:titles});
  const modal=page.locator('#shade:not([hidden]) #dialog.resumePrompt');
  const focus=()=>page.evaluate(()=>Array.from(document.querySelectorAll('#dialog .actions button')).indexOf(document.activeElement));
  const key=button=>page.keyboard.press(button);
  const nextFrame=()=>page.evaluate(()=>new Promise(r=>requestAnimationFrame(()=>requestAnimationFrame(()=>r()))));
  const progressSafe=async()=>{
    const x=await page.evaluate(()=>probe);
    for(const [field,saved] of Object.entries(x.progress))assert.equal(x.prefs[field],saved);
    assert.deepEqual(x.writes.filter(k=>/^(?:progress|watched:|profile|sourceMode)/.test(k)),[]);
    assert.deepEqual(x.calls.filter(c=>/^profile/.test(c.op)&&c.op!=='profileState'),[]);
    assert.deepEqual(x.escape,[],'focus escaped modal');
    assert.deepEqual(errors,[]);
  };
  async function open(area,title,mode){
    trace('Opening',area,title.type,mode);
    const native=area==='native';
    const params=new URLSearchParams({sourceMode:mode,native:native?title.type:''});
    if(area==='trakt')params.set('trakt','1');
    await page.goto(origin+'/index.html?'+params,{waitUntil:'domcontentloaded'});
    trace('Document loaded');
    if(!native){
      await page.waitForFunction(()=>route?.name==='Home'&&document.querySelector('.featuredCarousel'));
      if(area==='library')await page.evaluate(()=>navTo('Continue Watching'));
      if(area==='myList'||area==='trakt'){
        await page.evaluate(()=>navTo('Favorites'));
        const sections=page.locator('[aria-label="Library section"]');
        if(await sections.evaluate(n=>n.tagName==='BUTTON')){
          await sections.click();
          await page.locator('.tvOption').filter({hasText:'Continue Watching'}).click();
        }else await sections.selectOption('Continue Watching');
      }
      trace('Finding entry');
      const entry=page.locator('#main button.tile[aria-label="'+title.name+'"]').first();
      await entry.waitFor();
      await entry.evaluate(node=>{node.focus();window.sourceCard=node});
      assert(await page.evaluate(()=>sourceCard===document.activeElement));
      await key('Enter');
    }
    trace('Waiting on modal');
    await modal.waitFor({state:'visible'});
    assert.equal(await focus(),0,'initial focus is Return');
    const labels=await modal.locator('.actions button').allTextContents();
    assert.match(labels[0],area==='trakt'?/33%/:title.type==='movie'?/1:02:03/:/12:45/);
    assert.match(labels[1],/Start from beginning/i);
    assert.match(labels[2],/Cancel/i);
    assert.match(await page.evaluate(()=>probe.focus[0]),/Return|Resume/);
    assert.equal(await page.evaluate(()=>probe.calls.filter(c=>c.op==='play'||c.op==='matchedSources').length),0);
    await nextFrame();
    assert.equal(await focus(),0,'focus survived deferred page work');
  }
  async function inspectFocus(action) {
    const state=await page.evaluate(()=>{
      const b=document.activeElement, s=getComputedStyle(b), box=b.getBoundingClientRect();
      return {text:b.textContent,decor:[s.outline,s.boxShadow,s.backgroundColor,s.borderColor].join(' '),
        visible:box.width>0 && box.height>0 && box.left>=0 && box.top>=0 && box.right<=innerWidth+1 && box.bottom<=innerHeight+1};
    });
    assert(state.visible,JSON.stringify(state));
    const colors=[...state.decor.matchAll(/rgba?\((\d+), (\d+), (\d+)/g)].map(m=>m.slice(1).map(Number));
    assert(colors.some(([r,g,b])=>r>190&&g>142&&g>b&&r-b>35),'highlight absent '+state.decor);
    assert.equal(await focus(),action);
    return state;
  }
  try{
    for(const title of titles){
      const tag=[flavor,area,title.type].join('-');
      if(only&&tag!==only)continue;
      console.log('Testing',tag);
      await open(area,title,'auto');
      trace('Focus containment');
      const returnStyle=await inspectFocus(0);
      await key('ArrowRight');
      const restartStyle=await inspectFocus(1);
      await key('ArrowLeft');
      assert.equal(await focus(),0);
      for(const k of ['ArrowUp','ArrowDown','Tab','Tab','Tab','Shift+Tab','ArrowRight','ArrowRight','ArrowRight']){
        await key(k);
        assert((await focus())>=0,'focus escaped via '+k);
      }
      trace('Testing backdrop');
      const selected=await focus();
      if(tv)await page.mouse.click(5,5);else await page.touchscreen.tap(5,5);
      await nextFrame();
      assert.equal(await focus(),selected,'backdrop stole focus');
      await page.evaluate(()=>{document.activeElement.blur()});
      await nextFrame();
      assert.equal(await focus(),selected,'blur lost focus');
      await page.evaluate(()=>{document.getElementById('menu').focus();document.querySelector('#main button')?.focus()});
      await nextFrame();
      assert((await focus())>=0,'background stole focus');
      trace('Testing Back');
      assert(await page.evaluate(()=>window.goBack()),'native back should be handled');
      await modal.waitFor({state:'hidden'});
      await nextFrame();
      if(area==='native')assert.equal(await page.evaluate(()=>probe.calls.filter(c=>c.op==='exit').length),1);
      else assert(await page.evaluate(()=>document.activeElement===sourceCard),'Back lost triggering card');
      assert.equal(await page.evaluate(()=>probe.calls.filter(c=>['matchedSources','play'].includes(c.op)).length),0);
      await progressSafe();
      const starts=[],percentages=[];
      for(const restart of [false,true]){
        const manual=area==='myList' && restart;
        await open(area,title,manual?'manual':'auto');
        trace(restart?'Restart':'Resume');
        if(restart)await key('ArrowRight');
        if(area==='rail'&&title.type==='series')await modal.screenshot({path:path.join(proof,flavor+'-'+(restart?'restart':'resume')+'.png')});
        await key('Enter');
        if(manual){
          const options=page.locator('#dialog .itemline');
          await options.first().waitFor();
          assert.deepEqual(await page.evaluate(()=>probe.calls.filter(c=>c.op==='play')),[]);
          assert.match(await options.first().innerText(),/Preferred/);
          await options.nth(1).click();
        }
        trace('Waiting on playback call');
        await page.waitForFunction(()=>probe.calls.some(c=>c.op==='play'));
        await nextFrame();
        const actions=await page.evaluate(()=>probe.calls.filter(c=>['matchedSources','play'].includes(c.op)));
        assert.deepEqual(actions.map(c=>c.op),['matchedSources','play']);
        const args=actions[1].args;
        assert.equal(args.start,restart||area==='trakt'?0:title.position);
        assert.equal(JSON.parse(args.item).remotePercent,area==='trakt'&&!restart?32.625:undefined);
        assert.equal(args.entry,title.entryKey);
        assert.equal(args.id,title.episodeId||title.id);
        assert.equal(args.type,title.type);
        assert.equal(args.token,manual?'alt':'main');
        assert.equal(actions[0].args.id,args.id);
        if(title.type==='series'){
          assert.equal(actions[0].args.episode.id,title.episodeId);
          assert.equal(JSON.parse(args.item).episodeNumber,7);
          assert.equal(JSON.parse(args.item).episodeSeason,2);
          assert.deepEqual(args.episodes.map(e=>e.episode),[1,7,8]);
        }
        await progressSafe();
        starts.push(args.start);
        percentages.push(JSON.parse(args.item).remotePercent??null);
      }
      captures.push({tag,starts,percentages,returnStyle,restartStyle});
      console.log(tag,'passed',starts);
    }
  }catch(e){
    console.error(e,errors);
    console.error(await page.evaluate(()=>({route:route?.name,focus:document.activeElement.outerHTML.slice(0,230),modal:dialog.innerText.slice(0,180),calls:probe.calls.map(x=>x.op).slice(-14),writes:probe.writes})).catch(()=>null));
    await page.screenshot({path:path.join(proof,flavor+'-failed.png')}).catch(()=>{});
    throw e;
  }finally{await page.close()}
}
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROMIUM||'/usr/bin/chromium',
    args:['--disable-dev-shm-usage','--disable-background-networking','--disable-gpu','--renderer-process-limit=1','--js-flags=--max-old-space-size=48','--disable-extensions']});
  try{
    // Use a fresh context per route, so reloads cannot reuse another route's focus or state.
    for(const area of ['library','native','rail','myList','trakt'])for(const flavor of ['tv','mobile']){
      if(only&&!only.startsWith(flavor+'-'+area+'-'))continue;
      await run(browser,flavor,area);
      fs.writeFileSync(path.join(proof,(only||'resume-results')+'.json'),JSON.stringify({chromium:browser.version(),captures},null,2)+'\n');
    }
    assert.equal(captures.length,only?1:20);
    console.log('Resume verification passed',captures.length,'routes,',captures.length*3,'selections.');
  }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
