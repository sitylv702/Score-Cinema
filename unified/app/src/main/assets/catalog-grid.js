'use strict';
// Shared touch and remote grid. Keep the existing poster sizing.
function virtualGrid(p,renderCard=card){
 let more=null,disposed=false,stalled=0,priorLength=-1;
 let list=[],first=-1,last=-1,cols=0,lastWidth=0;const host=el('div','virtualGrid');add(p,host);
 const identity=i=>i?String(i.type||'')+'|'+String(i.id||i.providerId||''):'',remove=c=>{pauseDeferred(c,true);c.remove()};
 const scroll=()=>{
  if(disposed||!host.isConnected)return;const width=host.clientWidth||main.clientWidth,columns=Math.max(2,(typeof tvRemote!=='undefined'?Math.floor((width+12)/(tvRemote.posterWidth()+12)):Math.floor(width/(window.innerWidth<701?109:145)))),gap=12,w=(width-gap*(columns-1))/columns,h=Math.ceil(w*1.5+55);
  const offset=main.getBoundingClientRect().top-host.getBoundingClientRect().top,a=Math.min(Math.max(0,Math.floor((offset-2*h)/h)*columns),Math.max(0,Math.floor((list.length-1)/columns)*columns)),b=Math.min(list.length,Math.max(a+columns*4,Math.ceil((offset+main.clientHeight+2*h)/h)*columns));
  const height=Math.ceil(list.length/columns)*h;
  if(host.style.height!==height+'px')host.style.height=height+'px';
  const selected=host.contains(document.activeElement)?Number(document.activeElement.closest('[data-index]')?.dataset.index):-1;
  const near=height-offset-main.clientHeight<=2*h || (selected>=0&&selected>=list.length-2*columns);
  if(more&&near&&!document.hidden&&!browseSuspended&&width&&main.clientHeight){
   const fn=more;more=null;
   queueMicrotask(()=>{if(!disposed&&host.isConnected)fn()});
  }
  if(a===first&&b===last&&cols===columns&&lastWidth===width)return;lastWidth=width;first=a;last=b;cols=columns;
  const nodes=new Map(Array.from(host.children).map(c=>[Number(c.dataset.index),c]));
  for(let n=a;n<b;n++){let c=nodes.get(n);if(!c){c=renderCard(list[n]);c.catalogItem=list[n];c.dataset.index=n;add(host,c)}nodes.delete(n);c.style.left=(n%cols)*(w+gap)+'px';c.style.top=Math.floor(n/cols)*h+'px';c.style.width=w+'px'}
  nodes.forEach(c=>{if(c!==document.activeElement&&!c.contains(document.activeElement))remove(c)});
 };
 let frame=0;const tick=()=>{if(host.isConnected&&!frame)frame=requestAnimationFrame(()=>{frame=0;scroll()})};host.addEventListener('focusin',tick);document.addEventListener('visibilitychange',tick);window.addEventListener('niteowl:foreground',tick);main.addEventListener('scroll',tick,{passive:true});window.addEventListener('resize',tick);const observer=window.ResizeObserver?new ResizeObserver(tick):null;if(observer)observer.observe(host);
 return {arm(fn,foot){
  // One request per completed page. Bound scans on sparse or misbehaving feeds.
  if(!fn){more=null;priorLength=-1;stalled=0;return}
  stalled=priorLength===list.length?stalled+1:0;priorLength=list.length;
  if(stalled>=5){stalled=0;add(foot,btn('Retry',fn));return}
  more=fn;tick();
 },tick,set:function(v){
  if(disposed)return;
  if(list.length===v.length&&v.every((item,n)=>item===list[n])){tick();return}
  const next=new Map(v.map((i,n)=>[identity(i),n])),active=document.activeElement;let offset=0;
  for(let node of Array.from(host.children)){
   const oldIndex=Number(node.dataset.index),nextIndex=next.get(identity(node.catalogItem));
   if(nextIndex==null){remove(node);continue}
   const focused=node===active||node.contains(active);
   if(node.catalogItem!==v[nextIndex]&&(renderCard!==card?JSON.stringify(node.catalogItem)!==JSON.stringify(v[nextIndex]):['name','poster','episodeLabel','releaseInfo','imdbRating','position','duration'].some(field=>node.catalogItem[field]!==v[nextIndex][field])||node.catalogItem.genres?.[0]!==v[nextIndex].genres?.[0])){
    const replacement=renderCard(v[nextIndex]);replacement.style.cssText=node.style.cssText;
    const focusIndex=focused?Array.from(node.querySelectorAll('button,input,select,[tabindex]')).indexOf(active):-1;
    node.replaceWith(replacement);pauseDeferred(node,true);node=replacement;
    if(focused)okFocus(focusIndex<0?node:node.querySelectorAll('button,input,select,[tabindex]')[focusIndex]||node);
   }
   node.dataset.index=nextIndex;node.catalogItem=v[nextIndex];
   if(focused&&cols>0){const rowHeight=Math.ceil(parseFloat(node.style.width)*1.5+55);offset=(Math.floor(nextIndex/cols)-Math.floor(oldIndex/cols))*rowHeight}
  }
  list=v.slice();first=-1;scroll();if(offset){main.scrollTop+=offset;scroll()}
 },dispose:function(){disposed=true;more=null;cancelAnimationFrame(frame);host.removeEventListener('focusin',tick);document.removeEventListener('visibilitychange',tick);window.removeEventListener('niteowl:foreground',tick);main.removeEventListener('scroll',tick);window.removeEventListener('resize',tick);if(observer)observer.disconnect();pauseDeferred(host,true)}};
}
// Only first pages and manifests are snapshot candidates. The bridge runs the
// database read off the WebView thread. It already coalesces simultaneous reads.
async function catalogData(op,args,signal,preview){
 const id=op+'|'+JSON.stringify(args);
 let snap;
 try{snap=await call('catalogSnapshot',{key:id},{signal})}catch(e){if(e.name==='AbortError')throw e}
 const age=snap?Date.now()-snap.time:-1;
 if(snap?.data&&age>=0&&age<86400000){
  if(age<300000)return snap.data;
  if(op==='manifest'){
   // The add-on store purges view snapshots on changes. Use the last manifest
   // while the existing native cache refreshes in the background.
   call(op,{...args,viewKey:id},{signal}).catch(()=>{});
   return snap.data;
  }
  if(preview)preview(snap.data);
 }
 try{return await call(op,{...args,viewKey:id},{signal})}
 catch(e){if(!preview&&snap?.data&&age>=0&&age<86400000&&e.name!=='AbortError')return snap.data;throw e}
}
function mergeCatalog(rows){
 // Prefer external IDs. Use a title/year bridge only across different providers
 // with no conflicting known external identifiers (never collapse remakes).
 const names=new Map(),list=[];
 for(const row of distinctTitles(rows)){
  const year=String(row.releaseDate||row.releaseInfo||'').slice(0,4);
  if(!/^\d{4}$/.test(year)||!row.name){list.push(row);continue}
  const k=[row.type,year,row.name.normalize('NFKC').trim().toLowerCase()].join('|'),other=names.get(k);
  if(other&&row.owner&&other.owner!==row.owner&&!['tmdb','imdb','imdbId','tvdb','maze'].some(x=>row[x]&&other[x]&&String(row[x])!==String(other[x])))continue;
  names.set(k,row);list.push(row);
 }
 return list;
}
function pageSource(op,params,process,cache=true){
 return {page:1,async read(signal,preview){
  const args=typeof params==='function'?params(this.page):{...params,page:this.page};
  const data=this.page===1&&cache?await catalogData(op,args,signal,preview):await call(op,args,{signal});
  return process?process(data,this.page):data;
 }};
}
// A page is owned by its route and filter generation. Failed cursors never
// advance and retries do not replay successful providers.
function catalogPager(p,r,grid,status,foot,sort,emptyText='No verified matches on the available pages.'){
 let retained=[],sources=[],generation=0,busy=false,control,disposed=false,paintFrame=0,morePending=false,loadingTimer=0;
 function alive(n){return !disposed&&p.isConnected&&generation===n}
 function cancel(){
  generation++;control?.abort();busy=false;clearTimeout(loadingTimer);cancelAnimationFrame(paintFrame);paintFrame=0;grid.arm(null);
 }
 function paint(){
  if(disposed||!p.isConnected)return;
  const available=sources.flatMap(s=>s.rows||[]);
  // Retain the existing representative when a later provider page overlaps
  // an earlier page from another provider. Do not move or remount that tile.
  const items=mergeCatalog(retained.length?retained.concat(available):available);
  if(sort)items.sort(sort);
  grid.set(items);
  const failed=sources.filter(s=>s.error).length;
  const message=items.length?items.length+' titles loaded':busy?'Loading titles…':emptyText;
  if(status)status.textContent=message+(failed?' · '+failed+' sources unavailable':'');
 }
 function soon(){if(!paintFrame)paintFrame=requestAnimationFrame(()=>{paintFrame=0;paint()})}
 async function next(retry=false){
  if(busy||disposed||!p.isConnected)return;
  const n=generation,batch=sources.filter(s=>retry?s.error:!s.done&&!s.error);
  if(!batch.length)return;
  busy=true;morePending=true;clear(foot);
  loadingTimer=setTimeout(()=>{if(alive(n)&&busy)add(foot,el('small','muted','Loading…'))},220);
  control=new AbortController();const {signal}=control;
  let at=0;
  async function worker(){
   while(at<batch.length&&alive(n)){
    const s=batch[at++],before=s.cursor;
    try{
     const accept=async data=>{
      if(!alive(n))return;
      if(!Array.isArray(data?.items))throw Error('Missing catalog response');
      const rows=s.filter?await s.filter(data.items||[],()=>alive(n),signal):data.items||[];
      if(!alive(n))return;
      const fingerprint=data.fingerprint||(data.raw||data.items||[]).map(key).join('|');
      if(fingerprint&&s.fingerprints.has(fingerprint)){s.done=true;s.error=false;return}
      if(fingerprint)s.fingerprints.add(fingerprint);
      const target=data.next==null?s.page+1:Number(data.next);
      // A provider returning no raw page or repeating a cursor cannot make progress.
      s.done=!data.more||!Number.isFinite(target)||target<=s.page||
       (!data.items.length&&!data.raw?.length&&!data.rawCount&&!data.fingerprint&&data.next==null);
      s.rows=rows;
      s.page=target;s.error=false;soon();
     };
     const data=await s.read(signal,cache=>{
      if(!alive(n)||s.page!==1||!Array.isArray(cache.items))return;
      const revision=s.page;
      Promise.resolve(s.preview?s.preview(cache.items):s.filter?null:cache.items).then(rows=>{
       if(rows&&alive(n)&&busy&&revision===s.page){s.rows=rows;soon()}
      }).catch(()=>{});
     });
     await accept(data);
    }catch(e){if(!alive(n))return;s.cursor=before;s.error=true}
   }
  }
  await Promise.all([worker(),worker(),worker()]);
  if(!alive(n))return;
  cancelAnimationFrame(paintFrame);paintFrame=0;
  clearTimeout(loadingTimer);busy=false;morePending=false;clear(foot);paint();
  retained=mergeCatalog(retained.concat(sources.flatMap(s=>s.rows||[])));
  for(const s of sources)s.rows=[];
  if(sources.some(s=>s.error))add(foot,btn('Retry unavailable sources',()=>next(true)));
  if(sources.some(s=>!s.done&&!s.error))grid.arm(()=>next(),foot);
 }
 r.onLeave=cancel;
 r.onReturn=()=>{if(morePending)next();else if(sources.some(s=>!s.error&&!s.done))grid.arm(()=>next(),foot);grid.tick()};
 r.dispose=()=>{disposed=true;cancel();grid.dispose()};
 return {paint,cancel,start(jobs){
  cancel();clear(foot);morePending=false;
  retained=[];sources=jobs.map(j=>Object.assign({page:1,rows:[],fingerprints:new Set()},j));
  if(status)status.textContent='Loading titles…';
  if(sources[0]?.rows?.length)paint();else grid.set([]);if(sources.length)next();else paint();
 }};
}
// Movie and series discovery share one snapshot per search. Nothing survives
// the search, so changing a provider or retrying after failure reads fresh state.
function catalogSources(){
 const manifests=new Map();
 return {addons:call('addons'),manifest(id){
  if(!manifests.has(id))manifests.set(id,catalogData('manifest',{id}));
  return manifests.get(id);
 }};
}
async function catalogOptions(type,sources=catalogSources()){const addons=(await sources.addons).filter(a=>a.enabled);const built=[],custom=[];let nextAddon=0;async function collect(){while(nextAddon<addons.length){const a=addons[nextAddon++];try{const m=await sources.manifest(a.id);for(const c of m.catalogs||[]){if(c.type!==type)continue;if((c.extra||[]).some(x=>x.isRequired&&!['genre','search','skip'].includes(x.name)))continue;
 const label=(a.id==='cinema'?({top:'Popular',year:'New Releases',imdbRating:'Top Rated'}[c.id]):null)||c.name||c.id;const o={key:a.id+'|'+c.id,owner:a.id,id:c.id,label:a.id==='cinema'?label:a.label+' · '+label,extra:c.extra||[]};(a.system?built:custom).push(o)}}catch(e){}}}await Promise.all([collect(),collect()]);return built.concat(custom)}
async function browse(p,r){const s=r.service,type=r.type||(/TV Shows/.test(r.name)?'series':'movie'),release=r.newOnly||r.name.startsWith('New Release');const title=s?s.label+' · '+typeName(type):(r.name==='Browse'?typeName(type):r.name);if(p===root)heading(p,title,release?'Verified release dates in the past 90 days.':null,s?'Streaming Services':'On Demand');if(!s&&!release)exploreDropdown(p,r,type);
 const controls=el('div','filters'),gridWrap=el('div'),message=el('p','empty'),footer=el('div');add(p,controls,message,gridWrap,footer);const grid=virtualGrid(gridWrap);r.dispose=grid.dispose;
 let options=[],opt=null,combined=!release&&!r.catalogKey,query='',genre='',year='',english=pref('english','off')==='on',order='provider';
 const input=formInput('Search '+(s?s.label:typeName(type)));input.className='';input.type='search';
 const yearOpts=[['','Year']];for(let y=new Date().getFullYear();y>=1880;y--)yearOpts.push([String(y),String(y)]);
 let gSelect;const defaultGenres=['Action','Adventure','Animation','Comedy','Crime','Documentary','Drama','Family','Fantasy','Horror','Music','Mystery','Reality','Romance','Science-Fiction','Sport','Thriller'];
 function genreMenu(){const x=opt&&(opt.extra.find(e=>e.name==='genre')||{}).options;let vs=x&&x.some(v=>isNaN(Number(v)))?x:defaultGenres;return select([['','All genres'],...vs],genre,v=>{genre=v;reset()},'Genre')}
 const [cfg,available]=await Promise.all([call('providers'),s?[]:catalogOptions(type)]);if(!p.isConnected)return;
 if(!s){options=available;opt=options.find(o=>o.key===r.catalogKey)||options.find(o=>o.owner==='cinema'&&o.id===(release?'year':'top'))||options[0];if(!opt&&(!combined||!cfg.some(c=>c.enabled&&(c.id==='tmdb'||type==='series'&&c.id==='maze')))){
  empty(footer,'No enabled catalogs responded.');add(footer,btn('Retry',()=>{grid.dispose();clear(p);browse(p,r)}));return
 }
 const sw=select([['__all','All '+typeName(type)],...options.map(o=>[o.key,o.label]),['__trend','Trending · US streaming services']],release||r.catalogKey?opt.key:'__all',v=>{if(v==='__trend'){openPage('Trending',{type,parent:r.name});return}combined=v==='__all';opt=options.find(o=>o.key===v)||options.find(o=>o.id==='top')||options[0];genre='';const ng=genreMenu();gSelect.replaceWith(ng);gSelect=ng;reset()},'Catalog');add(controls,sw)}
 gSelect=genreMenu();add(controls,gSelect,select(yearOpts,year,v=>{year=v;reset()},'Year'),select([['off','All languages'],['on','English only']],english?'on':'off',v=>{english=v==='on';reset()},'Language'),select([['provider','Provider order'],['az','A–Z'],['date','Release date']],order,v=>{order=v;pager.paint()},'Sort'),input,btn('Search',()=>{query=input.value.trim();reset()}));
 input.onkeydown=ev=>{if(ev.key==='Enter'){query=input.value.trim();reset()}};
 const pager=catalogPager(p,r,grid,message,footer,(a,b)=>order==='az'?a.name.localeCompare(b.name):order==='date'||release?byDate(a,b):0);
 function reset(){
  const jobs=[],q=query.toLocaleLowerCase(),g=genre.toLocaleLowerCase(),y=year,en=english;
  const byName=i=>!q||String(i.name||'').toLocaleLowerCase().includes(q);
  const matches=(i,filtered)=>byName(i)&&(!y||String(i.releaseDate||i.rawReleaseDate||i.releaseInfo||'').startsWith(y))&&
    (!release||recent(i))&&(!g||filtered||(i.genres||[]).some(v=>v.toLowerCase()===g));
  function addSource(job,filtered=false){
   job.preview=rows=>rows.filter(i=>matches(i,filtered)&&(!en||optEnglish(i)));
   job.filter=async(rows,alive,signal)=>{
    const pending=rows.filter(i=>i.owner==='maze'&&byName(i)&&((g&&!i.genres)||((release||y)&&!i.releaseDate)));
    let n=0;
    async function fill(){while(n<pending.length&&alive()){
     const i=pending[n++];try{Object.assign(i,await call('meta',{id:i.id,owner:i.owner,type},{signal}))}catch(e){if(signal.aborted)throw e}
    }}
    if(pending.length)await Promise.all([fill(),fill()]);
    return enrichEnglish(rows.filter(i=>matches(i,filtered)),en,alive);
   };
   jobs.push(job);
  }
  if(s){
   addSource(pageSource('service',{id:s.id,type}));
   if(cfg.some(c=>c.enabled&&c.id==='tmdb')&&g!=='sport'&&!(g==='reality'&&type!=='series')){
    const catalog=pageSource('discovery',page=>({type,mode:g==='reality'?'Reality TV':g?'Genres':y?'Release year':'Popular',
     year:Number(y),genre:genre==='Science-Fiction'?'Science Fiction':genre,english:en,provider:catalog.provider,page}));
    const read=catalog.read;
    catalog.read=async function(signal,preview){
     if(!catalog.provider){
      const directory=await catalogData('providerIds',{type},signal);
      const aliases=serviceAliases(s).map(v=>v.toLowerCase());
      catalog.provider=directory.find(v=>aliases.includes(v.provider_name.toLowerCase()))?.provider_id;
     }
     if(!catalog.provider)return {items:[],more:false};
     return read.call(this,signal,preview);
    };
    addSource(catalog,!!g);
   }
  }
  else{
   const opts=combined?[opt,...options.filter(o=>o!==opt&&o.owner!=='cinema'&&!o.extra.some(e=>e.isRequired)&&/popular|trending|top rated/i.test(o.label))]:[opt];
   for(const o of opts){
    if(!o)continue;
    const has=name=>o.extra.some(e=>e.name===name);
    addSource(pageSource('catalog',page=>{
     const extra={};
     if(page>1&&has('skip'))extra.skip=String(page-1);
     if(q&&has('search'))extra.search=query;
     if(o.id==='year')extra.genre=y||String(new Date().getFullYear());else if(g&&has('genre'))extra.genre=genre;
     return {type,owner:o.owner,id:o.id,extra};
    },(v,page)=>({...v,more:has('skip')&&v.rawCount>0,next:page+v.rawCount}),!q));
   }
   if(combined)for(const c of cfg){
    if(!c.enabled||c.id!=='tmdb'&&(c.id!=='maze'||type!=='series'))continue;
    if(q){addSource(pageSource('lookup',{query,type,provider:c.id},null,false));continue}
    const mode=g==='reality'?'Reality TV':g?'Genres':y?'Release year':'Popular';
    const tmdb=c.id==='tmdb';
    if(tmdb&&(g==='sport'||g==='reality'&&type!=='series'))continue;
    addSource(pageSource(tmdb?'discovery':'mazeExplore',{type,mode,genre:genre==='Science-Fiction'?'Science Fiction':genre==='Reality'?'Reality TV':genre,year:Number(y),english:en}),tmdb&&!!g||mode==='Reality TV');
   }
  }
  pager.start(jobs);
 }
 if(release&&type==='series'&&!s){const ep=section(p,'New episodes and season premieres','US air dates');if(typeof tvRemote!=='undefined'){
  for(const [label,kind] of [['New episodes','New episodes'],['Season premieres','Season premiere']]){
   actions(ep,btn(label,()=>openPage('Release Calendar',{parent:r.name,kind,range:'Upcoming week'})));
  }
 }else{const date=select(Array.from({length:31},(_,n)=>pacificDay(-n)),pacificDay(),v=>air(v),'Air date');let epList=el('div','strip');add(ep,date,epList);function air(v){cached('airings',{day:v},a=>showStrip(epList,a.filter(i=>!english||optEnglish(i)))).catch(e=>empty(epList,e.message))}later(ep,()=>air(date.value))}}
 reset();if(r.ask&&(!input.dataset.touchSearch||!input.readOnly))okFocus(input)
}
async function networkShows(p,r){
 const n=r.network,mode=r.mode||'All TV Shows';
 heading(p,n.label+' · '+mode,null,'TV Networks');
 const controls=el('div','filters'),query=formInput('Search '+n.label+' shows','','search'),status=el('p','muted'),content=el('div'),foot=el('div','filters');
 add(controls,query);add(p,controls,status,content,foot);
 const pager=catalogPager(p,r,virtualGrid(content),status,foot,null,'No verified matches in this network catalog.');
 const config=await call('providers');if(!p.isConnected)return;
 const sources=config.filter(c=>c.enabled&&(c.id==='maze'||c.id==='tmdb'&&!['Trending','First-run series'].includes(mode)));
 let timer;
 function start(){
  clearTimeout(timer);const needle=query.value.trim().toLocaleLowerCase();
  pager.start(sources.map(({id:source})=>{
   const job=pageSource('networkCatalog',{id:n.id,mode,source});
   job.filter=job.preview=rows=>rows.filter(i=>!needle||i.name.toLocaleLowerCase().includes(needle));
   return job;
  }));
 }
 query.oninput=()=>{clearTimeout(timer);pager.cancel();timer=setTimeout(start,320)};
 query.onkeydown=e=>{if(e.key==='Enter')start()};
 const leave=r.onLeave,dispose=r.dispose;r.onLeave=()=>{clearTimeout(timer);leave()};r.dispose=()=>{clearTimeout(timer);dispose()};
 start();if(r.search&&(!query.dataset.touchSearch||!query.readOnly))okFocus(query);
}
async function discoveryPage(p,r){
 heading(p,r.mode,r.service?r.service.label+' · US subscription catalog':null,r.type==='series'?'TV Shows':'Movies');
 const list=el('div'),foot=el('div'),status=el('small','muted');add(p,list,status,foot);
 const pager=catalogPager(p,r,virtualGrid(list),status,foot);
 pager.start([pageSource('discovery',{mode:r.mode,type:r.type,year:r.year||2000,person:r.person||0,...(r.provider?{provider:r.provider}:{}),...(r.watchSource?{watchSource:r.watchSource}:{})})]);
}
async function searchPage(p,r){
 heading(p,'Search',null,'On Demand');
 const box=formInput('Find a movie or TV show',r.query||'','search'),status=el('p','empty'),host=el('div'),foot=el('div');
 add(p,box,btn('Search',()=>run(),'act primary'),status,host,foot);
 const grid=virtualGrid(host),pager=catalogPager(p,r,grid,status,foot);
 let timer,seq=0;
 const leave=r.onLeave,dispose=r.dispose;
 function stop(){seq++;clearTimeout(timer);leave()}
 r.onLeave=stop;r.dispose=()=>{stop();dispose()};
 const resume=r.onReturn;r.onReturn=()=>r.searchIncomplete?run():resume();
 box.oninput=()=>{stop();r.searchIncomplete=true;timer=setTimeout(run,300)};
 box.onkeydown=e=>{if(e.key==='Enter'){e.preventDefault();run()}};
 async function run(){
  stop();const n=seq,q=box.value.trim();r.query=q;r.searchIncomplete=true;clear(foot);
  if(!q){status.textContent='';grid.set([]);return}
  status.textContent='Searching enabled catalogs…';
  const current=()=>n===seq&&p.isConnected;
  try{
   const local=pageSource('indexSearch',{query:q},null,false);
   const initial=local.read().then(v=>{if(current())grid.set(v.items||[]);return v}).catch(()=>null);
   const sources=catalogSources(),needle=q.toLocaleLowerCase();
   const [cfg,films,shows,v]=await Promise.all([call('providers'),catalogOptions('movie',sources),catalogOptions('series',sources),initial]);
   if(!current())return;
   const jobs=[];
   if(v){local.rows=v.items;let first=true;const read=local.read;local.read=function(signal){if(first){first=false;return v}return read.call(this,signal)}}
   jobs.push(local);
   for(const source of cfg.filter(c=>c.enabled&&['maze','tmdb','omdb','watchmode','tvdb','trakt','mdb'].includes(c.id))){
    for(const type of ['movie','series'])if(source.id!=='maze'||type==='series')jobs.push(pageSource('lookup',{query:q,provider:source.id,type},null,false));
   }
   for(const [type,options] of [['movie',films],['series',shows]])for(const o of options){
    if(o.owner==='cinema'&&o.id!=='top')continue;
    const has=name=>o.extra.some(x=>x.name===name);
    const job=pageSource('catalog',page=>({owner:o.owner,type,id:o.id,extra:{...(has('search')?{search:q}:{}),...(page>1?{skip:String(page-1)}:{})}}),
     (data,page)=>({...data,more:has('skip')&&data.rawCount>0,next:page+data.rawCount}),false);
    job.filter=rows=>rows.filter(i=>String(i.name||'').toLocaleLowerCase().includes(needle));
    jobs.push(job);
   }
   pager.start(jobs);r.searchIncomplete=false;
  }catch(e){if(current()){status.textContent='Some providers are unavailable.';add(foot,btn('Retry',run))}}
 }
 if(r.query)run();else if(!Owl.tv()&&!box.readOnly)okFocus(box);
}

// The active stylesheet owns only the branding. Keep the grid, filters and
// playback session mounted when an existing activity resumes in another style.
const catalogServiceNames={'netflix':['Netflix'],'prime-video':['Amazon Prime Video'],'disney-plus':['Disney Plus'],'hbo-max':['HBO Max','Max'],'apple-tv-plus':['Apple TV','Apple TV Plus'],'paramount-plus':['Paramount Plus'],'peacock':['Peacock','Peacock Premium'],'starz':['Starz'],'discovery-plus':['Discovery+','Discovery Plus']};
function serviceAliases(s){return catalogServiceNames[s.id]||[s.label]}
