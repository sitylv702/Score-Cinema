'use strict';
// With Playwright installed: CHROMIUM=/path/to/chromium node verification/m0845/CheckShieldResume.cjs /tmp/resume-verification
// Tests production WebView JavaScript. The native fixture provides two saved entries,
// offline metadata and local fake source tokens. Playback is observed at the bridge.
const {chromium} = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const source = path.resolve(__dirname, '../..');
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
    resumeDialog:tv?((token,id,open)=>{
      if(token!=='fixture-session')throw Error('Wrong profile');
      probe.id=open?id:0;
      if(open)queueMicrotask(()=>window.onResumeRemote(id,'focus'));
    }):undefined,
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
      if(op==='featuredSnapshot'){
        const item={name:'Feature One',type:'movie',id:'demo',background:'https://niteowl.invalid/platinum_tv.png'};
        value={items:[{item,day:'2098-12-20',eventId:'demo',kinds:[]}],fresh:false};
      }
      if(op==='featured'){
        probe.refresh=()=>window.onReply(n,{ok:true,value:{items:[{eventId:'updated',day:'2098-12-21',kinds:[],
          item:{name:'Feature Two',type:'movie',id:'updated',background:'https://niteowl.invalid/platinum_tv.png'}}]}});
        return;
      }
      const reply=()=>window.onReply(n,{ok:true,value});
      if(document.readyState==='loading')addEventListener('DOMContentLoaded',reply,{once:true});
      else setTimeout(reply,0);
    }
  };
}

async function run(browser,flavor) {
  const tv=flavor==='tv';
  const roots=[path.join(modules,flavor,'assets'),path.join(modules,'main/assets'),path.join(source,'app/src/main/assets'),path.join(source,'app/src/main/res/drawable-nodpi')];
  const errors=[],assetCache=new Map();
  const page=await browser.newPage({viewport:tv?{width:1920,height:1080}:{width:432,height:936},
    deviceScaleFactor:1,hasTouch:!tv,isMobile:!tv,serviceWorkers:'block'});
  page.setDefaultTimeout(6500);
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
    const x=await page.evaluate(()=>({...probe,refresh:null}));
    for(const [field,saved] of Object.entries(x.progress))assert.equal(x.prefs[field],saved);
    assert.deepEqual(x.writes.filter(k=>/^(?:progress|watched:|profile|sourceMode)/.test(k)),[]);
    assert.deepEqual(x.calls.filter(c=>/^profile/.test(c.op)&&c.op!=='profileState'),[]);
    assert.deepEqual(x.escape,[],'focus escaped modal');
    assert.deepEqual(errors,[]);
  };
  const remote=command=>tv?page.evaluate(key=>window.onResumeRemote(probe.id,key), command):key(command);
  try {
    for(const area of ['rail','native','library'])for(const title of titles)for(const action of ['resume','restart','cancel','back']){
      const tag=flavor+'-'+area+'-'+title.type+'-'+action;
      const native=area==='native';
      console.log('Testing',tag);
      const query=new URLSearchParams({sourceMode:'auto',native:native?title.type:''});
      await page.goto(origin+'/index.html?'+query,{waitUntil:'domcontentloaded'});
      if(!native){
        await page.waitForFunction(()=>route?.name==='Home'&&!!probe.refresh&&!!document.querySelector('.featureActions:not([hidden])'));
        if(area==='library')await page.evaluate(()=>navTo('Continue Watching'));
        const card=page.locator('#main button.tile[aria-label="'+title.name+'"]').first();
        await card.waitFor();
        await card.evaluate(b=>{window.sourceCard=b;b.focus()});
        await key('Enter');
      }
      await modal.waitFor({state:'visible'});
      assert.equal(await focus(),0,tag+' initial');
      assert.match(await page.evaluate(()=>document.activeElement.textContent),/Return/);
      if(tv)assert.equal(await page.evaluate(()=>window.onResumeRemote(probe.id+1,'Enter')),false);
      if(area!=='library'){
        await page.waitForFunction(()=>!!probe.refresh);
        await page.evaluate(()=>{
          probe.refresh();
          document.querySelector('.featureActions .primary')?.focus();
          document.getElementById('menu').focus();
          dispatchEvent(new Event('niteowl:foreground'));
        });
      }
      await nextFrame();
      assert.equal(await focus(),0,tag+' refresh');
      assert.equal(await page.evaluate(()=>document.getElementById('main').inert),true);
      assert.equal(await page.evaluate(()=>document.querySelector('.featuredCarousel h1')?.textContent==='Feature Two'),false);
      if(action!=='resume'){
        await remote('ArrowRight');
        assert.equal(await focus(),1);
        await remote('ArrowLeft');
        assert.equal(await focus(),0);
        await remote('ArrowRight');
      }
      if(action==='cancel'){
        await remote('ArrowRight');
        assert.equal(await focus(),2);
        if(!native)await page.evaluate(()=>{
          // Simulate re-binding the same row after a progress refresh.
          const replacement=sourceCard.cloneNode(true);
          sourceCard.replaceWith(replacement);window.sourceCard=replacement;
        });
      }
      if(action==='back')await remote('Escape');else await remote('Enter');
      await modal.waitFor({state:'hidden'});
      await nextFrame();
      assert.equal(await page.evaluate(()=>document.getElementById('main').inert),false);
      if(tv)assert.equal(await page.evaluate(()=>!probe.id&&!window.onResumeRemote),true);
      if(action==='back'||action==='cancel'){
        if(native)assert.equal(await page.evaluate(()=>probe.calls.filter(c=>c.op==='exit').length),1);
        else assert.equal(await page.evaluate(()=>document.activeElement===sourceCard),true);
        assert.equal(await page.evaluate(()=>probe.calls.filter(c=>['matchedSources','play'].includes(c.op)).length),0);
      }else{
        await page.waitForFunction(()=>probe.calls.some(c=>c.op==='play'));
        const actions=await page.evaluate(()=>probe.calls.filter(c=>['matchedSources','play'].includes(c.op)));
        assert.deepEqual(actions.map(c=>c.op),['matchedSources','play']);
        const args=actions[1].args;
        assert.equal(args.start,action==='restart'?0:title.position);
        assert.equal(args.entry,title.entryKey);
        assert.equal(args.id,title.episodeId||title.id);
        assert.equal(args.token,'main');
      }
      await progressSafe();
      captures.push(tag);
    }
  }finally{await page.close()}
}
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROMIUM||'/usr/bin/chromium',
    args:['--disable-dev-shm-usage','--disable-background-networking','--disable-gpu','--renderer-process-limit=1',
      '--js-flags=--max-old-space-size=48','--disable-extensions']});
  try{
    for(const flavor of ['tv','mobile'])await run(browser,flavor);
    console.log('RESUME',browser.version(),captures.length,'actions passed');
    fs.writeFileSync(path.join(proof,'shield-resume-results.json'),JSON.stringify({chromium:browser.version(),captures},null,2)+'\n');
  }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
