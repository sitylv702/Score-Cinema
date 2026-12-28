'use strict';
// Exercise real asset functions with a deterministic DOM and in-memory provider bridge.
// This is not an Android IME, GPU, network or device test.
const vm=require('node:vm'),fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const base=path.resolve(__dirname,'../app/src');
const read=p=>fs.readFileSync(p,'utf8'),delay=t=>new Promise(r=>setTimeout(r,t));
const stub=read(__dirname+'/catalog411.py').split("STUB=r'''")[1].split("'''")[0];
const start=performance.now();
async function verify(tv,width,height){
 const assets=f=>{let p=base+(tv?'/tv/assets/':'/mobile/assets/')+f;return read(fs.existsSync(p)?p:base+'/main/assets/'+f)};
 const all={};
 class Box{
  constructor(tag,cls=''){this.nodeName=tag;this.tagName=tag.toUpperCase();this.children=[];this.events={};this.className=cls;this.tabIndex=0;this.attrs={};this.style={setProperty(k,v){this[k]=v},removeProperty(k){delete this[k]}};this.dataset={};this.scrollTop=0;this._text='';this.classList={add:(...k)=>this.className+=' '+k.join(' '),contains:k=>this.className.split(' ').includes(k),remove:()=>{},toggle:()=>{}}}
  get clientHeight(){return height}get clientWidth(){return width}
  get isConnected(){return this===body||this===head||!!this.parentElement?.isConnected}
  set textContent(v){this._text=String(v)}
  get textContent(){return this._text+this.children.map(c=>c.textContent).join('')}
  get firstChild(){return this.children[0]}get firstElementChild(){return this.firstChild}
  addEventListener(k,f){(this.events[k]??=[]).push(f)}
  removeEventListener(k,f){this.events[k]=(this.events[k]||[]).filter(x=>x!==f)}
  dispatch(k,t={}){for(const f of this.events[k]||[])f(t)}
  setAttribute(k,v){this.attrs[k]=String(v)}getAttribute(k){return this.attrs[k]??this[k]}removeAttribute(k){delete this.attrs[k]}
  appendChild(c){c.parentElement=this;this.children.push(c);return c}
  removeChild(c){c.parentElement=null;this.children.splice(this.children.indexOf(c),1)}
  remove(){this.parentElement?.removeChild(this)}
  replaceWith(n){const p=this.parentElement;p.children[p.children.indexOf(this)]=n;n.parentElement=p;this.parentElement=null}
  contains(v){for(;v;v=v.parentElement)if(v===this)return true;return false}
  matches(s){return s.split(',').some(v=>v==='[data-remote-search]'?this.dataset.remoteSearch==='1':v[0]==='.'?this.classList.contains(v.slice(1)):v===this.nodeName)}
  closest(s){if(s==='[data-index]'&&this.dataset.index!=null)return this;return this.matches(s)?this:this.parentElement?.closest(s)||null}
  querySelectorAll(s){if(s==='.virtualGrid .tile')return this.querySelector('.virtualGrid')?.querySelectorAll('.tile')||[];
   return this.children.flatMap(n=>[...(n.matches(s)?[n]:[]),...n.querySelectorAll(s)])}
  querySelector(s){return s===':scope > small'?this.children.find(x=>x.nodeName==='small'):this.querySelectorAll(s)[0]}
  getClientRects(){return [{}]}
  getBoundingClientRect(){const y=this===all.main?0:170-all.main.scrollTop+(parseFloat(this.style.top)||0);return {top:y,bottom:y+(parseFloat(this.style.height)||height),left:0,right:width,width,height}}
  focus(){if(doc.activeElement!==this){doc.activeElement?.blur();doc.activeElement=this;doc.dispatch('focusin',{target:this});this.closest('.virtualGrid')?.dispatch('focusin')}}
  blur(){doc.activeElement=body;this.dispatch('blur')}
 }
 const body=new Box('body'),head=new Box('head'),doc=new Box('document');
 for(const id of ['main','rail','nav','shade','dialog','menu'])all[id]=body.appendChild(new Box('div'));
 all.shade.hidden=true;
 Object.assign(doc,{activeElement:body,body,head,documentElement:body,createElement:t=>new Box(t),getElementById:id=>all[id]||head.children.find(t=>t.id===id),querySelector:s=>body.querySelector(s)});
 const ctx={console,performance,document:doc,innerWidth:width,MutationObserver:class{observe(){}},fetch:async()=>({ok:true,json:async()=>JSON.parse(assets('factual-index.json'))}),
  AbortController,queueMicrotask,clearTimeout,setTimeout,addEventListener(){},removeEventListener(){},requestAnimationFrame:f=>setTimeout(f,2),cancelAnimationFrame:clearTimeout};
 ctx.window=ctx;vm.createContext(ctx);const run=s=>vm.runInContext(s,ctx);
 run(stub.replace('TV_FLAG',tv));run(assets('shell.js').split('let initPromise')[0]);
 if(tv)run(assets('tv-remote.js'));
 run(assets('cinema.js').split('function hero(')[0]);
 run(assets('premium.js').split('function member(')[0]);
 for(const f of ['catalog-grid','programming','factual-model','factual','explore'])run(assets(f+'.js'));
 const entry=assets('index.html');assert.ok(entry.indexOf('catalog-grid.js')>0&&entry.indexOf('catalog-grid.js')<entry.indexOf('programming.js'));
 const activity=read(base+'/'+(tv?'tv':'mobile')+'/java/com/niteowltv/ondemand/MainActivity.kt');
 assert.ok(!activity.includes('window.setOwlEdition')&&activity.includes('catalogSnapshot'));
 assert.ok(entry.includes('href="elite.css"'));
 const css=assets('elite.css');
 assert.ok(css.includes('NITEOWL-TV-Elite-Platinum.webp')&&!css.includes('art/skyline.webp'));
 const wait=async(fn)=>{for(let n=0;n<130;n++){if(fn())return;await delay(12)}throw Error('Timed out '+fn+' '+all.main.textContent.slice(0,200))};
 const tiles=()=>all.main.querySelectorAll('.tile');
 const open=async(name,args={})=>{
  run("if(route){route.onLeave?.();route.dispose?.()} clear(main);main.scrollTop=0;root=addNode();function addNode(){const p=el('div','page');main.appendChild(p);return p}route="+JSON.stringify({name,...args}));
  const before=performance.now();const pending=run("renderPage(route,root)");
  await wait(()=>tiles().length>1);const ms=performance.now()-before;await pending;return +ms.toFixed(1)
 };
 function near(){
  const host=all.main.querySelector('.virtualGrid'),h=Math.ceil(parseFloat(tiles()[0].style.width)*1.5+55);
  all.main.scrollTop=170+parseFloat(host.style.height)-height-1.8*h;all.main.dispatch('scroll')
 }
 const press=k=>doc.dispatch('keydown',{key:k,preventDefault(){},stopImmediatePropagation(){}});
 function keyboard(){
  const q=all.main.querySelector('input');q.focus();
  if(tv){
   assert.ok(q.readOnly&&q.inputMode==='none');assert.notEqual(run('keys.at(-1)'),true);
   press('ArrowDown');assert.ok(doc.activeElement.closest('.virtualGrid'));q.focus();
   press('Enter');assert.equal(run('keys.at(-1)'),true);assert.ok(!q.readOnly);
   press('Escape');assert.equal(doc.activeElement,q);assert.ok(q.readOnly);
   press('Enter');run('window.onSearchDismissed()');assert.ok(q.readOnly);assert.equal(doc.activeElement,q);
   press('ArrowDown');assert.ok(doc.activeElement.closest('.virtualGrid'))
  }else {assert.ok(q.readOnly&&q.inputMode==='none');q.dispatch('click');assert.ok(!q.readOnly&&q.inputMode==='search');q.blur();assert.ok(q.readOnly)}
 }
 const cold=await open('Movies');await delay(105);
 const posters=tiles().length;
 assert.ok(posters<95);keyboard();await open('TV Shows');keyboard();
 const warm=await open('Movies');await delay(100);
 const old=tiles()[0];await delay(20);assert.equal(old,tiles()[0]);
 assert.ok(!run("calls.some(([o,a])=>o==='catalog'&&a.extra?.skip)"));
 near();await wait(()=>run("calls.some(([o,a])=>o==='catalog'&&a.extra?.skip==='64')"));
 const m=tiles().at(-2);m.focus();const y=all.main.scrollTop;await delay(145);
 if(!m.isConnected||doc.activeElement!==m)console.log(m.catalogItem,doc.activeElement.catalogItem,y,all.main.scrollTop,all.main.textContent.slice(0,130));assert.ok(m.isConnected&&doc.activeElement===m);
 assert.equal(y,all.main.scrollTop);
 assert.equal(run("calls.filter(([op,a])=>op==='catalog'&&a.extra?.skip==='64').length"),1);
 assert.match(all.main.textContent,/160 titles loaded/);
 for(const name of ['Reality TV','True Crime']){
  await open(name);keyboard();await delay(160);const count=Number(all.main.textContent.match(/(\d+) of /)[1]);assert.ok(count>=48&&count<=144);near();
  await wait(()=>all.main.textContent.includes((count+48)+' of'));assert.doesNotMatch(all.main.textContent,/Load more|More from TMDB/i)
 }
 for(const [name,args,op] of [['Network Shows',{network:{id:'abc',label:'ABC'}},'networkCatalog'],['Discovery',{type:'series',mode:'Genres',genre:'Drama'},'mazeExplore'],['Discovery',{type:'series',mode:'A–Z'},'discovery'],['Discovery',{type:'series',mode:'Popular',provider:12},'discovery']]){
  run('calls.length=0');await open(name,args);if(name==='Network Shows')keyboard();await delay(175);near();await wait(()=>run("calls.some(([op,a])=>op==='"+op+"'&&a.page===2)"));await delay(125);
  if(args.mode==='A–Z'){const titles=tiles().sort((a,b)=>a.dataset.index-b.dataset.index).map(t=>t.catalogItem.name);assert.deepEqual([...new Set(titles)].sort(),titles)}
 }
 run('calls.length=0;injectFailure=true');
 await open('Browse',{type:'movie',service:{id:'stream',label:'Stream'}});near();
 const retry=()=>all.main.querySelectorAll('button').find(b=>b.textContent.startsWith('Retry'));
 await wait(retry);retry().onclick();await wait(()=>all.main.textContent.includes('128 titles loaded'));
 assert.equal(run("calls.filter(([o,a])=>o==='service'&&a.page===1).length"),1);
 await open('Search',{query:'Title'});await delay(220);keyboard();
 run('route.dispose()');
 console.log(JSON.stringify({tv,width,height,posters,cold,warm,result:'PASS'}))
}
(async()=>{for(const [tv,w,h] of [[true,1620,990],[false,388,782],[false,845,355]])await verify(tv,w,h)})().catch(e=>{console.error(e.stack.slice(0,1350));process.exit(1)});
