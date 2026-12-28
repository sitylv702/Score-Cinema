'use strict';
function episodeLabel(e){return [e.season>=0&&e.season!=null?'S'+e.season:'',e.episode>=0&&e.episode!=null?'E'+e.episode:'',e.title||e.released||'Episode'].filter(Boolean).join(' · ')}
function episodeQueue(videos){
 const dates=new Map();for(const v of videos){const date=(v.released||'').slice(0,10);dates.set(date,(dates.get(date)||0)+1)}
 return videos.map(v=>{const out={};for(const k of ['id','season','episode','title','released','absolute','coordinateDerived','mazeEpisode','tvdbEpisode','imdbEpisode','tmdbEpisode'])if(v[k]!=null)out[k]=v[k];
 const day=(v.released||'').slice(0,10);out.uniqueDay=!!day&&dates.get(day)===1;return out})
}
function releaseItem(v){
 const item=Object.assign({},v.item);
 if(item.type==='series'&&(v.number!=null||/^maze:\d+$/.test(v.eventId)||item.episodeNumber!=null)){
 Object.assign(item,{episodeDate:v.sourceDay||v.day,episodeTitle:v.title||'',episodeId:v.eventId});
 if(v.season!=null)item.episodeSeason=v.season;if(v.number!=null)item.episodeNumber=v.number}
 return item
}
function requestedEpisode(item){return !!(item.episodeId||item.episodeDate||item.episodeNumber!=null)}
function selectEpisode(item,rows){
 const date=(item.episodeDate||'').slice(0,10),day=r=>(r.released||'').slice(0,10);
 const title=(v='')=>v.toLowerCase().replace(/[^a-z0-9\u00c0-\uffff]+/g,' ').trim();
 let a=rows.filter(r=>!date||!day(r)||day(r)===date);
 const event=/^maze:(\d+)$/.exec(item.episodeId||'');
 if(event){const exact=a.filter(r=>String(r.mazeEpisode)===event[1]||r.id==='tvmaze:'+event[1]);if(exact.length===1)return exact[0];if(a.some(r=>r.mazeEpisode!=null))return null}
 if(item.episodeId){const exact=a.filter(r=>r.id===item.episodeId);if(exact.length===1)return exact[0]}
 const exact=a.filter(r=>item.episodeSeason!=null&&item.episodeNumber>=0&&item.episodeNumber!=null&&r.season===item.episodeSeason&&r.episode===item.episodeNumber&&(!item.episodeTitle||!r.title||title(item.episodeTitle)===title(r.title)));
 if(exact.length===1)return exact[0];
 if(!date||!item.episodeTitle)return null;
 a=a.filter(r=>day(r)===date&&title(r.title)===title(item.episodeTitle));return a.length===1?a[0]:null
}
async function releasePlayable(v){
 const item=releaseItem(v);let show=item,episode=null;
 if(item.type==='series'){if(!requestedEpisode(item))return false;const m=await call('meta',{id:item.id,type:item.type,owner:item.owner});show=Object.assign({},item,m);episode=selectEpisode(item,episodeQueue(m.videos||[]));if(!episode)return false}
 const result=await call('matchedSources',{show:simple(show),episode,id:episode?episode.id:show.playId||show.id});return result.items.some(s=>!s.external&&s.full!==false)
}
const playbackSites={plex:'https://www.plex.tv',jellyfin:'https://jellyfin.org',youtube:'https://developers.google.com/youtube/v3', 'Real-Debrid':'https://real-debrid.com','Premiumize':'https://www.premiumize.me','AllDebrid':'https://alldebrid.com','TorBox':'https://torbox.app','Debrid-Link':'https://debrid-link.com'};
async function playbackPage(p){
 heading(p,'Playback Providers','Connect your personal media libraries or manage a configured source add-on.','Settings');
 const host=el('div','providerGrid');add(p,host);
 const paint=async()=>{const config=await call('playbackProviders');if(!p.isConnected)return;clear(host);
 const tile=(name,id,status,action)=>{const b=btn('',action,'providerTile'),site=playbackSites[id],icon=img(new URL(site).origin+'/favicon.ico','','providerLogo');if(icon)icon.onerror=()=>{icon.hidden=true};add(b,icon,el('b','',name),el('small','connectionState',status));add(host,b)};
 for(const v of config){
 tile(v.label,v.id,v.status,()=>openModal(v.label,d=>{
 add(d,el('p','muted',v.id==='youtube'?'Find official ESPN videos for a selected episode. Searches use your YouTube Data API quota.':'Match titles in your authorized library and open the exact item in the provider’s web player.'));
 const server=v.id==='youtube'?null:formInput('HTTPS server address',v.server||'');
 const key=formInput(v.hasKey?'Replacement token or API key':v.id==='youtube'?'YouTube Data API key':'Personal user access token','','password');key.autocomplete='off';add(d,server,key);
 const save=async fields=>{await call('playbackSave',Object.assign({id:v.id},fields));closeModal();await paint()};
 actions(d,btn('Save credentials',()=>{const fields={key:key.value.trim(),server:server?server.value.trim():''};key.value='';if(!fields.key){note('Enter a credential.');return}confirmAction('Save '+v.label,'Store this credential on this device?',()=>save(fields))}),btn('Scan from phone',pairing));
 const priority=select(Array.from(new Set([1,10,25,50,75,100,v.priority])).sort((a,b)=>a-b).map(n=>[String(n),'Priority '+n]),String(v.priority),async n=>save({priority:Number(n)}),'Provider priority');add(d,priority);
 if(v.hasKey)actions(d,btn(v.enabled?'Disable':'Enable',()=>save({enabled:!v.enabled})),btn('Test connection',async()=>{const status=await call('playbackTest',{id:v.id});closeModal();await paint();note(status)}),btn('Disconnect',()=>confirmAction('Disconnect '+v.label,'Remove this saved credential?',()=>save({disconnect:true}))));
 actions(d,btn('Provider website',()=>call('external',{url:playbackSites[v.id]})),btn('Close',closeModal))
 }))}for(const name of Object.keys(playbackSites).filter(id=>!config.some(v=>v.id===id))){
 tile(name,name,'Via configured AIOStreams',()=>openModal(name,d=>{add(d,el('p','',name+' can supply authorized media through a separately configured AIOStreams instance. Manage the account with that instance. Its enabled state and order are in Settings under Add-ons.'));actions(d,btn('Install configured URL',()=>addonInstall()),btn('Scan from phone',pairing),btn('Test AIOStreams connection',async()=>{note(await call('testSourceTransport'))}),btn('Provider website',()=>call('external',{url:playbackSites[name]})),btn('Close',closeModal))}))
 }};await paint()
}

