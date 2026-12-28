'use strict';
const networkCategories=['All Networks','Broadcast','Reality TV','Drama','Crime','Documentaries','Lifestyle','Comedy'];
function netShows(n,mode,search=false){openPage('Network Shows',{network:n,mode,search,parent:'TV Networks'})}
function networkTile(n){
 const b=btn('',()=>openPage('Network',{network:n,parent:'TV Networks'}),'service networkTile');
 b.dataset.network=n.id;b.setAttribute('aria-label',n.label);b.style.setProperty('--brand',n.accent);
 add(b,img(n.logo,n.label),el('b','',n.label));return b
}
function homeNetworks(p){
 const sec=section(p,'Popular TV Networks'),strip=el('div','strip networkStrip');
 add(sec.firstChild,btn('View All Networks ›',()=>navTo('TV Networks'),'textAction'));add(sec,strip);
 for(const n of networks)add(strip,networkTile(n))
}
function networkDashboard(p,r){
 heading(p,'TV Networks',null,'On Demand');const filters=el('div','filters'),grid=el('div','netGrid');add(p,filters,grid);
 function show(category){r.category=category;clear(grid);for(const n of networks.filter(v=>category==='All Networks'||v.categories.includes(category)))add(grid,networkTile(n))}
 add(filters,select(networkCategories,r.category||'All Networks',show,'Network category'));show(r.category||'All Networks')
}
function networkSchedule(p,n){
 const row=section(p,'Release calendar','Pacific Time'),strip=el('div','strip');
 const calendar=(kind)=>openPage('Release Calendar',{networkId:n.id,kind,range:'Upcoming week',parent:'TV Networks'});
 actions(row,...[[typeof tvRemote!=='undefined'?'New episodes':'Upcoming episodes','New episodes'],['Season premieres','Season premiere'],['Season finales','Season finale'],['Series finales','Series finale']].map(v=>btn(v[0],()=>calendar(v[1]))));
 if(typeof tvRemote!=='undefined')return;
 add(row,strip);
 later(row,async()=>{let found=0;for(let offset=-1;offset<=2&&row.isConnected;offset++){
  const a={day:addDays(pacificDay(),offset),source:'maze',page:1};try{let v=await call('calendarRead',a);if(!v.fresh)v=await call('calendarPage',a);
   if(!row.isConnected)return;for(const event of v.items.filter(e=>e.network===n.id)){const i=Object.assign(releaseItem(event),{episodeLabel:[dateLabel(event.day),event.title].filter(Boolean).join(' · '),episodeSeason:event.season,episodeNumber:event.number});add(strip,card(i));found++}
  }catch(e){}
 }if(row.isConnected&&!found)empty(strip,'No verified episodes in this four-day window. Select a calendar filter for other dates.')})
}
function qualifiedNetworkCatalog(c,n){
 const normalize=s=>String(s||'').toLowerCase().replace(/[–—:|·_-]/g,' ').replace(/\s+/g,' ').trim();
 const label=normalize(c.name),aliases=[normalize(n.label),normalize(n.upstream)];
 return aliases.some(a=>['originals','original programming','original movies','produced movies','specials','original specials','trending shows'].some(k=>label===a+' '+k||label===k+' '+a))
}
function curatedNetworkRows(p,n){
 const anchor=el('div','networkExtras');add(p,anchor);later(anchor,async()=>{
 for(const a of (await call('addons')).filter(x=>x.enabled&&!x.system)){if(!anchor.isConnected)return;
  let manifest;try{manifest=await call('manifest',{id:a.id})}catch(e){continue}
  for(const c of manifest.catalogs||[]){if(!['movie','series'].includes(c.type)||(c.extra||[]).some(x=>x.isRequired)||!qualifiedNetworkCatalog(c,n))continue;
   const sec=section(anchor,c.name,a.label+' · curated catalog'),strip=el('div','strip');add(sec,strip);
   later(sec,()=>cached('catalog',{owner:a.id,type:c.type,id:c.id},v=>showStrip(strip,v.items.slice(0,16))).catch(e=>empty(strip,e.message)));
   add(sec.firstChild,btn('View All ›',()=>openPage('Browse',{catalogKey:a.id+'|'+c.id,type:c.type,parent:'TV Networks'})))
  }
 }
 })
}
function networkHub(p,r){
 const n=r.network,feature=heading(p,n.label,'US television network','TV Networks');
 actions(p,btn('All TV Shows',()=>netShows(n,'All TV Shows')),btn('Search '+n.label,()=>netShows(n,'All TV Shows',true)),btn('First-run series',()=>netShows(n,'First-run series')));
 let renderedFeature=false;
 for(const mode of ['Popular','Currently airing','Trending','Completed series']){
  const row=section(p,mode==='Popular'?'Popular shows':mode,mode==='Trending'?'Rising in the TVmaze network directory':null),strip=el('div','strip');add(row,strip);add(row.firstChild,btn('View All ›',()=>netShows(n,mode)));
  const loadRow=()=>cached('networkCatalog',{id:n.id,mode,source:'maze',page:1},v=>{
   clear(strip);if(!v.items.length){empty(strip,mode==='Trending'?'No verified upward movement between daily observations yet.':'No verified titles in this category.');return}
   for(const i of v.items.slice(0,12))add(strip,card(i));
   if(mode==='Popular'&&!renderedFeature){renderedFeature=true;const i=v.items[0];
    hero(feature,i,n.label+' / Featured show',false,true);
    call('meta',{owner:i.owner,id:i.id,type:i.type}).then(m=>{if(feature.isConnected)hero(feature,Object.assign({},i,m),n.label+' / Featured show',false,true)}).catch(()=>{})

   }
  }).catch(e=>empty(strip,e.message));
  if(mode==='Popular'){loadRow()}else later(row,loadRow)
 }
 curatedNetworkRows(p,n)
}
