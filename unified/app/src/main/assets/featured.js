'use strict';
// A single landscape image fills the featured viewport. Detail pages keep their own presentation.
function featuredSources(host,v){
  if(!v)return [];
  const i=v.item;
  const urls=new Set();
  for(const source of [i.background,i.backdrop,i.landscapePoster,i.banner,v.picture,i.still,i.thumbnail]){
   const src=url(source);
   if(!src||src===i.poster||src===i.logo||/\/poster(?:s)?\//i.test(src))continue;
   // Preserve the provider URL as a fallback. Never rewrite signed URLs.
   if(/^https:\/\/image\.tmdb\.org\/t\/p\/(?:w\d+|original)\/[^?#]+$/i.test(src)){
    const target=(Owl.tv()||host.clientWidth*devicePixelRatio>780)?'/w1280/':'/w780/';
    urls.add(src.replace(/\/(?:w\d+|original)\//,target));
   }
   if(/^https:\/\/images\.metahub\.space\/background\/(?:small|medium|large)\/tt\d+\/img$/i.test(src)){
    if(Owl.tv()||host.clientWidth*devicePixelRatio>1280)
     urls.add(src.replace(/\/background\/[^/]+\//,'/background/large/'));
   }
   urls.add(src);
  }
  // A known IMDb title can also use its own Cinemeta landscape. Do not infer IDs from names.
  const imdb=[i.imdb_id,i.imdbId,i.id].find(id=>/^tt\d{5,12}$/.test(id||''));
  if(imdb&&!Array.from(urls).some(x=>x.includes('images.metahub.space/background/')))
   urls.add('https://images.metahub.space/background/large/'+imdb+'/img');
  return Array.from(urls);
 }

function featuredBackdrop(host){
 const veil=host.querySelector('.heroVeil')||el('div','heroVeil');if(!veil.parentNode)add(host,veil);
 let pending=null,visible=null,point=null,active='',timer=0;
 function position(){
  if(!visible)return;
  const w=host.clientWidth,h=host.clientHeight,iw=visible.naturalWidth,ih=visible.naturalHeight;
  if(!w||!h||!iw||!ih)return;
  const scale=Math.max(w/iw,h/ih);
  const clamp=n=>Math.min(1,Math.max(0,n));
  function offset(size,extent,focal,target,fallback){
   if(extent<=size||!Number.isFinite(focal)||focal<0||focal>1)return fallback;
   return 100*clamp((extent*focal-size*target)/(extent-size));
  }
  const portrait=innerHeight>innerWidth;
  // With no supplied focal point, favour the upper third of wide cast portraits.
  const x=offset(w,iw*scale,point?.x,portrait ? .55 : .64,portrait?55:50);
  const y=offset(h,ih*scale,point?.y,portrait ? .37 : .44,portrait?32:clamp(.31-h/(ih*scale)*.10)*100);
  visible.style.objectPosition=x+'% '+y+'%';
 }
 function cancel(){
  clearTimeout(timer);
  if(pending){pending.onload=pending.onerror=null;pending.removeAttribute('src');pending=null}
 }
 const resize=typeof ResizeObserver==='function'?new ResizeObserver(position):null;
 if(resize)resize.observe(host);else window.addEventListener('resize',position);
 function show(candidates,item={},ready=()=>{},missing=()=>{}){
  cancel();
  const urls=candidates.slice(),deadline=Date.now()+6500;
  const commit=()=>{point=item.backdropFocus||item.focalPoint;position();ready()};
  function next(){
   cancel();
   const src=urls.shift();
   if(!src||Date.now()>=deadline){missing();return}
   if(src===active){commit();return}
   const art=el('img','heroArt');
   pending=art;art.alt='';art.referrerPolicy='no-referrer';art.decoding='async';art.fetchPriority='high';
   art.onload=async()=>{
    if(pending!==art)return;
    if(!art.naturalHeight||art.naturalWidth<(Owl.tv()?780:640)||art.naturalWidth/art.naturalHeight<1.45||art.naturalWidth/art.naturalHeight>3.4){next();return}
    // Keep the current bitmap until the replacement is ready for a paint.
    if(art.decode)try{await art.decode()}catch{if(pending===art)next();return}
    if(pending!==art)return;
    clearTimeout(timer);pending=null;art.onload=art.onerror=null;
    visible?.remove();visible=art;active=src;
    host.insertBefore(art,veil);host.classList.add('hasBackdrop');commit();
   };
   art.onerror=()=>{if(pending===art)next()};
   timer=setTimeout(next,Math.min(3800,deadline-Date.now()));art.src=src;
  }
  next();
 }
 show.clear=()=>{cancel();visible?.remove();active='';visible=null;host.classList.remove('hasBackdrop')};
 show.dispose=()=>{cancel();resize?.disconnect();window.removeEventListener('resize',position)};
 return show;
}

function featuredCarousel(host,view){
 host.className='hero featuredCarousel';host.tabIndex=0;host.setAttribute('role','region');host.setAttribute('aria-roledescription','carousel');host.setAttribute('aria-label','Featured releases');
 let queuedRows=null,entries=[],index=0,timer=0,probeTimer=0,serial=0,held=false,touch=false,origin=null,hover=false,waiting=false,disposed=false,lastDay='';
 const preloaded=new Map(),sources=new Map(),trailerIds=new Map();
 const present=featuredBackdrop(host);
 const body=el('div','heroText'),tag=el('div','over'),name=el('h1','','Featured releases'),logo=el('img','featuredTitle'),facts=el('small',''),synopsis=el('p',''),brand=el('img','featuredService'),bar=el('div','actions featureActions'),dots=el('div','featureDots');
 logo.alt='';brand.alt='';logo.hidden=true;brand.hidden=true;facts.textContent='Loading release dates…';
 let displayed=null,loading=false;
 const current=()=>displayed,item=()=>releaseItem(current());
 const info=btn('More Info',()=>openPage('Details',{item:item(),parent:'Home'}),'act primary');
 const watch=btn('▶ Watch Now',()=>openPage('Details',{item:item(),parent:'Home',autoplay:true}));
 const trailer=btn('Watch Trailer',()=>{const id=trailerIds.get(current().eventId)||item().trailerId;if(id)call('external',{url:'https://www.youtube.com/watch?v='+id})});
 const list=btn('+ My List',()=>{flip('watchlist',item());list.textContent=member('watchlist',item())?'✓ My List':'+ My List'});
 const remind=btn('Remind Me',()=>reminderDialog(current()));add(bar,info,watch,trailer,list,remind);bar.hidden=true;
 const prev=btn('‹',()=>move(-1),'featureArrow prev'),next=btn('›',()=>move(1),'featureArrow next');prev.setAttribute('aria-label','Previous featured title');next.setAttribute('aria-label','Next featured title');prev.hidden=next.hidden=true;
 add(body,tag,logo,name,facts,synopsis,bar);add(host,body,brand,prev,next,dots);
 const connected=()=>!disposed&&host.isConnected&&!document.hidden;
 function paused(){return navigationOpen()||!shade.hidden||touch||hover||(Owl.tv()&&(held||host.contains(document.activeElement)))}
 function arm(){clearTimeout(timer);
  if(queuedRows&&connected()&&!paused()){const rows=queuedRows;queuedRows=null;set(rows);return}
  if(!connected()||loading||entries.length<2||paused())return;
  timer=setTimeout(()=>{if(!connected())return;if(!paused())move(1,false);else arm()},8000)}
 function scheduleProbe(){clearTimeout(probeTimer);if(connected()&&entries.length)probeTimer=setTimeout(()=>probe(serial),850)}
 function backdropCandidates(v){return featuredSources(host,v)}
 function backdrop(v){return backdropCandidates(v)[0]||''}
 function neighbors(){if(Owl.tv()){preloaded.clear();return}const keep=new Set();if(entries.length>1)for(const step of [1]){const u=backdrop(entries[(index+step+entries.length)%entries.length]);if(u&&u!==backdrop(current()))keep.add(u)}
  for(const u of preloaded.keys())if(!keep.has(u))preloaded.delete(u);for(const u of keep)if(!preloaded.has(u)){const im=new Image();im.referrerPolicy='no-referrer';im.fetchPriority="low";im.src=u;preloaded.set(u,im)}}
 function showAction(button,visible){if(!visible&&shade.hidden&&document.activeElement===button)okFocus(info);button.hidden=!visible}
 function rebuildDots(){
  clear(dots);
  entries.forEach((v,n)=>{const dot=btn('',()=>{index=n;render();scheduleProbe()},'featureDot');dot.setAttribute('aria-label','Show '+v.item.name);dot.tabIndex=-1;add(dots,dot)});
 }
 function render(direction=1){
  if(!entries.length||disposed)return;
  clearTimeout(timer);clearTimeout(probeTimer);
  const v=entries[index],gen=++serial;
  loading=true;
  present(backdropCandidates(v),v.item,()=>{
   if(disposed||gen!==serial)return;
   loading=false;displayed=v;paint(v,gen)
  },()=>{
   if(disposed||gen!==serial)return;
   // A failed landscape cannot replace a working slide or point its buttons at a different film.
   loading=false;
   entries.splice(index,1);rebuildDots();
   if(entries.length){
    index=(index+(direction<0?-1:0)+entries.length)%entries.length;render(direction);return
   }
   prev.hidden=next.hidden=true;preloaded.clear();
   if(displayed){entries=[displayed];index=0;rebuildDots();paint(displayed,gen);return}
   present.clear();bar.hidden=true;facts.textContent='Featured artwork is currently unavailable.'
  });
 }
 function paint(v,gen){
  const i=v.item,day=pacificDay(),up=v.day>day||(v.at&&v.at>Date.now());bar.hidden=false;
  tag.textContent=[up?'Coming Soon':'New Release',v.original?'Streaming original':(v.kinds||[]).includes('Season premiere')?'Season premiere':''].filter(Boolean).join(' · ');
  name.textContent=i.name;host.setAttribute('aria-label','Featured · '+i.name);name.classList.remove('srTitle');logo.hidden=true;
  if(url(i.logo)){logo.onload=()=>{if(gen===serial){logo.hidden=false;name.classList.add('srTitle')}};logo.onerror=()=>{logo.hidden=true;name.classList.remove('srTitle')};logo.src=i.logo}else logo.removeAttribute('src');
  const svc=lineup.find(s=>s.id===v.service)||networks.find(n=>n.id===v.network);if(svc){brand.src=svc.logo;brand.alt=svc.label;brand.hidden=false;brand.onerror=()=>{brand.hidden=true}}else{brand.hidden=true;brand.removeAttribute('src')}
  facts.textContent=[dateLabel(v.day,{month:'short',day:'numeric',year:'numeric'}),v.channel,(i.genres||[]).slice(0,2).join(' · ')].filter(Boolean).join('  ·  ');
  synopsis.textContent=v.summary||i.description||'';list.textContent=member('watchlist',i)?'✓ My List':'+ My List';
  showAction(trailer,!!(i.trailerId||trailerIds.get(v.eventId)));showAction(remind,v.day>=day);showAction(watch,!up&&sources.get(v.eventId)===true);
  prev.hidden=next.hidden=entries.length<2;Array.from(dots.children).forEach((dot,n)=>{dot.classList.toggle('selected',n===index);dot.setAttribute('aria-current',n===index?'true':'false')});
  if(Owl.tv()&&document.activeElement===host&&shade.hidden&&!navigationOpen()&&!bar.hidden)okFocus(info);
  neighbors();arm();if(held||hover||touch)scheduleProbe()
 }
 function move(n,manual=true){if(!entries.length||navigationOpen())return;index=(index+n+entries.length)%entries.length;render(n);if(manual)scheduleProbe()}
 async function probe(gen){
  if(!connected()||gen!==serial||loading||!displayed||!entries.length)return;const v=current(),i=v.item;
  if(!i.trailerId&&!trailerIds.has(v.eventId)){
   trailerIds.set(v.eventId,'');try{const m=await call('meta',{id:i.id,type:i.type,owner:i.owner});const t=(m.trailers||[]).find(x=>/^youtube$/i.test(x.site||'YouTube')&&/^[A-Za-z0-9_-]{11}$/.test(x.key||x.id||x.source));if(t)trailerIds.set(v.eventId,t.key||t.id||t.source)}catch(e){}
   if(gen!==serial||!connected())return;showAction(trailer,!!trailerIds.get(v.eventId))
  }
  if(v.day>pacificDay()||(v.at&&v.at>Date.now())||sources.has(v.eventId))return;
  sources.set(v.eventId,false);
  try{const found=await releasePlayable(v);sources.set(v.eventId,found);if(gen===serial&&connected())showAction(watch,found)}catch(e){sources.delete(v.eventId)}
 }
 function set(rows){
  const array=rows.filter(v=>v.item&&backdropCandidates(v).length&&/^\d{4}-\d{2}-\d{2}$/.test(v.day));if(!array.length)return;
  if(dialog.classList.contains('resumePrompt')||entries.length&&paused()){queuedRows=array;return}
  const active=current()&&current().eventId;entries=array.slice(0,12);index=Math.max(0,entries.findIndex(v=>v.eventId===active));
  rebuildDots();render()
 }
 async function refresh(){
  if(waiting||!connected())return;waiting=true;
  try{const snapshot=await call('featuredSnapshot');if(!connected())return;if(snapshot.items.length)set(snapshot.items);
   if(!entries.length){const preview=[];for(const type of ['movie','series']){const a={owner:'cinema',id:'year',type,extra:{genre:pacificDay().slice(0,4)}};try{const data=JSON.parse(Owl.cached('catalog|'+JSON.stringify(a))||'null');for(const i of data?data.data.items:[]){const day=(i.releaseDate||'').slice(0,10);if(day>=addDays(pacificDay(),-65)&&day<=addDays(pacificDay(),240))preview.push({eventId:(type==='movie'?'film:':'feature:series:')+i.id,item:i,day,kinds:[],source:'Cinemeta'})}}catch(e){}}set(preview)}
   if(!entries.length){const extra={genre:pacificDay().slice(0,4)};call('catalog',{owner:'cinema',id:'year',type:'movie',extra}).then(data=>{
    if(!connected()||entries.length)return;const candidates=[];for(const i of data.items||[]){const day=(i.releaseDate||'').slice(0,10);if(day>=addDays(pacificDay(),-65)&&day<=addDays(pacificDay(),240))candidates.push({eventId:'film:'+i.id,item:i,day,kinds:[],source:'Cinemeta'})}set(candidates)
   }).catch(()=>{})}
   if(!entries.length)facts.textContent='Featured artwork is currently unavailable.';
   if(!snapshot.fresh){const v=await call('featured');if(connected()&&v.items.length)set(v.items)}lastDay=pacificDay()
  }catch(e){if(connected()&&!entries.length)facts.textContent='Verified featured releases are currently unavailable.'}finally{waiting=false}
 }
 host.addEventListener('keydown',ev=>{if(typeof tvRemote!=='undefined')return;if(ev.key==='ArrowLeft'||ev.key==='ArrowRight'){ev.preventDefault();ev.stopPropagation();move(ev.key==='ArrowLeft'?-1:1);return}
  if(ev.key==='Enter'&&ev.target===host&&displayed){ev.preventDefault();info.click();return}
  if(['ArrowUp','ArrowDown'].includes(ev.key)){const buttons=[host,...Array.from(bar.children).filter(b=>!b.hidden)],n=buttons.indexOf(ev.target),to=n+(ev.key==='ArrowDown'?1:-1);if(n>=0&&to>=0&&to<buttons.length){ev.preventDefault();ev.stopPropagation();okFocus(buttons[to])}}
 });
 host.addEventListener('focusin',()=>{held=true;if(Owl.tv())clearTimeout(timer);else arm();scheduleProbe()});
 host.addEventListener('focusout',()=>setTimeout(()=>{held=host.contains(document.activeElement);arm()},0));
 host.addEventListener('mouseenter',()=>{if(Owl.tv()&&window.matchMedia('(hover: hover)').matches){hover=true;clearTimeout(timer);scheduleProbe()}});
 host.addEventListener('mouseleave',()=>{hover=false;arm()});
 host.addEventListener('touchstart',ev=>{const p=ev.touches[0];if(p)origin=[p.clientX,p.clientY];touch=true;clearTimeout(timer)},{passive:true});
 host.addEventListener('touchend',ev=>{touch=false;const p=ev.changedTouches[0];if(p&&origin){const dx=p.clientX-origin[0],dy=p.clientY-origin[1];if(Math.abs(dx)>40&&Math.abs(dx)>Math.abs(dy)*1.3){ev.preventDefault();move(dx<0?1:-1)}}origin=null;arm();scheduleProbe()},{passive:false});
 host.addEventListener('touchcancel',()=>{touch=false;origin=null;arm()});
 const visibility=()=>{if(!connected())clearTimeout(timer);else{if(lastDay!==pacificDay())refresh();arm()}};
 const popup=new MutationObserver(arm);popup.observe(shade,{attributes:true,attributeFilter:['hidden']});
 const navigation=()=>{touch=false;origin=null;hover=false;arm()};document.addEventListener('niteowl-navigation',navigation);document.addEventListener('visibilitychange',visibility);const daily=setInterval(()=>{if(connected()&&lastDay!==pacificDay())refresh()},60000);
 view.onReturn=()=>{if(entries.length)render();if(!entries.length||lastDay!==pacificDay())refresh()};
 view.dispose=()=>{disposed=true;present.dispose();clearTimeout(timer);clearTimeout(probeTimer);clearInterval(daily);popup.disconnect();document.removeEventListener('niteowl-navigation',navigation);document.removeEventListener('visibilitychange',visibility);preloaded.clear()};
 refresh();
}
