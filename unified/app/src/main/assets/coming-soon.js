'use strict';
// This screen has its own verified discovery sources. The Release Calendar remains independent.
const ComingSoonModel={
 qualifying(v,today){return !!(v&&v.item&&v.verifiedUs===true&&v.region==='US'&&/^\d{4}-\d{2}-\d{2}$/.test(v.day)&&v.day>today&&((v.item.type==='movie'&&v.firstUsRelease===true&&(v.kinds||[]).includes('Theatrical release'))||(v.item.type==='series'&&v.season===1&&v.number===1&&(v.kinds||[]).includes('Series premiere'))))},
 refs(v){const i=v.item,p=i.type+'|';return [i.id,i.playId,i.providerId,i.tmdb?'tmdb:'+i.tmdb:''].filter(x=>x&&x!=='null').map(x=>p+x)},
 merge(groups,today){const out=[],index=new Map(),parent=new Map();const root=v=>{let p=parent.get(v);if(!p)return v;const r=root(p);parent.set(v,r);return r};
  const combine=(old,v)=>{if(v.day<old.day)old.day=v.day;for(const f of ['poster','background','logo','trailerId','tmdb','playId'])if(!old.item[f]&&v.item[f])old.item[f]=v.item[f];if(v.rankSource==='Trakt anticipation'||(!old.anticipation&&v.anticipation)){old.anticipation=v.anticipation;old.rankSource=v.rankSource}if(v.popularity>old.popularity||!old.popularity)old.popularity=v.popularity;old.item.upcomingRelease=Object.assign({},old.item.upcomingRelease,{day:old.day})};
  for(const events of groups)for(const v of events){if(!this.qualifying(v,today))continue;const refs=this.refs(v),matches=Array.from(new Set(refs.map(x=>index.get(x)).filter(Boolean).map(root)));let target=matches[0];
   if(target){combine(target,v);for(const duplicate of matches.slice(1)){combine(target,duplicate);parent.set(duplicate,target)}}else{target=Object.assign({},v,{item:Object.assign({},v.item,{upcomingRelease:Object.assign({},v.item.upcomingRelease,{day:v.day})})});out.push(target)}
   for(const ref of refs)index.set(ref,target);
  }return out.filter(v=>!parent.has(v))},
 compare(a,b,ranked){if(ranked){const group=x=>x.anticipation>0?(x.rankSource==='Trakt anticipation'?0:1):2;const g=group(a)-group(b);if(g)return g;if(group(a)<2&&a.rankSource===b.rankSource&&a.anticipation!==b.anticipation)return b.anticipation-a.anticipation}return a.day.localeCompare(b.day)||a.item.name.localeCompare(b.item.name)},
 cursor(v){return JSON.stringify([v.page||1,v.offset||0,v.catalog||0])}
};
function comingOptions(v){openModal(v.item.name,d=>{
 add(d,el('p','muted',dateLabel(v.day,{month:'short',day:'numeric',year:'numeric'})+' · '+(v.channel||'U.S. theaters')));
 const show=()=>{closeModal();openPage('Details',{item:v.item,parent:'Coming Soon'})};
 const list=btn(member('watchlist',v.item)?'✓ My List':'+ My List',()=>{flip('watchlist',v.item);list.textContent=member('watchlist',v.item)?'✓ My List':'+ My List'});
 const trailer=btn(v.item.trailerId?'Watch Trailer':'Find Trailer',async()=>{
  trailer.disabled=true;
  try{let id=v.item.trailerId;if(!id){const meta=await call('meta',{id:v.item.id,type:v.item.type,owner:v.item.owner});const t=(meta.trailers||[]).find(x=>/^youtube$/i.test(x.site||'YouTube')&&/^[A-Za-z0-9_-]{11}$/.test(x.key||x.id||x.source));id=t&&(t.key||t.id||t.source)}
   if(!d.isConnected||shade.hidden)return;if(id&&/^[A-Za-z0-9_-]{11}$/.test(id)){v.item.trailerId=id;await call('external',{url:'https://www.youtube.com/watch?v='+id})}else note('No trailer is available from your configured providers.');
  }catch(e){note('Trailer information is currently unavailable.')}finally{trailer.disabled=false}
 });
 actions(d,btn('More Info',show),trailer,list,btn('Remind Me',()=>reminderDialog(v)),btn('Close',closeModal));
})}
async function comingSoon(p,r){
 p.classList.add('comingSoonPage');const initialKind=['movie','series'].includes(r.kind)?r.kind:'all';
 let kind=initialKind,epoch=0,controller=new AbortController(),jobs=[],disposed=false,active=false,lastDay=pacificDay(),timer=0,observer=null,frame=0;
 const groups=new Map(),errors=new Map(),rowNodes=new Map(),freshGroups=new Set();let target=r.viewAll?24:12,paintQueued=false,grid=null,gridKey='',attempt=0,footKey='';
 const header=el('div','comingHeader');add(header,el('div','over','ON DEMAND'),el('h1','',r.viewAll?(kind==='movie'?'Coming to Theaters':'Most Anticipated Series'):'Coming Soon'),el('small','muted','Confirmed upcoming U.S. releases'));
 const controls=el('div','comingControls'),filters=el('div','comingFilters'),status=el('p','comingStatus muted'),host=el('div','comingContent'),foot=el('div','comingFoot');
 for(const [id,label] of [['all','All'],['movie','Movies'],['series','TV Series']]){const b=btn(label,()=>{if(r.viewAll){openPage('Coming Soon',{kind:id,parent:'Coming Soon'},true);return}kind=id;mark();paint();pump()},'textAction');b.dataset.kind=id;add(filters,b)}
 const refresh=btn('↻',()=>reload(true),'textAction');refresh.setAttribute('aria-label','Refresh Coming Soon');
 const reminders=btn('♧',manageReminders,'textAction');reminders.setAttribute('aria-label','Release reminders');
 add(controls,filters,refresh,reminders);add(p,header,controls,status,host,foot);
 if(r.viewAll)grid=virtualGrid(host,item=>{const b=card(item);b.oncontextmenu=ev=>{ev.preventDefault();const v=values().find(x=>sameTitle(x.item,item));if(v)comingOptions(v)};return b});
 function live(){return active&&!disposed&&p.isConnected&&!document.hidden&&!controller.signal.aborted}
 function mark(){for(const b of filters.children)b.setAttribute('aria-pressed',String(b.dataset.kind===kind))}
 function values(){return ComingSoonModel.merge(groups.values(),pacificDay()).filter(v=>kind==='all'||v.item.type===kind)}
 function count(type){return ComingSoonModel.merge(Array.from(freshGroups,id=>groups.get(id)||[]),pacificDay()).filter(v=>v.item.type===type).length}
 function want(j){return !j.done&&!j.failed&&!j.busy&&(kind==='all'||j.kind===kind)&&(!j.started||count(j.kind)<target)}
 function waiting(){return jobs.some(j=>want(j)||j.busy)}
 function statusText(){
  const list=values();const busy=jobs.some(j=>j.busy);const available=jobs.filter(j=>kind==='all'||j.kind===kind);
  if(!available.length)status.textContent=kind==='movie'?'No source for verified U.S. theater dates is enabled.':'No Coming Soon source is enabled.';
  else if(!list.length)status.textContent=busy?'Checking upcoming releases…':errors.size?'Some providers are unavailable. Refresh to retry.':'No confirmed upcoming releases were returned by the enabled providers.';
  else status.textContent=errors.size?'Showing available releases. Some providers could not refresh.':'';
  refresh.disabled=false;foot.classList.toggle('isLoading',busy);foot.setAttribute('aria-busy',String(busy));
 }
 function cardEvent(v){const wrap=el('div','comingPoster'),item=Object.assign({},v.item,{episodeLabel:dateLabel(v.day,{month:'short',day:'numeric',year:'numeric'})}),tile=card(item);tile.dataset.eventId=v.eventId;
  wrap.comingEvent=v;tile.catalogItem=item;const info=el('div','comingPosterMeta'),date=el('small','comingDate',item.episodeLabel),options=btn('⋯',()=>comingOptions(wrap.comingEvent),'textAction comingOptions');options.setAttribute('aria-label','Options for '+item.name);
  tile.querySelector('small')?.remove();add(info,date,options);add(wrap,tile,info);if(v.channel)add(wrap,el('small','comingChannel',v.channel));return wrap;
 }
 function drawRow(id,title,items,caption){
  if(!items.length){const old=rowNodes.get(id);if(old){old.remove();rowNodes.delete(id)}return}
  let sec=rowNodes.get(id);if(!sec){sec=section(host,title,caption);sec.dataset.comingRow=id;const strip=el('div','strip comingStrip');add(sec,strip);rowNodes.set(id,sec);
   const all=btn('View All ›',()=>openPage('Coming Soon',{kind:id==='series'?'series':'movie',viewAll:true,parent:'Coming Soon'}),'textAction viewAll');add(sec.querySelector('.sectionHead'),all);
   strip.addEventListener('scroll',()=>{if(strip.scrollLeft+strip.clientWidth>=strip.scrollWidth-180&&target<24){target=24;pump()}},{passive:true});
  }
  const strip=sec.querySelector('.comingStrip'),existing=new Map(Array.from(strip.children).map(n=>[n.querySelector('[data-event-id]')?.dataset.eventId,n]));
  // Overview rows show a preview; View All uses the recycled grid with uncapped source pagination.
  const focused=strip.contains(document.activeElement)?document.activeElement:null,scroll=strip.scrollLeft;let cursor=strip.firstElementChild;
  for(const v of items.slice(0,24)){let node=existing.get(v.eventId);existing.delete(v.eventId);if(!node)node=cardEvent(v);else{const oldPoster=node.comingEvent.item.poster;node.comingEvent=v;const tile=node.querySelector('.tile'),item=Object.assign({},v.item,{episodeLabel:dateLabel(v.day,{month:'short',day:'numeric',year:'numeric'})});tile.catalogItem=item;node.querySelector('.comingDate').textContent=item.episodeLabel;tile.querySelector('.caption').textContent=item.name;tile.setAttribute('aria-label',item.name);const art=tile.querySelector('img');if(art&&item.poster!==oldPoster)art.replaceWith(img(item.poster))}if(node!==cursor)strip.insertBefore(node,cursor);cursor=node.nextElementSibling}
  for(const node of existing.values())node.remove();if(focused&&focused.isConnected&&document.activeElement!==focused){okFocus(focused);strip.scrollLeft=scroll}
 }
 function paint(){if(!live())return;const list=values(),movies=list.filter(v=>v.item.type==='movie').sort((a,b)=>ComingSoonModel.compare(a,b,false)),series=list.filter(v=>v.item.type==='series').sort((a,b)=>ComingSoonModel.compare(a,b,true));
  if(grid){const items=(kind==='movie'?movies:kind==='series'?series:movies.concat(series).sort((a,b)=>ComingSoonModel.compare(a,b,false))).map(v=>Object.assign({},v.item,{episodeLabel:dateLabel(v.day,{month:'short',day:'numeric',year:'numeric'})}));const next=items.map(i=>key(i)+'|'+i.episodeLabel).join(';');if(next!==gridKey){gridKey=next;grid.set(items)}}
  else{drawRow('movies','Coming to Theaters',movies,'New theatrical releases · nearest dates first');drawRow('series','Most Anticipated Series',series,'Verified new series · provider interest where available');
   const ranked=movies.filter(v=>v.popularity>0).sort((a,b)=>b.popularity-a.popularity);drawRow('popular','Anticipated Movies',ranked,'TMDB popularity among discovered upcoming titles');}
  statusText();updateFoot();
 }
 function queuePaint(){if(paintQueued)return;paintQueued=true;frame=requestAnimationFrame(()=>{paintQueued=false;paint()})}
 function more(){if(!live()||!jobs.some(j=>!j.done&&!j.failed))return;target+=24;pump()}
 function updateFoot(){const stamp=JSON.stringify([!!r.viewAll,jobs.some(j=>!j.done&&!j.failed),errors.size>0,jobs.some(j=>j.kind==='movie'),kind]);if(stamp===footKey)return;footKey=stamp;clear(foot);if(r.viewAll&&jobs.some(j=>!j.done&&!j.failed)){
   const sentinel=el('span','pageContinuation');sentinel.setAttribute('aria-label','Additional upcoming titles load automatically');add(foot,sentinel);if(observer)observer.disconnect();
   if(window.IntersectionObserver){observer=new IntersectionObserver(entries=>{if(entries.some(x=>x.isIntersecting)&&!jobs.some(j=>j.busy)){more()}},{root:main,rootMargin:'360px'});observer.observe(sentinel)}
   else if(typeof tvRemote!=='undefined')add(foot,tvRemote.continuation(more));
  }
  if(errors.size&&!values().length)add(foot,btn('Retry unavailable sources',()=>reload(true),'textAction'));
  if(!jobs.some(j=>j.kind==='movie')&&(kind==='movie'||kind==='all'))add(foot,btn('Metadata Providers',()=>openPage('Providers',{parent:'Settings'}),'textAction'));
 }
 async function step(j,gen){j.busy=true;j.run=gen;j.started=true;j.attempt=++attempt;queuePaint();const args=Object.assign({source:j.source,sort:j.sort||''},j.cursor),cursor=ComingSoonModel.cursor(j.cursor),id=j.id+'|'+cursor;
  try{const snap=await call('comingRead',args,{signal:controller.signal});if(!live()||gen!==epoch)return;
   if(snap.items?.length){groups.set(id,snap.items);queuePaint()}
   const v=snap.fresh&&!j.force?snap:await call('comingPage',Object.assign({},args,{force:j.force}),{signal:controller.signal});if(!live()||gen!==epoch)return;
   if(v.deferred){j.failed=true;return}
   const old=groups.get(id)||[];groups.set(id,v.partial||v.stale?old.concat(v.items||[]):v.items||[]);freshGroups.add(id);
   if(v.partial||v.stale){j.hadError=true;errors.set(j.id,true)}else if(!j.hadError)errors.delete(j.id);
   const fingerprint=(j.cursor.catalog||0)+'|'+(v.fingerprint||'');const next=v.next||{page:(j.cursor.page||1)+1,offset:0};
   // An empty filtered chunk may still have more candidates. Terminate only on the upstream end or a repeated cursor/page.
   if(!v.more||ComingSoonModel.cursor(next)===cursor||(v.fingerprint&&j.seen.has(fingerprint))){j.done=true}else{if(v.fingerprint)j.seen.add(fingerprint);j.cursor=next}
   if(v.stale)j.failed=true;
  }catch(e){if(e.name!=='AbortError'&&gen===epoch){j.failed=true;errors.set(j.id,true)}}finally{if(j.run===gen)j.busy=false;if(gen===epoch&&live()){queuePaint();pump()}}
 }
 function pump(){if(!live())return;const gen=epoch;let busy=jobs.filter(j=>j.busy).length;for(const j of jobs.slice().sort((a,b)=>(a.attempt||0)-(b.attempt||0))){if(busy>=2)break;if(want(j)){busy++;step(j,gen)}}queuePaint()}
 function schedule(){clearTimeout(timer);if(!live())return;const day=pacificDay();let low=0,high=27*3600000;for(let n=0;n<18;n++){const middle=(low+high)/2;if(pacificDay(middle/86400000)===day)low=middle;else high=middle}timer=setTimeout(()=>{if(pacificDay()!==lastDay)reload(false);else schedule()},Math.max(1000,Math.ceil(high)+100))}
 async function reload(force){if(disposed)return;epoch++;controller.abort();controller=new AbortController();active=true;const gen=epoch;lastDay=pacificDay();errors.clear();freshGroups.clear();jobs=[];status.textContent=values().length?'Refreshing upcoming releases…':'Checking upcoming releases…';
  try{const sources=await call('comingSources',{}, {signal:controller.signal});if(!live()||gen!==epoch)return;
   jobs=sources.map((j,n)=>Object.assign({},j,{id:j.source+'|'+(j.sort||'')+'|'+n,cursor:{page:1,offset:0,catalog:0},seen:new Set(),done:false,failed:false,busy:false,force:!!force,started:false,attempt:0}));
   for(const id of groups.keys())if(!jobs.some(j=>id.startsWith(j.id+'|')))groups.delete(id);
   // Old results remain visible while their matching pages refresh; rollover removes expired titles immediately.
   paint();pump();schedule();
  }catch(e){if(e.name!=='AbortError'&&live()){status.textContent='Coming Soon sources are unavailable. Refresh to retry.';errors.set('sources',true);updateFoot()}}
 }
 function pause(){active=false;epoch++;controller.abort();for(const j of jobs)j.busy=false;clearTimeout(timer);if(observer)observer.disconnect()}
 function resume(){if(disposed||!p.isConnected||document.hidden)return;if(active&&!controller.signal.aborted){if(lastDay!==pacificDay())reload(false);return}controller=new AbortController();active=true;if(lastDay!==pacificDay()||!jobs.length)reload(false);else{for(const j of jobs)if(j.failed&&!errors.has(j.id))j.failed=false;paint();pump();schedule()}}
 const visibility=()=>{if(document.hidden)pause();else resume()};const navigation=()=>{if(!p.isConnected)pause()};
 document.addEventListener('visibilitychange',visibility);document.addEventListener('niteowl-navigation',navigation);window.addEventListener('niteowl:background',pause);window.addEventListener('niteowl:foreground',resume);
 r.onLeave=pause;r.onReturn=resume;r.dispose=()=>{disposed=true;pause();cancelAnimationFrame(frame);if(grid)grid.dispose();document.removeEventListener('visibilitychange',visibility);document.removeEventListener('niteowl-navigation',navigation);window.removeEventListener('niteowl:background',pause);window.removeEventListener('niteowl:foreground',resume)};
 mark();await reload(false);
}
