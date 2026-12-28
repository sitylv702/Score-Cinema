'use strict';
// One lazy compact, read-only series index per On Demand WebView. No timers,
// watchers, provider account changes, profile writes or calls during app startup.
const factualLibrary=(()=>{
 let promise,tail=0,asOf='',scripted={},link=null;
 const rows=new Map(),events=new Map(),reads=new Map();
 function eventKey(ep){return [ep[0],ep[1],ep[2],ep[3],ep[4],ep[6]].join('|')}
 function load(){
  if(!promise)promise=fetch('factual-index.json').then(res=>{
   if(!res.ok)throw Error('Series index unavailable');
   return res.json();
  }).then(data=>{
   for(const r of data.shows)rows.set(r.id,r);
   for(const ep of data.episodes)events.set(eventKey(ep),ep);
   scripted=data.scripted;tail=data.pages[data.pages.length-1]||0;asOf=data.date;
  }).catch(e=>{promise=null;throw e});
  return promise;
 }
 async function refresh(params,signal){
  const key=pacificDay()+'|'+JSON.stringify(params);
  if(reads.has(key))return {cached:true};
  const data=await call('mazeExplore',Object.assign({mode:'Factual'},params),{signal});
  if(signal.aborted)throw requestAborted();
  if(data.shows.length)link=null;
  for(const s of data.shows){
   const r=Factual.record(s);
   if(r)rows.set(r.id,r);else if(s.id)rows.delete(s.id);
  }
  if(params.day&&!data.stale){
   // Invalidate old airings on a revised schedule, including cancellations.
   for(const [k,ep] of events)if(ep[1]===params.day&&ep[6]===params.source)events.delete(k);
  }
  for(const ep of data.episodes){ep[6]=params.source;events.set(eventKey(ep),ep)}
  const result={stale:data.stale,more:data.more};
  if(!data.stale){
   if(reads.size>=96)reads.delete(reads.keys().next().value);
   reads.set(key,result);
   if(params.source==='index'&&data.more)tail=Math.max(tail,params.page);
  }
  return result;
 }
 function match(v,crime,primary){
  if(!link)link=Factual.crosswalk(rows.values(),scripted);
  return link(v,crime,primary);
 }
 return {load,refresh,match,rows,events,get tail(){return tail},get date(){return asOf}};
})();

async function factualPage(p,r){
 const crime=r.name==='True Crime',lib=factualLibrary;
 const f={crime,mode:'Popular',net:'',service:'',genre:'',year:'',query:'',english:pref('english','off')==='on'};
 p.classList.add('factualPage');
 const header=heading(p,r.name,crime?'Factual investigations, police reality and crime documentaries':'Competition, relationships, lifestyle and more','ON DEMAND');
 header.removeAttribute('tabindex');
 const filters=el('div','filters factualFilters'),tools=el('div','factualTools'),message=el('div','muted factualStatus'),host=el('div'),foot=el('div','actions');
 const credit=el('small','muted','Series index adapted from TVmaze · www.tvmaze.com · CC BY-SA 4.0');
 add(p,filters,tools,message,host,foot,credit);
 const sourceCards=new Map(),networkIds=new Map();
 let useMaze=false,useTmdb=false,primary=false;
 function combined(){
  if(!useTmdb||!sourceCards.size)return useMaze?lib.rows.values():[];
  const list=new Map(useMaze?lib.rows:[]);
  for(const v of sourceCards.values()){
   const row=useMaze?lib.match(v,crime,primary):Factual.crosswalk([])(v,crime,true);
   if(row)list.set(row.id,row);
  }
  return list.values();
 }
 const search=formInput('Search '+r.name,'','search');search.maxLength=100;
 const go=btn('Search',()=>runSearch()),reset=btn('Reset',()=>resetAll());
 add(tools,search,go,reset);
 let nodeRow=new Map();
 const grid=virtualGrid(host,info=>{
  const node=card(info);
  if(!info.episodeLabel){
   const row=nodeRow.get(info.id);
   node.querySelector(':scope > small').textContent=[row.d.slice(0,4),row.w||row.b].filter(Boolean).join(' · ');
  }
  return node;
 });
 const alive=()=>p.isConnected&&!r._disposed;
 const size=48;
 let limit=size,controller,loaded=false,pass=0,dayCount=0,errors=0,busy=false;
 const tip={
  'Trending':'Popular series airing in the past 7 days',
  'New Shows':'Series premieres in the last 90 days',
  'Recently Aired':'Airings in the past 7 days',
  'New Episodes':'Numbered episodes in the past 7 days',
  'New Seasons':'Returning season premieres in the past 30 days',
  'Coming Soon':'Future premieres and scheduled episodes',
  'Top Rated':'TVmaze ratings'
 };
 function stop(){pass++;grid.arm(null);if(controller)controller.abort();busy=false}
 r.dispose=()=>{stop();grid.dispose()};
 r.onLeave=stop;
 r.onReturn=()=>{if(loaded)update();else start()};
 function prioritized(values,first){
  const found=new Set(values.filter(Boolean)),head=first.filter(k=>found.delete(k));
  return head.concat([...found].sort((a,b)=>a.localeCompare(b)));
 }
 function buildFilters(){
  const rows=[...combined()].filter(row=>crime?row.c:row.r);
  const featured=crime?['Investigation Discovery','Oxygen','A&E','REELZ','Court TV']:['BET','VH1','MTV','Bravo','TLC','WE tv','OWN'];
  const outlets=prioritized(rows.flatMap(x=>[x.b,...(x.networks||[]).filter(n=>n!==x.w)]),featured);
  const services=prioritized(rows.map(x=>x.w),['Zeus','Netflix','Prime Video','Hulu','Peacock','Max','discovery+']);
  const years=[...new Set(rows.map(x=>x.d.slice(0,4)).filter(Boolean))].sort().reverse();
  function choice(key,label,values,current,convert=v=>v){
   const c=select(values,current,v=>{
    f[key]=convert(v);limit=size;dayCount=0;update();
   },label);
   c.dataset.filter=key;add(filters,c);
  }
  const previous=filters.contains(document.activeElement)?document.activeElement.dataset.filter:null;
  clear(filters);
  choice('mode','Discover',Factual.modes,f.mode);
  choice('net','Network',[['','All Networks'],...outlets],f.net);
  choice('service','Streaming service',[['','All Services'],...services],f.service);
  choice('genre','Genre',[['','All Genres'],...Factual.genres(crime)],f.genre);
  choice('year','Release year',[['','Release Year'],...years],f.year);
  choice('english','Language',[['all','All Languages'],['en','English Only']],f.english?'en':'all',v=>v==='en');
  if(previous)okFocus(filters.querySelector('[data-filter='+previous+']'));
 }
 const days=()=>f.mode==='Coming Soon'?15:f.mode==='New Seasons'?30:7;
 const retry=btn('Retry',()=>loaded?update(false,false,true):start());
 add(foot,retry);
 let selection=null,previousKey='',outletKey='';
 let pages=[],cursor=0,queryKey='';
 function tmdbArgs(){
  return {type:'series',mode:'Factual',crime,sort:f.mode,year:Number(f.year),english:f.english,query:f.query,
   network:networkIds.get(f.net||f.service)||0};
 }
 function tmdbCursor(){
  const key=JSON.stringify(f);
  if(key!==queryKey){
   queryKey=key;sourceCards.clear();selection=null;
   pages=[{page:1,offset:0,reality:false,more:true}];
   if(crime&&f.query.length<2)pages.push({page:1,offset:0,reality:true,more:true});
   cursor=0;
  }
  for(let i=0;i<pages.length;i++){
   const index=(cursor+i)%pages.length;
   if(pages[index].more)return index;
  }
  return -1;
 }
 async function loadTmdb(signal,extend){
  const idx=tmdbCursor();if(idx===-1)return;
  const c=pages[idx];
  if(!extend&&pages.some(page=>page.seen))return;
  const args=Object.assign(tmdbArgs(),{page:c.page,offset:c.offset,reality:c.reality});
  const data=c.page===1&&!c.offset&&!args.query?await catalogData('discovery',args,signal,cached=>{
   if(signal.aborted)return;
   for(const value of cached.candidates||[])sourceCards.set(value.id,value);
   selection=null;paint();
  }):await call('discovery',args,{signal});
  if(signal.aborted)return;
  for(const v of data.candidates||[]){
   sourceCards.set(v.id,v);
   for(const n of v.networks||[])if(n.id&&n.name)networkIds.set(n.name,n.id);
  }
  if(data.stale)errors++;
  else{
   const moved=data.page>c.page||(data.page===c.page&&data.offset>c.offset);
   Object.assign(c,{page:data.page,offset:data.offset,more:!!data.more&&moved,seen:true});cursor=(idx+1)%pages.length;
  }
  if(data.candidates?.length){
   selection=null;
   const names=Array.from(networkIds.keys()).join('|');
   if(names!==outletKey&&!document.querySelector('.tvPicker')){outletKey=names;buildFilters()}
  }
 }

 function paint(){
  if(!alive()||!loaded)return;
  const key=JSON.stringify(f)+pacificDay();
  if(!selection||previousKey!==key){previousKey=key;selection=Factual.selectRows(combined(),useMaze?lib.events.values():[],f,pacificDay())}
  const {matches,airs}=selection;
  const shown=matches.slice(0,limit);
  nodeRow=new Map();
  const items=shown.map(row=>{
   const item=Factual.item(row,airs.get(row.id));nodeRow.set(item.id,row);
   if(row.tm&&row.primary)item.factualPreferTmdb=true;
   return item;
  });
  grid.set(items);
  const summary=!useMaze&&Factual.useDates(f.mode)&&f.mode!=='Coming Soon'?'Enable TVmaze for airings':matches.length?shown.length+' of '+matches.length.toLocaleString()+' series':'No verified matches';
  message.textContent=[summary,tip[f.mode],busy?'Updating…':errors?'Some updates unavailable':null].filter(Boolean).join('  ·  ');
  retry.hidden=!errors||busy;
  if(busy)return;
  const local=matches.length>limit,tm=useTmdb&&tmdbCursor()!==-1&&!errors;
  const dates=useMaze&&Factual.useDates(f.mode)&&dayCount<days()&&!errors;
  if(local||dates||tm)grid.arm(()=>{
   if(!alive()||busy)return;
   if(local){limit+=size;if(!tm&&!dates)paint()}
   if(tm||dates)update(true,!dates);
  },foot);
 }
 function runSearch(){f.query=search.value.trim();limit=size;dayCount=0;update()}
 search.onkeydown=e=>{if(e.key==='Enter'){e.preventDefault();runSearch()}};
 search.onsearch=()=>{if(!search.value&&f.query)runSearch()};
 function resetAll(){
  Object.assign(f,{mode:'Popular',net:'',service:'',genre:'',year:'',query:'',english:false});
  search.value='';limit=size;dayCount=0;buildFilters();update();
 }
 async function update(extend=false,tmdbOnly=false,retryFailed=false){
  if(!loaded||!alive())return;
  if(extend){pass++;controller?.abort()}else{stop();selection=null}
  if(useTmdb)tmdbCursor();
  const epoch=pass;
  controller=new AbortController();const signal=controller.signal;
  const active=()=>epoch===pass&&alive();
  const jobs=[];
  if(useMaze&&!tmdbOnly){
   if(!extend&&f.query.length>=2)jobs.push({source:'search',query:f.query});
   if(Factual.useDates(f.mode)){
    const upcoming=f.mode==='Coming Soon',end=Math.min(days(),extend?dayCount+2:Math.max(1,dayCount));
    for(let i=extend?dayCount:0;i<end;i++)for(const source of ['air','web'])jobs.push({source,day:pacificDay(upcoming?i:-i)});
    dayCount=end;
   }else if(!f.query){
    jobs.push({source:'index',page:lib.tail});
    if(lib.date<pacificDay())jobs.push({source:'index',page:lib.tail+1});
   }
  }
  errors=0;busy=!!jobs.length||useTmdb;
  paint();
  const optional=useTmdb?loadTmdb(signal,extend||retryFailed).then(()=>{if(active())paint()}).catch(e=>{
   if(active()&&e.name!=='AbortError')errors++;
  }):null;
  let position=0;
  async function pull(){while(position<jobs.length){
   const params=jobs[position++];
   if(!active())return;
   try{
    const result=await lib.refresh(params,signal);if(!active())return;
    if(result.stale)errors++;
    if(!result.cached)selection=null;
   }catch(e){if(!active()||e.name==='AbortError')return;errors++}
  }}
  await Promise.all([pull(),pull(),optional]);
  if(active()){busy=false;paint()}
 }
 async function start(){
  if(!alive())return;
  const token=pass;
  retry.hidden=true;search.disabled=go.disabled=reset.disabled=true;
  message.textContent='Opening series index…';
  try{
   const providers=await call('providers');
   if(!alive()||pass!==token)return;
   const maze=providers.find(v=>v.enabled&&v.id==='maze'),tmdb=providers.find(v=>v.enabled&&v.id==='tmdb');
   useMaze=!!maze;useTmdb=!!tmdb;
   primary=useTmdb&&(!useMaze||tmdb.priority<maze.priority);
   for(const b of foot.querySelectorAll('[data-settings]'))b.remove();
   if(!useMaze&&!useTmdb){
    message.textContent='Enable TVmaze or TMDB in Metadata providers to browse this catalog.';
    const settings=btn('Metadata providers',()=>openPage('Providers',{parent:'Settings'}));settings.dataset.settings='true';add(foot,settings);
    return;
   }
   if(useMaze){
    try{await lib.load()}catch(e){if(!useTmdb)throw e;useMaze=false;primary=true}
   }
   credit.textContent=[useMaze?'Series index adapted from TVmaze · www.tvmaze.com · CC BY-SA 4.0':'',
    useTmdb?'TMDB metadata · Not endorsed or certified by TMDB':''].filter(Boolean).join('  /  ');
   if(!alive()||pass!==token)return;
   loaded=true;search.disabled=go.disabled=reset.disabled=false;
   buildFilters();
   if(typeof tvRemote!=='undefined'&&!navigationOpen()&&!p.contains(document.activeElement))okFocus(filters.firstElementChild);
   update();
  }catch(e){
   if(alive()&&pass===token){message.textContent='Could not open the series index.';retry.hidden=false}
  }
 }
 await start();
}
