'use strict';
function typeName(type){return type==='movie'?'Movies':'TV Shows'}
function pacificDay(offset=0){let t=new Date(Date.now()+offset*86400000);const parts=new Intl.DateTimeFormat('en-US',{timeZone:'America/Los_Angeles',year:'numeric',month:'2-digit',day:'2-digit'}).format(t).split('/');return parts[2]+'-'+parts[0]+'-'+parts[1]}
function optEnglish(i){return /(^|[,; /])(en|eng|english)($|[,; /])/i.test(tidy(i.language))}
async function enrichEnglish(items,on,live){if(!on)return items;const out=new Array(items.length);let pos=0;async function worker(){while(pos<items.length&&live()){const n=pos++,i=items[n];if(!i.language)try{i.language=await call('language',{owner:i.owner,id:i.id,type:i.type})||'unknown'}catch(e){}if(optEnglish(i))out[n]=i}}await Promise.all([worker(),worker(),worker()]);return out.filter(Boolean)}
function lineupPage(p){heading(p,'Streaming Services','Explore US streaming catalogs.','On Demand');actions(p,btn('↻  Refresh',async()=>{await call('refresh');note('The next hub you open will refresh.')}));add(p,add(el('div','services'),...lineup.map(serviceCard)))}
function rankPage(p,r){heading(p,'Top 10','US charts and Score Cinema popularity rankings.','On Demand');const bars=el('div','filters'),holder=el('div');add(p,bars,holder);const filter=select([['all','All services'],...lineup.map(s=>[s.id,s.label])],r.scope||'all',v=>{r.scope=v;refresh()},'Streaming service');add(bars,filter,btn('↻  Refresh',async()=>{await call('refresh');refresh();note('Refreshing charts.')}));function refresh(){clear(holder);const id=r.scope||'all';if(id==='netflix')official(holder);for(const period of ['today','week'])for(const type of ['movie','series'])rankRow(holder,id,type,period)}refresh()}
function official(p){
 const sec=section(p,'Netflix US weekly charts','Official · Netflix');
 later(sec,()=>cached('netflix',{format:2},data=>{
  while(sec.children.length>1)sec.lastChild.remove();
  for(const t of ['movie','series']){
   const h=section(sec,typeName(t),'Week ending '+data.week), strip=el('div','strip');add(h,strip);
   for(const i of (data[t]||[]).filter(Boolean)){
    const edition=/^(n\/a|null|-)$/i.test(i.edition||'')?'':i.edition;
    const title=edition||i.name;const b=btn('',()=>chartInfo(i,title),'tile chartCard');b.setAttribute('aria-label',i.chartRank+'. '+title);
    const picture=el('div','photo ranked');add(picture,el('span','artMissing','Artwork unavailable'),img(i.poster),el('b','num',i.chartRank));add(b,picture,el('div','caption',title));add(strip,b);
    if(!i.poster)later(b,()=>chartMatch(i).then(m=>{if(m&&m.poster)picture.insertBefore(img(m.poster),picture.lastChild)}).catch(()=>{}))
   }
  }
 }).catch(e=>empty(sec,e.message)))
}
async function chartMatch(i){
 const data=await call('catalog',{owner:'cinema',type:i.type,id:'top',extra:{search:i.name}});
 const norm=s=>(s||'').toLowerCase().replace(/[^a-z0-9]+/g,' ').trim();
 const hits=data.items.filter(m=>norm(m.name)===norm(i.name)&&(!i.releaseInfo||i.type==='series'||String(m.releaseInfo||'').slice(0,4)===String(i.releaseInfo)));
 return hits.length===1?hits[0]:null
}
function chartInfo(i,title){openModal(title,d=>{if(i.description)add(d,el('p','',i.description));if(i.netflixId)actions(d,btn('Open on Netflix',()=>call('external',{url:'https://www.netflix.com/title/'+i.netflixId})));const a=el('div','actions');add(d,a);chartMatch(i).then(m=>{if(m&&d.isConnected)add(a,btn('Movie or series details',()=>openPage('Details',{item:Object.assign({},m,i.episodeSeason>0?{episodeSeason:i.episodeSeason}:{}),parent:'Top 10'})))}).catch(()=>{});actions(d,btn('Search available catalogs',()=>openPage('Search',{query:i.name,parent:'Top 10'})),btn('Close',closeModal))})}
function hubPage(p,r){const s=r.service;const feat=heading(p,s.label,s.networkProgramming?'Network programming directory · US':'US streaming catalog','Streaming Services');actions(p,btn('Service search',()=>openPage('Browse',{service:s,type:(s.networkProgramming||s.id==='discovery-plus')?'series':'movie',ask:true,parent:'Streaming Services'})),btn('↻  Refresh',async()=>{await call('refresh');openPage('Hub',{service:s,parent:'Streaming Services'},true)}));const discoveryBar=el('div','hubDiscoveryBar');add(p,discoveryBar);const supported=s.networkProgramming||s.id==='discovery-plus'?['series']:['movie','series'];cached('service',{id:s.id,type:supported[0],page:1},v=>{if(v.items.length){const i=v.items[0];hero(feat,i,s.label+'  /  Featured');if(![i.background,i.landscapePoster,i.banner].some(url))call('meta',{owner:i.owner,type:i.type,id:i.id}).then(m=>{if(m.background&&feat.isConnected)hero(feat,Object.assign({},i,m),s.label+'  /  Featured')}).catch(()=>{})}}).catch(e=>empty(feat,e.message));
 serviceDiscovery(discoveryBar,s);for(const t of supported)rankRow(p,s.id,t,'today');if(s.id==='netflix')official(p);extraHubRows(p,s);
 for(const t of supported){const popular=section(p,'Popular '+typeName(t)),row=el('div','strip');add(popular,row);later(popular,()=>cached('service',{id:s.id,type:t,page:1},v=>showStrip(row,v.items.slice(0,16))).catch(e=>empty(row,e.message)));
 add(popular.firstChild,btn('View All ›',()=>openPage('Browse',{service:s,type:t,parent:'Streaming Services'})),btn('New Releases',()=>openPage('Browse',{service:s,type:t,newOnly:true,parent:'Streaming Services'})))}
}
function trending(p,r){const services=lineup.filter(s=>!s.networkProgramming&&(r.type==='series'||s.id!=='discovery-plus'));heading(p,'Trending',null,'On Demand');let host=el('div');add(p,select(services.map(s=>[s.id,s.label]),services[0].id,show,'Trending service'),host);function show(id){if(r.dispose)r.dispose();clear(host);const nested=el('div');add(host,nested);const state={name:'Browse',type:r.type,service:services.find(s=>s.id===id),parent:r.parent};browse(nested,state).catch(e=>empty(nested,e.message));r.onReturn=()=>state.onReturn?.();r.onLeave=()=>state.onLeave?.();r.dispose=()=>{if(state.dispose)state.dispose()}}show(services[0].id)}
function extraHubRows(p,s){const holder=el('div');add(p,holder);
 const aliases={'prime-video':['prime video','amazon prime'],'apple-tv-plus':['apple tv+','apple tv plus'],'hbo-max':['hbo max'],'ae':['a&e'],'disney-plus':['disney+','disney plus'],'discovery-plus':['discovery+','discovery plus'],'paramount-plus':['paramount+','paramount plus']};
 later(holder,async()=>{const names=aliases[s.id]||[s.label.toLowerCase()];const addons=(await call('addons')).filter(a=>a.enabled&&!a.system);
 for(const a of addons){if(!holder.isConnected)return;try{let m=await call('manifest',{id:a.id});for(const c of m.catalogs||[]){if(!['movie','series'].includes(c.type))continue;const name=String(c.name||'').toLowerCase();
 if(!names.some(n=>name.includes(n))||!(/\boriginals\b|recently added|newly added/.test(name)))continue;
 if((c.extra||[]).some(x=>x.isRequired))continue;const sec=section(holder,c.name,a.label+' · provider curated'),row=el('div','strip');add(sec,row);
 later(sec,()=>cached('catalog',{owner:a.id,type:c.type,id:c.id},v=>showStrip(row,v.items.slice(0,16))).catch(e=>empty(row,e.message)));add(sec.firstChild,btn('View All ›',()=>openPage('Browse',{catalogKey:a.id+'|'+c.id,type:c.type,parent:'Streaming Services'})))}}catch(e){}}})}
function renderPage(r,p){switch(r.name){case 'Reality TV':case 'True Crime':return factualPage(p,r);case 'Home':return home(p);case 'Streaming Services':return lineupPage(p);case 'Hub':return hubPage(p,r);case 'Top 10':return rankPage(p,r);case 'Trending':return trending(p,r);case 'Search':return searchPage(p,r);case 'Details':return details(p,r);case 'Settings':return settings(p,r);case 'Playback Providers':return playbackPage(p);case 'Providers':return providersPage(p);case 'Trakt account':return traktPage(p,r);case 'Trakt':case 'Trakt list':return traktLibrary(p,r);case 'TV Networks':return networkDashboard(p,r);case 'Network':return networkHub(p,r);case 'Network Shows':return networkShows(p,r);case 'Profiles':return profilePage(p,r);case 'Coming Soon':return comingSoon(p,r);case 'Release Calendar':return releaseCalendar(p,r);case 'Discovery':return r.provider||r.watchSource||r.mode==='Person'?discoveryPage(p,r):explorePage(p,r);case 'Episodes':return episodeCenter(p,r);case 'Favorites':return myList(p,r);case 'Continue Watching':case 'Viewing History':return libraryPage(p,r);default:return browse(p,r)}}

