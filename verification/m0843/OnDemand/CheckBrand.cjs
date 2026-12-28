'use strict';
// Usage from the extracted source tree with Playwright and Chromium available:
// CHROMIUM=/path/to/chromium node verification/m0843/OnDemand/CheckBrand.cjs /tmp/od-proof
// The browser serves packaged web assets in flavor order. A local native-bridge fixture
// returns the default profile and no catalog results. No Android accounts are opened.
const {chromium} = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {createHash} = require('node:crypto');
const source = path.resolve(__dirname, '../../..');
const modules = path.join(source, 'unified/app/src');
assert(process.argv[2], 'Specify a temporary output directory.');
const proof = path.resolve(process.argv[2]);
fs.mkdirSync(proof, {recursive:true});
const mime = {'.html':'text/html; charset=UTF-8', '.js':'application/javascript; charset=UTF-8',
  '.css':'text/css; charset=UTF-8', '.webp':'image/webp', '.png':'image/png', '.json':'application/json'};
const nativeProfiles = fs.readFileSync(path.join(modules,'main/java/com/niteowltv/ondemand/Profiles.kt'),'utf8');
assert.match(nativeProfiles, /"name" to "Primary","avatar" to "owl"/);
const devices = [
  {flavor:'tv', width:1920, height:1080, scale:1},
  {flavor:'tv', width:1920, height:1080, scale:2},
  {flavor:'mobile', width:432, height:936, scale:3},
];
const wordmark = 'art/compact-owl.webp', owl = 'art/profiles/owl.webp';
const origin = 'https://niteowl.invalid';

async function run(browser, {flavor,width,height,scale}, choose) {
  const tv = flavor==='tv';
  const tag = flavor+'-'+width*scale+'x'+height*scale;
  const out = name => path.join(proof,tag+'-'+name+'.png');
  const roots = [path.join(modules,flavor,'assets'),path.join(modules,'main/assets'),
    path.join(source,'app/src/main/assets')];
  const errors = [], brands = new Map(), observations = [];
  const page = await browser.newPage({viewport:{width,height},deviceScaleFactor:scale,
    hasTouch:!tv,isMobile:!tv,serviceWorkers:'block'});
  try {
    page.setDefaultTimeout(20000);
    page.on('pageerror',e=>errors.push(String(e)));
    await page.route('**/*', async r => {
      const u = new URL(r.request().url()), key = u.pathname.slice(1);
      if (u.origin===origin && !key.includes('..') && key) {
        for (const root of roots) {
          const filename = path.join(root,key);
          if (!fs.existsSync(filename) || !fs.statSync(filename).isFile()) continue;
          const body = fs.readFileSync(filename);
          if (key===wordmark || key===owl) brands.set(key,createHash('sha256').update(body).digest('hex'));
          return r.fulfill({body,contentType:mime[path.extname(key)]||'application/octet-stream'});
        }
      }
      errors.push('Blocked '+u.origin+u.pathname);
      return r.abort();
    });
    await page.addInitScript(({tv,choose})=>{
      const profile = {active:'primary',choose,remember:!choose,
        avatars:['owl','moon','star','sun','mountain','planet','wave','comet'],
        rows:[{id:'primary',name:'Primary',avatar:'owl'},{id:'other',name:'Viewer',avatar:'moon'}]};
      const replies = {lineup:{services:[]},networks:[],profileState:profile,
        providers:[],addons:[],catalog:{items:[]},featuredSnapshot:{items:[],fresh:true},
        ranks:{items:[],label:''},notificationRoute:false};
      window.profileChanges = [];
      window.Niteowl = {
        session:()=>'test',tv:()=>tv,get:()=>'',set:()=>{},cached:()=>'',cancel:()=>{},
        call(_session,n,op) {
          if (/^profile/.test(op) && op!=='profileState') window.profileChanges.push(op);
          const reply=()=>window.onReply(n,{ok:true,value:structuredClone(replies[op]??null)});
          if (document.readyState==='loading') addEventListener('DOMContentLoaded',reply,{once:true});
          else setTimeout(reply,0);
        }
      };
    }, {tv,choose});
    await page.goto(origin+'/index.html');
    const check = async (location,selector,file)=>{
      const candidate = page.locator(selector);
      await candidate.waitFor({state:'visible'});
      const result = await candidate.evaluate(async img=>{
        await img.decode();
        const r = img.getBoundingClientRect(), css = getComputedStyle(img);
        let clipped = r.x < -1 || r.y < -1 || r.right>innerWidth+1 || r.bottom>innerHeight+1;
        for(let node=img.parentElement; node; node=node.parentElement) {
          const p=node.getBoundingClientRect(), style=getComputedStyle(node);
          if(style.overflowX!=='visible' && (r.x<p.x-1 || r.right>p.right+1))clipped=true;
          if(style.overflowY!=='visible' && (r.y<p.y-1 || r.bottom>p.bottom+1))clipped=true;
        }
        const ratio = Math.min(r.width/img.naturalWidth,r.height/img.naturalHeight);
        return {file:new URL(img.currentSrc).pathname.slice(1),natural:[img.naturalWidth,img.naturalHeight],
          box:[r.width,r.height], fit:css.objectFit, clipped,
          physicalScale:ratio*devicePixelRatio, actualAspect: r.width / r.height};
      });
      const message = tag+' '+location+' '+JSON.stringify(result);
      assert.equal(result.file,file,message);
      assert(!result.clipped,message);
      assert(result.physicalScale>0 && result.physicalScale<=1.01,message);
      const naturalAspect = result.natural[0]/result.natural[1];
      assert(result.fit==='contain' || Math.abs(result.actualAspect/naturalAspect-1)<.01,message);
      observations.push({location,...result});
    };
    if(choose) {
      await check('Chooser heading','.profileHeading .profileBrand',wordmark);
      await check('Primary profile','.profileCard[title="Primary"] .avatarPortrait',owl);
      await check('Preserved alternate profile','.profileCard[title="Viewer"] .avatarPortrait','art/profiles/moon.webp');
      await page.screenshot({path:out('profiles')});
      await page.locator('.profileGrid .addProfile').click();
      await check('New profile selection','.avatarChoice[aria-pressed=true] .avatarPortrait',owl);
      const keys = await page.evaluate(()=>Object.fromEntries(
        ['owl','moon','star','sun','mountain','planet','wave','comet'].map(k=>[k,avatarArtKey(k)])));
      assert.equal(keys.comet,'planet');
      assert.equal(new Set(Object.values(keys)).size,7);
      await page.locator('.profileEditor').screenshot({path:out('editor')});
    } else {
      await page.waitForFunction(()=>route?.name==='Home' && !!document.querySelector('.featuredCarousel'));
      await check('On Demand header','#mobile .odWordmark',wordmark);
      await page.locator('#mobile').screenshot({path:out('header')});
      await page.locator('#menu').click();
      await check('Menu header','#rail .mark img',wordmark);
      await page.locator('#rail .mark').screenshot({path:out('menu')});
      await page.locator('#nav [data-name="Profiles"]').scrollIntoViewIfNeeded();
      await check('Menu profile','#nav [data-name="Profiles"] img',owl);
      await page.locator('#nav [data-name="Settings"]').click();
      await page.waitForFunction(()=>route?.name==='Settings' && !!document.querySelector('#main h1'));
      await check('Settings header','#mobile .odWordmark',wordmark);
    }
    assert.deepEqual(await page.evaluate(()=>window.profileChanges),[]);
    assert.deepEqual(errors,[]);
    assert(brands.has(owl)&&brands.has(wordmark));
    console.log(tag,choose?'profile gate':'main UI',observations.length,'checks passed');
    return {tag,choose,observations,assets:Object.fromEntries(brands)};
  } catch(e) {
    console.error(tag,choose?'profile gate':'main UI',errors);
    await page.screenshot({path:out('unexpected')}).catch(()=>{});
    throw e;
  } finally {
    await page.close();
  }
}

(async()=>{
  const browser = await chromium.launch({executablePath:process.env.CHROMIUM||'/usr/bin/chromium',
    args:['--disable-dev-shm-usage','--disable-background-networking','--disable-gpu']});
  const results=[];
  try {
    for(const device of devices)for(const choose of [false,true])results.push(await run(browser,device,choose));
    for(const row of results)assert.deepEqual(row.assets,results[0].assets);
    fs.writeFileSync(path.join(proof,'results.json'),JSON.stringify({chromium:browser.version(),results},null,2)+'\n');
  } finally {await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
