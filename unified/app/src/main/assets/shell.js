'use strict';
const pageToken=Niteowl.session();
const uiCache=new Map();const Owl={tv:()=>Niteowl.tv(),get:key=>{if(uiCache.has(key))return uiCache.get(key);const v=Niteowl.get(pageToken,key);uiCache.set(key,v);return v},set:(key,value)=>{uiCache.set(key,String(value));Niteowl.set(pageToken,key,value)},cached:key=>Niteowl.cached(key),call:(n,op,args)=>Niteowl.call(pageToken,n,op,args)};
let profileGate=false;
let browsingRail=false;
function navigationOpen(){return browsingRail||document.body.classList.contains('drawer')}
function notifyNavigation(){document.dispatchEvent(new Event('niteowl-navigation'))}
function setRailBrowsing(on){if(browsingRail!==on){browsingRail=on;notifyNavigation()}}
function setDrawer(open){
 if(typeof tvRemote!=="undefined"){tvRemote.drawer(open);return}
 const changed=document.body.classList.contains('drawer')!==open;
 document.body.classList.toggle('drawer',open);
 by('menu').setAttribute('aria-expanded',String(open));
 browsingRail=false;
 if(changed&&open)okFocus(nav.querySelector('.current'));
 if(changed&&!open&&rail.contains(document.activeElement)&&!rail.offsetWidth)okFocus(by('menu'));
 notifyNavigation();
}
const by=id=>document.getElementById(id), main=by('main'), rail=by('rail'), nav=by('nav'), shade=by('shade'), dialog=by('dialog');
const requests=new Map(), stack=[], lineup=[], networks=[], sections=[['Home','⌂'],['Search','⌕'],['Trakt','◈'],['Continue Watching','▷'],['Movies','▣'],['TV Shows','▤'],['Reality TV','◉'],['True Crime','◎'],['Release Calendar','▦'],['Streaming Services','▦'],['TV Networks','▤'],['Favorites','♡'],['Settings','⚙'],['Profiles','◉']];
let seq=0, route=null, root=null, modalCleanup=null, prevFocus=null, toastTimer;
function el(tag,cls,txt){const x=document.createElement(tag);if(cls)x.className=cls;if(txt!=null)x.textContent=String(txt);return x}
function add(p,...xs){xs.forEach(x=>{if(x)p.appendChild(x)});return p}
function btn(s,fn,cls='act'){let b=el('button',cls,s);b.type='button';b.onclick=()=>{try{Promise.resolve(fn()).catch(err=>{if(err.name!=='AbortError')note(err.message)})}catch(err){if(err.name!=='AbortError')note(err.message)}};return b}
// Coalesce only reads. Authentication, settings writes and playback commands remain independent.
const niteowlReadOps=new Set(['catalogSnapshot','lineup','networks','profileState','addons','providers','playbackProviders','manifest','catalog','service','ranks','netflix','meta','airings','language','lookup','indexSearch','discovery','networkCatalog','providerIds','watchIds','enrich','watchExplore','mazeExplore','publicAnticipated','featuredSnapshot','featured','calendarSources','calendarRead','calendarPage','comingSources','comingRead','comingPage','traktStatus','traktRows','traktCalendarRead','traktCalendarRefresh','matchedSources','sources','officialVideos']);
const inflightReads=new Map(),pausedReadJobs=new Set();
const immediateReadOps=new Set(['catalogSnapshot','lineup','networks','profileState','addons','providers','playbackProviders','calendarSources','calendarRead','comingSources','comingRead','featuredSnapshot','indexSearch','traktStatus','traktCalendarRead','matchedSources','sources','officialVideos']);
function stableArgs(v){if(Array.isArray(v))return '['+v.map(stableArgs).join(',')+']';if(v&&typeof v==='object')return '{'+Object.keys(v).sort().filter(k=>v[k]!==undefined).map(k=>JSON.stringify(k)+':'+stableArgs(v[k])).join(',')+'}';return JSON.stringify(v)}
function requestAborted(){const e=new Error('Request cancelled');e.name='AbortError';return e}
function stopNativeRead(job){if(niteowlReadOps.has(job.op)&&typeof Niteowl.cancel==='function')try{Niteowl.cancel(pageToken,job.n)}catch(_){}}
function finishRequest(job,value,error){
 if(job.done)return;job.done=true;pausedReadJobs.delete(job);clearTimeout(job.timer);requests.delete(job.n);if(job.key&&inflightReads.get(job.key)===job)inflightReads.delete(job.key);
 const listeners=Array.from(job.listeners);job.listeners.clear();for(const listener of listeners){listener.cleanup();if(error)listener.reject(error);else listener.resolve(listeners.length>1&&value&&typeof value==='object'?JSON.parse(JSON.stringify(value)):value)}
}
function call(op,a={},options={}){
 const signal=options.signal;if(signal&&signal.aborted)return Promise.reject(requestAborted());
 const k=niteowlReadOps.has(op)?op+'|'+stableArgs(a):null;let job=k&&inflightReads.get(k),start=!job;
 if(!job){job={n:++seq,op,key:k,listeners:new Set(),done:false};requests.set(job.n,job);if(k)inflightReads.set(k,job);
  const slow=['matchedSources','featured','calendarPage','comingPage','traktSync','traktCalendarRefresh','enrich','meta'].includes(op);
  job.timer=setTimeout(()=>{stopNativeRead(job);const e=new Error('This request took too long. Please try again.');e.name='TimeoutError';finishRequest(job,null,e)},slow?120000:60000);
 }
 return new Promise((resolve,reject)=>{
  const listener={resolve,reject,owner:route,cancel:()=>abort(),cleanup:()=>signal&&signal.removeEventListener('abort',abort)};
  function abort(){if(!job.listeners.delete(listener))return;listener.cleanup();reject(requestAborted());if(!job.listeners.size){stopNativeRead(job);finishRequest(job,null,requestAborted())}}
  job.listeners.add(listener);if(signal)signal.addEventListener('abort',abort,{once:true});
  if(start)try{job.args=JSON.stringify(a);if(niteowlReadOps.has(op)&&!immediateReadOps.has(op)&&(browseSuspended||document.hidden)){clearTimeout(job.timer);requests.delete(job.n);pausedReadJobs.add(job)}else Owl.call(job.n,op,job.args)}catch(e){finishRequest(job,null,e)}
 });
}
window.onReply=(n,r)=>{const job=requests.get(n);if(!job)return;
 if(r.paused&&niteowlReadOps.has(job.op)){requests.delete(n);clearTimeout(job.timer);pausedReadJobs.add(job);if(!browseSuspended&&!document.hidden)resumeReadJobs();return}
 finishRequest(job,r.value,r.ok?null:Error(r.error||'Request unavailable.'))
};
function resumeReadJobs(){if(browseSuspended||document.hidden)return;for(const job of Array.from(pausedReadJobs)){
 pausedReadJobs.delete(job);if(job.done||!job.listeners.size)continue;job.n=++seq;requests.set(job.n,job);
 job.timer=setTimeout(()=>{stopNativeRead(job);const e=new Error('This request took too long. Please try again.');e.name='TimeoutError';finishRequest(job,null,e)},120000);
 try{Owl.call(job.n,job.op,job.args)}catch(e){finishRequest(job,null,e)}
}};
function read(k,d){try{const raw=Owl.get(k);return raw?JSON.parse(raw):d}catch(e){return d}}
function write(k,v){Owl.set(k,JSON.stringify(v))}
function pref(k,d){return Owl.get(k)||d}
function note(s){if(!s)return;by('toast').textContent=s;by('toast').style.display='block';clearTimeout(toastTimer);toastTimer=setTimeout(()=>by('toast').style.display='none',3500)}
function url(x){return typeof x==='string'&&/^https:\/\//i.test(x)?x:''}
let browseSuspended=document.hidden;
const imageQueue=new Set(),imageJobs=new Map(),deferredRows=new Set();let imageActive=0;
function drainImages(){
 if(browseSuspended||document.hidden)return;
 while(imageActive<12&&imageQueue.size){const i=imageQueue.values().next().value;imageQueue.delete(i);if(!i.isConnected||!i.dataset.url)continue;
  let src=i.dataset.url;delete i.dataset.url;
  if(src.startsWith('https://image.tmdb.org/t/p/w500/')){
   const pixels=(i.parentElement?.clientWidth||220)*(window.devicePixelRatio||1);
   if(pixels<=342)src=src.replace('/w500/',pixels<=185?'/w185/':'/w342/');
  }imageActive++;let done=false;
  const release=()=>{if(done)return;done=true;clearTimeout(timer);i.removeEventListener('load',release);i.removeEventListener('error',release);imageJobs.delete(i);imageActive--;drainImages()};
  const timer=setTimeout(release,9000);imageJobs.set(i,release);i.addEventListener('load',release);i.addEventListener('error',release);i.loading='eager';i.src=src;
 }
}
function queueImage(i){if(!i.dataset.url||!i.isConnected)return;imageQueue.add(i);drainImages()}
const pendingImages=window.IntersectionObserver?new IntersectionObserver(entries=>{for(const e of entries)if(e.isIntersecting){pendingImages.unobserve(e.target);queueImage(e.target)}},{root:main,rootMargin:'170px'}):null;
function img(src,alt='',cls=''){
 if(!url(src)&&!/^art\//.test(src||''))return null;let i=el('img',cls);i.alt=alt;i.loading='lazy';i.decoding='async';i.referrerPolicy='no-referrer';const original=src;
 if(cls&&src.indexOf('https://images.metahub.space/poster/small/')===0)src=src.replace('/small/','/medium/');
 i.onerror=()=>{if(!i.hasAttribute('src'))return;if(i.src!==original&&i.getAttribute('src')!==original){i.src=original;src=original}else if(!i.dataset.retried){i.dataset.retried='1';const retrySrc=original;setTimeout(()=>{if(i.isConnected&&i.naturalWidth===0)i.src=retrySrc},1000)}else i.remove()};
 if(pendingImages&&!cls&&!src.startsWith('art/')){i.dataset.url=src;pendingImages.observe(i)}else i.src=src;return i;
}
function pauseDeferred(page,dispose=false){
 if(!page)return;for(const job of deferredRows)if(page===job.node||page.contains(job.node)){job.observer&&job.observer.disconnect();clearTimeout(job.timer);if(dispose)deferredRows.delete(job)}
 if(pendingImages)for(const i of page.querySelectorAll('img[data-url]'))pendingImages.unobserve(i);
 for(const i of imageQueue)if(page.contains(i)||!i.isConnected)imageQueue.delete(i);
 for(const [i,release] of imageJobs)if(page.contains(i)){
  if(!i.complete){if(!dispose)i.dataset.url=i.getAttribute('src');i.removeAttribute('src')}
  release();
 }
}
function resumeDeferred(page){
 if(!page||browseSuspended||document.hidden)return;for(const job of deferredRows)if(job.node.isConnected&&(page===job.node||page.contains(job.node)))job.arm();
 if(pendingImages)for(const i of page.querySelectorAll('img[data-url]'))pendingImages.observe(i);drainImages();
}
function setBrowseSuspended(on){browseSuspended=on;if(on){pauseDeferred(root)}else{resumeReadJobs();resumeDeferred(root)}}
window.addEventListener('niteowl:background',()=>setBrowseSuspended(true));window.addEventListener('niteowl:foreground',()=>{uiCache.clear();setBrowseSuspended(false)});
document.addEventListener('visibilitychange',()=>setBrowseSuspended(document.hidden));
function disposeRoute(r){if(!r||r._disposed)return;r._disposed=true;for(const job of new Set([...requests.values(),...pausedReadJobs]))if(niteowlReadOps.has(job.op))for(const listener of Array.from(job.listeners))if(listener.owner===r)listener.cancel();pauseDeferred(r.node,true);if(r.dispose)r.dispose()}

const tidy=s=>s==null||s==='null'?'':String(s), key=i=>i.type+'|'+i.id;
function okFocus(x){if(x&&x.isConnected){try{x.focus({preventScroll:true})}catch(e){x.focus()}}}
function prepareTouchSearch(field){
 function lock(){
  field.readOnly=true;field.inputMode='none';
 }
 function edit(){
  if(!field.readOnly)return;
  const focused=document.activeElement===field;
  if(focused)field.blur();
  field.readOnly=false;field.inputMode='search';
  if(focused)okFocus(field);
 }
 field.dataset.touchSearch='1';
 field.addEventListener('blur',lock);
 field.addEventListener('pointerdown',edit);
 field.addEventListener('click',()=>{edit();okFocus(field)});
 field.addEventListener('keydown',e=>{
  if(field.readOnly&&e.key==='Enter'){
   e.preventDefault();e.stopImmediatePropagation();edit();
  }
 },true);
 lock();
}
function formInput(placeholder,value='',type='text'){if(type==='date'&&typeof tvRemote!=='undefined')return tvRemote.date(placeholder,value);const x=el('input','wide');x.type=type;x.placeholder=placeholder;x.setAttribute('aria-label',placeholder);x.autocomplete='off';x.value=value;
 if(type==='search'||/^(search|find|filter)\b/i.test(placeholder))prepareTouchSearch(x);
 return x}
function select(values,current,fn,label){if(typeof tvRemote!=='undefined')return tvRemote.select(values,current,fn,label);const s=el('select');s.setAttribute('aria-label',label||'Select');for(const val of values){let [id,name]=Array.isArray(val)?val:[val,val];let o=el('option','',name);o.value=id;if(String(id)===String(current))o.selected=true;s.appendChild(o)}s.onchange=()=>fn(s.value);return s}
function empty(p,s){add(p,el('p','empty',s))}
function heading(p,title,sub,over){return sectionHeading(p,title,sub,over)}
function section(p,title,caption){let s=el('section','section'),h=el('div','sectionHead');add(h,el('h2','',title));if(caption)add(h,el('small','',caption));add(s,h);add(p,s);return s}
function actions(p,...bs){return add(p,add(el('div','actions'),...bs))}
function clear(p){if(p!==main)pauseDeferred(p,true);while(p.firstChild)p.removeChild(p.firstChild)}
function openModal(title,setup,cleanup){
 if(dialog.classList.contains('resumePrompt'))return;
 if(!shade.hidden)closeModal();prevFocus=document.activeElement;clear(dialog);add(dialog,el('h2','',title));shade.hidden=false;modalCleanup=cleanup||null;setup(dialog);
 if(!dialog.classList.contains('resumePrompt')){
  const heading=dialog.firstChild;
  setTimeout(()=>{if(dialog.firstChild===heading)okFocus(dialog.querySelector('input,button,select'))},15);
 }
}
function closeModal(){if(shade.hidden)return false;shade.hidden=true;const f=modalCleanup;modalCleanup=null;if(f)f();clear(dialog);okFocus(prevFocus);return true}
function confirmAction(title,msg,fn){openModal(title,d=>{add(d,el('p','',msg));actions(d,btn('Cancel',closeModal),btn('Confirm',()=>{closeModal();return fn()},'act primary'))})}
function openPage(name,opts={},replace=false){
 if(dialog.classList.contains('resumePrompt'))return;
 closeModal();setDrawer(false);if(route){route.scroll=main.scrollTop;route.focus=document.activeElement;route.node=root;if(route.onLeave)route.onLeave();pauseDeferred(root);if(!replace)stack.push(route);else disposeRoute(route)}
 route=Object.assign({name},opts);root=el('div','page');clear(main);main.scrollTop=0;add(main,root);markNav();paint(route,root);if(typeof tvRemote!=='undefined')tvRemote.pageReady(root);else if(Owl.tv())okFocus(nav.querySelector('.current'))
}
function navTo(name){if(profileGate&&name!=='Profiles')return;if(route&&route.name===name&&!route.viewAll){setDrawer(false);return}openPage(name,{},true);stack.forEach(disposeRoute);stack.length=0}
function back(){if(typeof tvRemote!=="undefined"&&tvRemote.back())return true;if(closeModal())return true;if(document.body.classList.contains('drawer')){setDrawer(false);return true}
 if(profileGate)return false;if(stack.length){route.node=root;disposeRoute(route);route=stack.pop();root=route.node;clear(main);add(main,root);markNav();main.scrollTop=route.scroll;okFocus(route.focus);resumeDeferred(root);if(route.onReturn)route.onReturn();return true}
 if(route&&route.name!=='Home'){navTo('Home');return true}return false}
window.goBack=back;
function markNav(){Array.from(nav.children).forEach(b=>{b.classList.toggle('current',b.dataset.name===(route.parent||route.name))})}
function later(p,fn){
 const job={node:p,observer:null,timer:0,arm:()=>{if(browseSuspended||document.hidden)return;if(job.observer){job.observer.observe(p)}else job.timer=setTimeout(run,120)}};
 function run(){if(browseSuspended||document.hidden||!p.isConnected)return;job.observer&&job.observer.disconnect();deferredRows.delete(job);Promise.resolve().then(fn).catch(e=>{if(e.name!=='AbortError'&&p.isConnected)empty(p,e.message)})}
 if(window.IntersectionObserver)job.observer=new IntersectionObserver(a=>{if(a.some(e=>e.isIntersecting))run()},{root:main,rootMargin:'160px'});
 deferredRows.add(job);job.arm();
}
async function cached(op,a,render){
 const args=Object.assign({},a);delete args.force;const v=op+'|'+JSON.stringify(args),owner=route;let existing;
 try{existing=await call('catalogSnapshot',{key:v})}catch(e){if(e.name==='AbortError')return}
 if(owner&&owner._disposed)return;
 if(existing){render(existing.data);if(Date.now()-existing.time<300000&&!a.force)return}
 try{const data=await call(op,Object.assign({},a,{viewKey:v}));if(owner&&owner._disposed)return;if(!existing||JSON.stringify(existing.data)!==JSON.stringify(data))render(data)}catch(err){if(!existing&&err.name!=='AbortError')throw err}
}
function card(i,rank){const b=btn('',()=>openPage('Details',{item:b.catalogItem||i,parent:route.parent||route.name}),'tile');b.setAttribute('aria-label',i.name);const photo=el('div','photo'+(rank?' ranked':''));add(photo,img(i.poster));if(rank)add(photo,el('b','num',rank));if(i.position&&i.duration){let g=el('div','gauge');g.style.width=Math.min(100,i.position/i.duration*100)+'%';add(photo,g)}add(b,photo,el('div','caption',i.name),el('small','',i.episodeLabel||[tidy(i.releaseInfo).slice(0,4),(i.genres||[])[0]].filter(Boolean).join(' · ')));if(typeof tvRemote!=='undefined')tvRemote.posterDetails(b,i);return b}
function showStrip(p,items,rank=false){
 const rows=distinctTitles(items||[]);if(!rows.length){clear(p);empty(p,'No verified titles available.');return}
 const focused=p.contains(document.activeElement)?document.activeElement:null,scroll=p.scrollLeft;
 const nodes=new Map(Array.from(p.children).filter(n=>n.catalogItem).map(n=>[key(n.catalogItem),n]));
 for(const n of Array.from(p.children))if(!n.catalogItem){pauseDeferred(n,true);n.remove()}
 let cursor=p.firstChild;
 rows.forEach((i,n)=>{const id=key(i);let node=nodes.get(id);nodes.delete(id);
  const signature=[i.id||'',i.name||'',i.poster||'',i.episodeLabel||'',i.position||0,i.duration||0,rank?n+1:0].join('|');
  if(!node){node=card(i,rank?n+1:0)}else if(node._catalogSignature!==signature&&node!==focused&&!node.contains(focused)){const replacement=card(i,rank?n+1:0);node.replaceWith(replacement);pauseDeferred(node,true);if(cursor===node)cursor=replacement;node=replacement}
  node.catalogItem=i;if(node!==focused&&!node.contains(focused)||node._catalogSignature==null)node._catalogSignature=signature;if(node!==cursor)p.insertBefore(node,cursor);cursor=node.nextSibling;
 });
 for(const node of nodes.values()){pauseDeferred(node,true);node.remove()}
 p.scrollLeft=scroll;if(focused&&focused.isConnected)okFocus(focused);
}
function serviceCard(s){const b=btn('',()=>openPage('Hub',{service:s,parent:'Streaming Services'}),'service');b.style.setProperty('--brand',s.accent||'#463349');add(b,img(s.logo),el('b','',s.label));return b}
function home(p){const host=el('div');add(p,host);featuredCarousel(host,route);homeSections(p)}
function rankRow(p,id,type,period){const row=section(p,'Top 10 '+(type==='movie'?'Movies':'TV Shows')+(period==='week'?' This Week':' Today'));let label=el('small','muted','Score Cinema popularity'),strip=el('div','strip');add(row,label,strip);later(row,()=>cached('ranks',{service:id,type,period},r=>{label.textContent=(r.label||'').replace(/^[^·]+(?= popularity · )/,'Score Cinema');showStrip(strip,r.items,true)}).catch(e=>empty(strip,e.message)))}
function recent(i){const d=Date.parse(i.releaseDate||i.rawReleaseDate||'');let now=Date.now();return d<=now&&d>=now-90*86400000}
function releaseRow(p,type){const row=section(p,'New Release '+(type==='movie'?'Movies':'TV Shows'),'Past 90 days');const strip=el('div','strip');add(row,strip);later(row,()=>cached('catalog',{owner:'cinema',id:'year',type,extra:{genre:String(new Date().getFullYear())}},r=>showStrip(strip,r.items.filter(recent).sort(byDate).slice(0,15))).catch(e=>empty(strip,e.message)))}
function byDate(a,b){return Date.parse(b.releaseDate||b.rawReleaseDate||0)-Date.parse(a.releaseDate||a.rawReleaseDate||0)}
function paint(r,p){try{const v=r.name==='Trakt Calendar'?traktCalendar(p,r):r.name==='NEXUS AI Control Center'?nexusPage(p,r):renderPage(r,p);if(v&&v.catch)v.catch(e=>empty(p,e.message))}catch(e){empty(p,e.message)}}
let initPromise=null;
function init(){if(initPromise)return initPromise;initPromise=(async()=>{
 document.body.classList.toggle('tv',Owl.tv());sections.forEach(([s,ic])=>{let b=btn('',()=>navTo(s),'navitem');b.dataset.name=s;add(b,el('i','',ic),el('span','',s==='Favorites'?'My List':s));add(nav,b)});
 by('menu').onclick=()=>setDrawer(!document.body.classList.contains('drawer'));
 // These local bootstrap reads are independent; no metadata fetch blocks the navigation shell.
 const [cfg,channels,profiles]=await Promise.all([call('lineup'),call('networks'),call('profileState')]);
 lineup.splice(0,lineup.length,...cfg.services);networks.splice(0,networks.length,...channels);profileGate=profiles.choose;document.body.classList.toggle('choosingProfile',profileGate);
 const viewer=profiles.rows.find(v=>v.id===profiles.active);if(viewer){const navProfile=nav.querySelector('[data-name=Profiles]');navProfile.title='Switch profile · '+viewer.name;const slot=navProfile.querySelector('i');clear(slot);add(slot,avatarBadge(viewer.avatar))}
 navTo(profileGate?'Profiles':'Home');
 if(!profileGate && typeof Niteowl.homeEntry==='function'){
  let selected=null;
  try{selected=JSON.parse(Niteowl.homeEntry(pageToken)||'null')}catch(_){}
  if(selected && ['Continue Watching','Watchlist','Favorites','Viewing History','Episodes','Seasons','Profiles','Release Calendar'].includes(selected.page)){
   const page=selected.page;
   if(page==='Watchlist')openPage('Favorites',{tab:'Watchlist',parent:'Home'});
   else if(page==='Seasons')openPage('Episodes',{seasons:true,parent:'Home'});
   else openPage(page,{parent:'Home'});
  }else if(selected && selected.item && selected.item.id && ['movie','series'].includes(selected.item.type)){
   if(selected.autoplay!==true||!beginContinue(selected.item,null))openPage('Details',{item:selected.item,autoplay:selected.autoplay===true,parent:'Home'});
  }
 }
 if(!profileGate)void nexusOpenIncoming();
 })();return initPromise;
}
rail.addEventListener('focusin',ev=>{if(ev.relatedTarget&&main.contains(ev.relatedTarget))setRailBrowsing(true)});
rail.addEventListener('focusout',ev=>{if(!rail.contains(ev.relatedTarget))setRailBrowsing(false)});
rail.addEventListener('keydown',ev=>{if(ev.key==='ArrowUp'||ev.key==='ArrowDown')setRailBrowsing(true)});
document.addEventListener('keydown',ev=>{if(typeof tvRemote!=='undefined')return;if(ev.key==='Escape'||ev.key==='BrowserBack'){if(back())ev.preventDefault();return}if(!['ArrowLeft','ArrowRight','ArrowUp','ArrowDown'].includes(ev.key)||['INPUT','SELECT','TEXTAREA'].includes(document.activeElement.tagName))return;const current=document.activeElement;if(current.tagName!=='BUTTON')return;
 const dx=ev.key==='ArrowLeft'?-1:ev.key==='ArrowRight'?1:0,dy=ev.key==='ArrowUp'?-1:ev.key==='ArrowDown'?1:0;
 const parent=current.parentElement;if(dx&&parent.classList.contains('strip')){let next=dx>0?current.nextElementSibling:current.previousElementSibling;if(next){next.focus();ev.preventDefault();return}}
 const rr=current.getBoundingClientRect(),cx=rr.left+rr.width/2,cy=rr.top+rr.height/2;let best=null,score=Infinity;
 const scope=!shade.hidden?dialog:document.body.classList.contains('drawer')?rail:document;for(const b of scope.querySelectorAll('button,input,select')){if(b===current||b.disabled||!b.offsetWidth||(!shade.hidden&&!dialog.contains(b)))continue;
 const bb=b.getBoundingClientRect(),x=bb.left+bb.width/2-cx,y=bb.top+bb.height/2-cy;const along=dx?x*dx:y*dy,perp=Math.abs(dx?y:x);if(along<=3)continue;
 if(b.closest('.strip')&& !dx&&(bb.right<=main.getBoundingClientRect().left||bb.left>=window.innerWidth))continue;
 const s=along+perp*3.4;if(s<score){score=s;best=b}}
 if(best){ev.preventDefault();best.focus()}
});
