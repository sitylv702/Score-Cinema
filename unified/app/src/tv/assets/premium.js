'use strict';
function titleRefs(i){
 if(!i)return [];const prefix=String(i.type||'')+'|';
 const raw=[i.id,i.playId,i.providerId,i.imdbId,i.imdb,i.tmdb?'tmdb:'+i.tmdb:'',i.tvdb?'tvdb:'+i.tvdb:'',i.maze?'maze:'+i.maze:''];
 return Array.from(new Set(raw.filter(v=>v!=null&&v!==''&&v!=='null').map(v=>{let id=String(v);if(/^\d+$/.test(id))id=(i.owner||'catalog')+':'+id;return prefix+id})));
}
function sameTitle(a,b){if(!a||!b||a.type!==b.type)return false;const refs=new Set(titleRefs(a));return titleRefs(b).some(v=>refs.has(v))}
function distinctTitles(items){
 const refs=new Map(),parents=[],rows=[];
 function representative(i){while(parents[i]!==i){parents[i]=parents[parents[i]];i=parents[i]}return i}
 for(const item of items||[]){if(!item)continue;const ids=titleRefs(item),matches=ids.filter(id=>refs.has(id)).map(id=>representative(refs.get(id)));let n;
  if(matches.length){n=Math.min(...matches);for(const m of matches)parents[m]=n}else{n=rows.length;parents.push(n);rows.push(item)}
  for(const id of ids)refs.set(id,n);
 }
 return rows.filter((_,n)=>representative(n)===n);
}
function member(bucket,i){return read(bucket,[]).some(v=>sameTitle(v,i))}
function flip(bucket,i){const list=read(bucket,[]),has=member(bucket,i);write(bucket,has?list.filter(v=>!sameTitle(v,i)):[Object.assign(simple(i),{added:Date.now()}),...list]);if(bucket==='watchlist')call('traktRecord',{action:has?'list-remove':'list-add',item:i}).catch(()=>{});return !has}
function personalActions(bar,i,refresh){add(bar,btn(member('watchlist',i)?'✓  Watchlist':'+  Watchlist',()=>{flip('watchlist',i);refresh()}));if(i.type==='series')add(bar,btn(member('following',i)?'Following':'Follow series',()=>{flip('following',i);refresh()}))}
function showRows(parent,title,items){if(!items.length)return;const s=section(parent,title);const resume=title==='Continue Watching';add(s,add(el('div','strip'),...items.map(i=>resume?continueCard(i,true):card(i))))}
const optionalRows=['Continue Watching','Streaming Services','Top 10 Movies Today','Top 10 TV Shows Today','Recommended for You','Because You Watched','Your Favorite Genres','New Release Movies','New Release TV Shows','New Episodes of Your Shows','Recently Watched','Favorites'];
function rowPrefs(){
 const saved=read('homeLayout',[]),resume='Continue Watching';
 const legacy=saved.find(row=>row.name==='Continue Your Series');
 const current=saved.find(row=>row.name===resume);
 const rows=saved.filter(row=>optionalRows.includes(row.name)||row===legacy)
  .filter(row=>row!==legacy||!current)
  .map(row=>legacy&&(row===legacy||row===current)?{name:resume,on:!!(legacy.on||(current&&current.on))}:row);
 return rows.concat(optionalRows.filter(name=>!rows.some(row=>row.name===name)).map(name=>({name,on:true})));
}
function homeLayout(){openModal('Home rows',d=>{const rows=rowPrefs(),host=el('div');add(d,host);function paint(){clear(host);rows.forEach((o,n)=>{const line=el('div','settingLine');add(line,el('span','',o.name),btn(o.on?'On':'Off',()=>{o.on=!o.on;save()}),btn('↑',()=>{if(n){rows.splice(n-1,0,rows.splice(n,1)[0]);save()}}),btn('↓',()=>{if(n+1<rows.length){rows.splice(n+1,0,rows.splice(n,1)[0]);save()}}));add(host,line)})}function save(){write('homeLayout',rows);paint()}paint();actions(d,btn('Done',closeModal))})}
function historyRows(){return libraryItems('Viewing History')}
function preferredGenres(){const scores=new Map();for(const i of historyRows().concat(read('favorites',[])))for(const g of i.genres||[])scores.set(g,(scores.get(g)||0)+1);return Array.from(scores.entries()).sort((a,b)=>b[1]-a[1]).map(v=>v[0])}
function homeSections(p){
 const history=historyRows(),favs=read('favorites',[]),cw=libraryItems('Continue Watching'),genres=preferredGenres(),used=history.concat(favs);
 for(const o of rowPrefs().filter(o=>o.on)){const n=o.name;
  if(n==='Streaming Services'){const s=section(p,n);add(s,add(el('div','strip'),...lineup.map(serviceCard)));homeNetworks(p)}
  else if(n.indexOf('Top 10')===0)rankRow(p,'all',n.includes('Movies')?'movie':'series','today');
  else if(n.indexOf('New Release')===0)releaseRow(p,n.includes('Movies')?'movie':'series');
  else if(n==='Recently Watched')showRows(p,n,distinctTitles(history).slice(0,18));
  else if(n==='Favorites')showRows(p,n,favs.slice(0,18));
  else if(n==='Continue Watching')showRows(p,n,cw.slice(0,18));
  else if(n==='New Episodes of Your Shows'&&followed().length){const s=section(p,n);add(s.firstChild,btn('New Episodes ›',()=>openPage('Episodes',{parent:'Favorites'})));if(typeof tvRemote!=='undefined')continue;later(s,()=>episodesFor(followed(),()=>s.isConnected).then(all=>{const now=Date.now(),v=all.filter(i=>i.air<=now&&i.air>=now-30*86400000&&!i.watched).sort((a,b)=>b.air-a.air);if(v.length)add(s,add(el('div','strip'),...v.slice(0,12).map(i=>card(i))))}).catch(()=>{}))}
  else if(genres.length&&['Recommended for You','Because You Watched','Your Favorite Genres'].includes(n)){
   const seed=n==='Because You Watched'?history.find(i=>(i.genres||[]).length):null;if(n==='Because You Watched'&&!seed)continue;
   const genre=seed?seed.genres[0]:(genres[n==='Your Favorite Genres'&&genres.length>1?1:0]);const sectionNode=section(p,seed?'Because you watched '+seed.name:n,genre),strip=el('div','strip');add(sectionNode,strip);
   later(sectionNode,()=>cached('catalog',{owner:'cinema',type:seed?seed.type:n==='Your Favorite Genres'?'series':'movie',id:'top',extra:{genre}},v=>{const matches=v.items.filter(i=>(i.genres||[]).includes(genre)&&!used.some(h=>sameTitle(h,i)));if(matches.length)showStrip(strip,matches.slice(0,16));else sectionNode.hidden=true}).catch(()=>sectionNode.hidden=true))
  }
 }
}
function followed(){return distinctTitles(read('following',[]).concat(read('favorites',[]).filter(i=>i.type==='series')))}
async function episodesFor(shows,live){const rows=[];let n=0;async function work(){while(n<shows.length&&live()){const i=shows[n++];try{const m=await call('meta',{id:i.id,owner:i.owner,type:'series'});for(const v of m.videos||[]){const date=String(v.released||'').slice(0,10),air=Date.parse(date+'T12:00:00Z');if(!Number.isFinite(air)||v.episode==null)continue;const ref=key(i)+'|'+v.id;rows.push(Object.assign({},i,{episodeLabel:'S'+v.season+' · E'+v.episode+'  '+v.title,episodeNumber:v.episode,episodeSeason:v.season,date,air,watched:!!(read('watched:'+ref,false)||read('progress:'+ref,{}).finished),finale:['season_finale','season_finale_and_series_finale','significant_special','season finale','series finale'].filter(x=>x!=='significant_special').includes(String(v.episodeType||'').toLowerCase())}))}}catch(e){}}}await Promise.all([work(),work()]);return rows}
async function episodeCenter(p,r){heading(p,'New Episodes','Release dates for your followed and favorite series.','My List');const bar=el('div','filters'),host=el('div');let filter=r && r.seasons?'Season premieres':'Upcoming',date='';const picker=formInput('Calendar date','','date');picker.onchange=()=>{date=picker.value;paint()};add(p,bar,host);add(bar,select(['Upcoming','Recently released','Season premieres','Season finales','Unwatched'],filter,v=>{filter=v;date='';picker.value='';paint()},'Episodes'),picker);let data=[];empty(host,'Loading episode dates…');data=await episodesFor(followed(),()=>p.isConnected);function paint(){clear(host);const today=pacificDay();const a=data.filter(i=>date?i.date===date:filter==='Upcoming'?i.date>=today:filter==='Recently released'?i.date<=today&&i.air>Date.now()-90*86400000:filter==='Season premieres'?i.episodeNumber===1&&(!(r&&r.seasons)||i.date>=today):filter==='Season finales'?i.finale:!i.watched);a.sort((x,y)=>filter==='Recently released'?y.air-x.air:x.air-y.air);let day='';for(const i of a){if(i.date!==day){day=i.date;add(host,el('h3','day',day))}add(host,btn(i.name+'  ·  '+i.episodeLabel+(i.watched?'  ✓':''),()=>openPage('Details',{item:i,parent:'Favorites'}),'itemline'))}if(!a.length)empty(host,followed().length?'No matching published episode dates.':'Follow a series from its details to see its episode calendar.')}paint()}
async function myList(p,r){heading(p,'My List',null,'Score Cinema');const tools=el('div','filters'),host=el('div');add(p,tools,host);let tab=r && r.tab==='Watchlist'?'Watchlist':'Favorites',order='Recent',kind='',revision=0;
 const names=['Favorites','Watchlist','Continue Watching','Recently Watched','Completed Movies','Completed TV Shows','Followed Series'];add(tools,select(names,tab,v=>{tab=v;paint()},'Library section'),select(['Recent','A–Z'],order,v=>{order=v;paint()},'Sort'),select([['','All titles'],['movie','Movies'],['series','TV shows']],kind,v=>{kind=v;paint()},'Media type'),btn('Episode calendar',()=>openPage('Episodes',{parent:'Favorites'})));
 async function paint(){const stamp=++revision;let items=tab==='Favorites'?read('favorites',[]):tab==='Watchlist'?read('watchlist',[]):tab==='Followed Series'?read('following',[]):tab==='Continue Watching'?libraryItems(tab):historyRows();
 if(tab==='Completed Movies')items=items.filter(i=>i.type==='movie'&&i.finished);
 if(tab==='Completed TV Shows'){const done=[];for(const i of distinctTitles(items.filter(i=>i.type==='series'&&i.finished))){try{const m=await call('meta',{id:i.id,owner:i.owner,type:i.type});const ended=!!(m.status&&/^(ended|finished)$/i.test(m.status)||String(m.releaseInfo||'').match(/\d{4}\s*[-–]\s*\d{4}/)),eps=(m.videos||[]).filter(v=>v.season>0&&v.episode>0);if(ended&&eps.length&&eps.every(v=>read('watched:'+key(i)+'|'+v.id,false)||read('progress:'+key(i)+'|'+v.id,{}).finished))done.push(i)}catch(e){}}items=done}
 const remoteKind={'Watchlist':'Watchlist','Recently Watched':'History','Completed Movies':'Watched movies','Continue Watching':'Progress'}[tab];
 if(remoteKind){try{const incoming=await call('traktRows',{kind:remoteKind});for(const other of incoming){const at=Date.parse(other.remoteTime)||0,index=items.findIndex(local=>sameTitle(local,other)&&local.episodeSeason===other.episodeSeason&&local.episodeNumber===other.episodeNumber);if(index<0)items=items.concat(other);else if(tab==='Continue Watching'&&at>(items[index].at||0))items=items.map((v,n)=>n===index?Object.assign({},v,other,{position:0,at}):v)}}catch(e){}}
 if(stamp!==revision)return;clear(host);items=items.filter(i=>!kind||i.type===kind);if(order==='A–Z')items=items.slice().sort((a,b)=>a.name.localeCompare(b.name));if(!items.length){empty(host,'No titles in this section yet.');return}const g=el('div','grid');add(host,g);for(const i of items){const b=el('div');add(b,tab==='Continue Watching'?continueCard(i):card(i));const bucket={'Favorites':'favorites','Watchlist':'watchlist','Followed Series':'following'}[tab];if(bucket)add(b,btn('Remove',async()=>{if(member(bucket,i))flip(bucket,i);else if(tab==='Watchlist'){await call('traktRecord',{action:'list-remove',item:i});await call('traktSync')}paint()}));else if(tab==='Continue Watching')add(b,btn('Remove',()=>{const k=i.entryKey||key(i);write('progress:'+k,Object.assign({},read('progress:'+k,{}),{hidden:true}));paint()}));add(g,b)}}
 r.onReturn=paint;paint()
}
function premiumSettings(p){const sec=section(p,'Discovery and accounts');actions(sec,btn('Episode notifications',()=>openModal('Episode notifications',d=>{add(d,el('p','',pref('episodeNotifications','off')==='on'?'Enabled for followed and favorite series.':'Receive a daily alert when a followed episode has a published release date.'));actions(d,btn('Enable',async()=>{note(await call('episodeAlerts',{enabled:true}));closeModal()}),btn('Disable',async()=>{await call('episodeAlerts',{enabled:false});closeModal()}),btn('Close',closeModal))})),btn('NEXUS AI Control Center',()=>openPage('NEXUS AI Control Center',{parent:'Settings'})),btn('Metadata Providers & API Keys',()=>openPage('Providers',{parent:'Settings'})),btn('Trakt',()=>openPage('Trakt account',{parent:'Settings'})),btn('Customize Home',homeLayout),btn('My List',()=>openPage('Favorites',{parent:'Favorites'})))}
async function providersPage(p){heading(p,'Metadata Providers & API Keys','Choose which providers contribute to discovery.','Settings');const host=el('div','providerGrid');add(p,host);const all=await call('providers');for(const v of all){const b=btn('',()=>providerDialog(v,p),'providerTile');add(b,img(v.logo,'','providerLogo'),el('b','',v.label),el('small','connectionState',v.status),el('span','providerFeatures',v.features));add(host,b)}}
function providerDialog(v,p){openModal(v.label,d=>{add(d,el('p','',v.features),el('p','muted',v.auth+' · '+v.limits));if(v.last)add(d,el('small','','Last successful connection '+new Date(v.last).toLocaleString()));const refresh=()=>openPage('Providers',{parent:'Settings'},true);
 if(v.id==='aiometa')actions(d,btn('Manage independent instances',()=>navTo('Settings')),btn('Test connection',async()=>{note(await call('providerTest',{id:v.id}));refresh()}));
 else if(!v.restricted){if(!v.public){const input=formInput(v.hasKey?'Enter replacement credential':v.auth,'','password'),pin=v.id==='tvdb'?formInput('Optional subscriber PIN','','password'):null;add(d,input,pin);actions(d,btn('Save credential',()=>{const fields={id:v.id,key:input.value.trim()};if(pin)fields.pin=pin.value;input.value='';if(pin)pin.value='';confirmAction('Save '+v.label,'Save this credential on this device?',async()=>{await call('providerSave',fields);refresh()})}),btn('Scan from phone',pairing));if(v.hasKey)actions(d,btn('Forget credential',()=>confirmAction('Forget credential','Remove this provider credential from the device?',async()=>{await call('providerSave',{id:v.id,forget:true});refresh()})))}
 if(v.id==='tmdb')add(d,el('p','muted','This product uses the TMDB API but is not endorsed or certified by TMDB. Availability data powered by JustWatch.'));const pr=formInput('Priority',String(v.priority),'number');pr.min=1;pr.max=100;add(d,el('small','','Provider priority'),pr);actions(d,btn('Save priority',async()=>{await call('providerSave',{id:v.id,priority:Number(pr.value)});refresh()}),btn(v.enabled?'Disable':'Enable',async()=>{await call('providerSave',{id:v.id,enabled:!v.enabled});refresh()}));actions(d,btn('Test connection',async()=>{note(await call('providerTest',{id:v.id}));refresh()}),btn('Refresh',async()=>{await call('refresh');note(await call('providerTest',{id:v.id}));refresh()}))}
 actions(d,btn('Provider website',()=>call('external',{url:v.website})),btn('Close',closeModal))})}
async function pairedConfig(){const v=await call('pairKind');if(v.kind==='addon'){addonInstall('',true);return}let saved=false;openModal('Save '+v.label+' credential?',d=>{add(d,el('p','','A private configuration arrived from the paired phone.'));actions(d,btn('Cancel',closeModal),btn('Save on this device',async()=>{saved=true;await call('pairSave',{id:v.id});closeModal();note('Credential saved.')}))},()=>{if(!saved)call('pairDiscard').catch(()=>{})})}
async function traktPage(p,r){heading(p,'Trakt','Connect your personal account to synchronize with Trakt.',r.parent);const v=await call('traktStatus');const box=section(p,v.connected?(v.account||'Connected account'):'Account disconnected',v.mode+' application');const msg=el('p','muted',v.last?'Last synced '+new Date(v.last).toLocaleString():'Your local library is available offline.');add(box,msg);
 actions(box,btn('Calendar',()=>openPage('Trakt Calendar',{parent:'Trakt'})));
 if(!v.connected){actions(box,btn('Connect Account',async()=>{const a=await call('traktStart');let timer,closed=false;openModal('Add device',d=>{const qr=el('img','qr');qr.src=a.qr;add(d,qr,el('p','',a.url),el('b','activation',a.code));actions(d,btn('Open activation website',()=>call('external',{url:a.url})),btn('Cancel',closeModal));async function poll(){if(closed)return;if(Date.now()>a.expires){note('Code expired. Start again.');closeModal();return}try{const r=await call('traktPoll');if(closed)return;if(r.connected){closeModal();openPage('Trakt account',{parent:r.parent},true)}else timer=setTimeout(poll,1000*(r.interval||a.interval))}catch(e){note(e.message);closeModal()}}timer=setTimeout(poll,1000*a.interval)},()=>{closed=true;clearTimeout(timer);call('traktCancel').catch(()=>{})})}));return}
 actions(box,btn('Sync now',async()=>{msg.textContent='Synchronizing…';const r=await call('traktSync');msg.textContent=r.failed.length?'Unavailable sections · '+r.failed.join(', '):'Synced '+new Date().toLocaleTimeString()}),btn('Disconnect',()=>confirmAction('Disconnect Trakt','Keep your native Score Cinema viewing library on this device.',async()=>{try{await call('traktDisconnect')}finally{openPage('Trakt account',{parent:r.parent},true)}})));
 const groups=section(p,'Synced library');for(const n of ['Watchlist','History','Progress','Watched movies','Watched shows','Lists'])actions(groups,btn(n,()=>remoteList(n,n)))}
async function remoteList(kind,name){const rows=await call('traktRows',{kind});openModal(name,d=>{if(!rows.length)empty(d,'No synced entries.');for(const i of rows)add(d,btn(i.name+(i.episodeLabel?' · '+i.episodeLabel:''),()=>i.listId?remoteList('list:'+i.listId,i.name):openPage('Details',{item:i,parent:'Settings'}),'itemline'));actions(d,btn('Close',closeModal))})}
function discoverTools(p,r,type){const host=el('div','filters');add(p,host);add(host,btn('Explore categories',()=>openModal('Explore '+typeName(type),d=>{const list=['Popular','Trending','Top rated','Coming soon','Most anticipated','Hidden gems','Documentaries','Leaving soon','Award winners'];if(type==='series')list.push('Reality TV');for(const mode of list)add(d,btn(mode,()=>openPage('Discovery',{type,mode,parent:r.parent||r.name}),'itemline'));const values=[];for(let y=Math.floor(new Date().getFullYear()/10)*10;y>=1890;y-=10)values.push([String(y),y+'s']);const decade=select(values,'2000',()=>{},'Decade');add(d,decade,btn('Browse decade',()=>openPage('Discovery',{mode:'Decade',type,year:Number(decade.value),parent:r.parent||r.name})),btn('Close',closeModal))})))}
function serviceDiscovery(p,s){const names=catalogServiceNames,aliases=serviceAliases(s);function chipGroup(label,buttons){const g=el('div','hubChipGroup'),row=el('div','hubChipRow');add(g,el('span','hubChipLabel',label),add(row,...buttons));add(p,g)}later(p,async()=>{const cfg=await call('providers');if(!p.isConnected)return;clear(p);
 if(names[s.id]&&cfg.some(v=>v.id==='tmdb'&&v.enabled)){for(const type of ['movie','series'])try{const providers=await catalogData('providerIds',{type});if(!p.isConnected)return;const match=providers.find(v=>names[s.id].some(x=>x.toLowerCase()===v.provider_name.toLowerCase()));if(!match)continue;const modes=type==='series'?['Popular','Documentaries','Reality TV']:['Popular','Documentaries'];chipGroup('All '+typeName(type),modes.map(mode=>btn(mode,()=>openPage('Discovery',{mode,type,provider:match.provider_id,service:s,parent:'Streaming Services'}))))}catch(e){}}
 if(cfg.some(v=>v.id==='watchmode'&&v.enabled)&&p.isConnected){try{const directory=await call('watchIds');if(!p.isConnected)return;const hit=directory.find(v=>aliases.some(n=>v.name.toLowerCase()===n.toLowerCase())&&v.type==='sub');if(hit)chipGroup('U.S. Catalog',['movie','series'].map(type=>btn('View All '+typeName(type),()=>openPage('Discovery',{mode:'Popular',type,watchSource:hit.id,service:s,parent:'Streaming Services'}))))}catch(e){}}})}
init().then(async()=>{const event=await call('releaseNotification');if(event&&!profileGate)openPage('Release Calendar',{day:event,parent:'Release Calendar'});return call('notificationRoute')}).then(open=>{if(open&&!profileGate)openPage('Episodes',{parent:'Favorites'})}).catch(e=>empty(main,e.message));

// The sidebar uses the active profile's existing Trakt session and synced records.
async function traktLibrary(p,r){
 const listPage=r.name==='Trakt list';
 const kinds=['Watchlist','Progress','History','Watched movies','Watched shows','Lists'];
 let kind=listPage?r.kind:'Watchlist',revision=0,syncing=false,returnFromAccount=false;
 heading(p,listPage?r.title:'Trakt',null,listPage?'Trakt':'On Demand');
 const tools=el('div','filters'),notice=el('p','muted'),folders=el('div','actions'),results=el('div');
 add(p,tools,notice,folders,results);
 const grid=virtualGrid(results);
 r.dispose=()=>{revision++;grid.dispose()};
 const picker=select(kinds,kind,value=>{kind=value;load()},'Trakt section');
 const syncButton=btn('Sync now',sync);
 const account=btn('Trakt account',()=>{
  returnFromAccount=true;
  openPage('Trakt account',{parent:'Trakt'});
 });
 if(!listPage)add(tools,picker,btn('Calendar',()=>openPage('Trakt Calendar',{parent:'Trakt'})),syncButton,account);
 async function load(){
  const stamp=++revision,sectionName=kind;
  try{
   const rows=await call('traktRows',{kind:sectionName});
   if(stamp!==revision)return;
   if(!p.isConnected){refreshOnReturn=true;return}
   clear(folders);
   if(sectionName==='Lists'){
    grid.set([]);
    for(const list of rows)if(list.listId)add(folders,btn(list.name,()=>openPage('Trakt list',{
     parent:'Trakt',title:list.name,kind:'list:'+list.listId
    })));
   }else{
    grid.set(rows);
    if(listPage && document.activeElement===by('menu') && !navigationOpen())tvRemote.first(results);
   }
   notice.textContent=rows.length?'':'No synced titles in this section.';
  }catch(error){if(stamp===revision&&p.isConnected)notice.textContent=error.message}
 }
 async function sync(){
  if(syncing)return;
  syncing=true;syncButton.setAttribute('aria-busy','true');notice.textContent='Syncing Trakt…';
  try{
   const status=await call('traktSync');
   if(!p.isConnected){refreshOnReturn=true;return}
   await load();
   if(status.failed&&status.failed.length)notice.textContent='Sync unavailable for '+status.failed.join(', ')+'.';
  }catch(error){if(p.isConnected)notice.textContent=error.message}
  finally{syncing=false;syncButton.removeAttribute('aria-busy')}
 }
 let refreshOnReturn=false;
 async function openLibrary(){
  const status=await call('traktStatus');
  if(!p.isConnected){refreshOnReturn=true;return}
  if(!listPage){
   picker.hidden=syncButton.hidden=!status.connected;
   account.textContent=status.connected?'Trakt account':'Connect Trakt';
  }
  if(!status.connected){
   revision++;grid.set([]);clear(folders);
   notice.textContent='Connect your Trakt account to see your titles.';
   if(!listPage && (document.activeElement===picker || document.activeElement===document.body))okFocus(account);
   return;
  }
  await load();
  if(!listPage&&!status.last&&p.isConnected)await sync();
 }
 r.onReturn=()=>{if(returnFromAccount||refreshOnReturn){returnFromAccount=refreshOnReturn=false;openLibrary().catch(e=>{notice.textContent=e.message})}};
 await openLibrary();
}
