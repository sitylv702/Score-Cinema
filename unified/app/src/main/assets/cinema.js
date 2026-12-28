'use strict';
function runtimeLabel(value){
 const raw=tidy(value).trim();
 if(!raw||/^(?:0+(?:\.0+)?|n\/a|unknown)$/i.test(raw))return '';
 return /^\d+(?:\.\d+)?$/.test(raw)?Number(raw)+' min':raw;
}
function detailFacts(i){
 const year=[i.releaseInfo,i.releaseDate,i.year].map(tidy).join(' ').match(/\b(?:18|19|20)\d{2}\b/);
 const range=tidy(i.releaseInfo).match(/^(\d{4})\s*[-–—]\s*(\d{4}|present|ongoing)?$/i);
 const years=range?range[1]+' – '+(range[2]||'Present'):year&&year[0];
 const certification=tidy(i.ageRating).trim();
 return [years,certification==='N/A'?'':certification,
  runtimeLabel(i.runtime),Array.isArray(i.genres)?i.genres.filter(Boolean).join(', '):tidy(i.genres)].filter(Boolean).join('  ·  ');
}
// NuvioTV HeroCarousel / HeroBackdropState and NuvioMobile DetailHero / BackdropFocus.
// Modified for the NITEOWL WebView, December 2026. See notices/NUVIO-LAYOUT.txt.
function cinematicBanner(host,label){
 host.classList.add('hero');if(!host.classList.contains('detailHero'))host.tabIndex=0;else host.removeAttribute('tabindex');host.setAttribute('role','region');host.setAttribute('aria-label',label);
 const veil=el('div','heroVeil');add(host,veil);
 let serial=0,displayed=null,displayedUrl='',lastRequest=null;
 return function show(candidates){
  const urls=Array.from(new Set(candidates.map(url).filter(Boolean)));
  const request=JSON.stringify(urls);if(request===lastRequest)return;lastRequest=request;
  const revision=++serial;
  function next(){
   if(revision!==serial)return;
   const src=urls.shift();
   if(!src){if(displayed)displayed.remove();displayed=null;displayedUrl='';host.classList.remove('hasBackdrop');host.style.removeProperty('--hero-image');return}
   if(src===displayedUrl)return;
   const art=el('img','heroArt');art.alt='';art.referrerPolicy='no-referrer';
   art.onload=()=>{
    if(revision!==serial)return;
    const aspect=art.naturalWidth/art.naturalHeight;
    if(aspect<1.45){next();return}
    if(displayed)displayed.remove();host.insertBefore(art,veil);
    displayed=art;displayedUrl=src;host.style.setProperty('--hero-image', 'url('+JSON.stringify(src)+')');host.classList.add('hasBackdrop');
   };
   art.onerror=next;art.src=src;
  }
  next();
 };
}
function sectionHeading(p,title,sub,over){
 const h=el('div','hero sectionHero'),copy=el('div','heroText');
 h._banner={present:cinematicBanner(h,title),key:null};
 if(over)add(copy,el('div','over',over));add(copy,el('h1','',title));
 if(sub)add(copy,el('p','',sub));add(h,copy);add(p,h);return h;
}
function hero(p,i,tag='Featured',details=false,network=false){
 const state=p._banner||(p._banner={present:cinematicBanner(p,i.name||tag),key:null});
 p.classList.remove('sectionHero');p.setAttribute('aria-label',i.name||tag);
 for(const child of [...p.children])if(!child.matches('.heroArt,.heroVeil'))child.remove();
 const candidates=details?[i.background,i.landscapePoster,i.banner]:featuredSources(p,{item:i});
 const key=JSON.stringify(candidates);
 if(!details){
  // Service and network featured titles share the carousel art rules. Keep the detail layout intact.
  p.classList.add('titleBackdrop');
  if(!state.landscape)state.landscape=featuredBackdrop(p);
  if(state.titleId!==i.id)state.landscape.clear();
  state.titleId=i.id;
  if(state.key!==key){state.key=key;state.landscape(candidates,i,()=>{},state.landscape.clear)}
 }else if(state.key!==key){state.key=key;state.present(candidates)}

 const h=el('div','heroText');add(h,el('div','over',tag),el('h1','',i.name),el('small',details?'detailFacts':'',details?detailFacts(i):[tidy(i.releaseInfo).slice(0,9),i.imdbRating?'★ '+i.imdbRating:'',(i.genres||[]).slice(0,2).join(' · ')].filter(Boolean).join('   ·   ')));if(details)h.lastElementChild.title=h.lastElementChild.textContent;if(details&&url(i.logo)){const official=img(i.logo,'','titleArt');if(official){official.onload=()=>{const t=h.querySelector('h1');if(t)t.classList.add('srTitle')};h.insertBefore(official,h.querySelector('h1'))}}if(!details&&i.description)add(h,el('p','',i.description));if(network)actions(h,btn('More Info',()=>openPage('Details',{item:i,parent:'TV Networks'})));else if(!details)actions(h,btn('▶  Watch Now',()=>openPage('Details',{item:i,autoplay:true,parent:route.parent||route.name}),'act primary'),btn('More Info',()=>openPage('Details',{item:i,parent:route.parent||route.name})));add(p,h);}
const ratingBrands=[
 ['imdb','IMDb',10],['tmdb','TMDB',10],['tomatoes','Rotten Tomatoes',100],['metacritic','Metacritic',100]
];
function titleRatings(parent,i){
 const scores=new Map();
 function put(source,raw){
  const brand=ratingBrands.find(b=>b[0]===source);
  if(!brand||raw==null)return;
  const match=String(raw).trim().match(/^(\d+(?:\.\d+)?)(?:\s*(%|\/10|\/100))?$/);
  if(!match)return;
  const n=Number(match[1]),max=brand[2];
  if(n>max||(match[2]&&(match[2]==='%'?100:Number(match[2].slice(1)))!==max))return;
  scores.set(source,String(Math.round(n*10)/10)+(source==='tomatoes'?'%':'/'+max));
 }
 if(i.baseImdb!=null)put('imdb',i.baseImdb);
 for(const row of i.mdbRatings||[])if(row&&row.votes!==0)put(row.source,row.value);
 const labels={'Internet Movie Database':'imdb','Rotten Tomatoes':'tomatoes','Metacritic':'metacritic'};
 for(const row of i.omdbRatings||[])if(row)put(labels[row.Source],row.Value);
 put('imdb',i.omdbImdb);put('metacritic',i.omdbMeta);put('tmdb',i.tmdbScore);
 if(!scores.size)return;
 const bar=el('div','ratingRow');bar.setAttribute('role','group');bar.setAttribute('aria-label','Ratings');
 for(const [id,label] of ratingBrands){
  if(!scores.has(id))continue;
  const badge=el('span','ratingScore'),icon=img('art/ratings/'+id+'.png',label);
  badge.title=label+' '+scores.get(id);add(bar,add(badge,icon,el('strong','',scores.get(id))));
 }
 add(parent,bar);
}
function titleDetailRows(item){
 function value(...values){
  for(const field of values){
   const parts=(Array.isArray(field)?field:[field]).map(v=>typeof v==='object'&&v?v.name:v)
    .filter(v=>typeof v==='string'||typeof v==='number').map(v=>String(v).trim())
    .filter(v=>v&&!/^(?:n\/a|unknown|null|undefined|-)$/i.test(v));
   if(parts.length)return parts.join(', ');
  }
  return '';
 }
 const year=[item.releaseDate,item.releaseInfo,item.year].map(tidy).join(' ').match(/\b(?:18|19|20)\d{2}\b/);
 const status=value(item.status);
 const labels={'returning series':'Returning','running':'Returning','ended':'Ended','cancelled':'Canceled','canceled':'Canceled'};
 return [
  ['Status',labels[status.toLowerCase()]||status],
  ['Release year',year&&year[0]],
  ['Runtime',runtimeLabel(value(item.runtime))],
  ['Certification',value(item.ageRating,item.certification)],
  ['Country of origin',value(item.origin_country,item.countryOfOrigin,item.country)],
  ['Original language',value(item.originalLanguage,item.original_language,item.language)]
 ].filter(row=>row[1]);
}
function titleDetailsPanel(parent,item){
 const rows=titleDetailRows(item);
 const series=item.type==='series';
 if(!rows.length&&!series)return;
 const block=section(parent,series?'Show Details':'Movie Details'),list=el('dl','titleDetailsList');
 if(series&&typeof tvRemote!=='undefined'){block.tabIndex=0;block.setAttribute('aria-label','Show Details')}
 if(!rows.length){empty(block,'No show details available.');return}
 for(const [label,value] of rows)add(list,el('dt','',label),el('dd','',value));
 add(block,list);
}
function relatedTitles(p,i){
 function populate(strip,items){
  clear(strip);
  for(const title of items){
   const image=[title.background,title.landscapePoster,title.banner].find(url);
   const tile=card(title);tile.onclick=()=>openPage('Details',{item:title,parent:route.parent||route.name});
   if(image){const photo=tile.querySelector('.photo'),old=photo.querySelector('img');if(old)old.remove();photo.insertBefore(img(image),photo.firstChild)}
   add(strip,tile);
  }
 }
 const series=i.type==='series';
 const items=(Array.isArray(i.moreLikeThis)?i.moreLikeThis:[]).filter(m=>m&&m.id&&m.name).map(m=>Object.assign({owner:i.owner,type:i.type},m))
  .filter(m=>!series||(m.type==='series'&&!sameTitle(m,i)));
 if(items.length){const row=section(p,'More Like This'),strip=el('div','strip');add(row,strip);populate(strip,items);return}
 if(series){
  const genre=(i.genres||[])[0],row=section(p,'More Like This',genre||'Popular series'),strip=el('div','strip');
  add(row,strip);
  empty(strip,'Loading series…');
  later(row,()=>cached('catalog',{owner:'cinema',type:'series',id:'top',extra:genre?{genre}:{}},v=>{
   const titles=distinctTitles((v.items||[]).filter(x=>x&&x.name&&x.id&&x.type==='series'&&!sameTitle(x,i)));
   populate(strip,titles.slice(0,12));
   if(!titles.length)empty(strip,'No series recommendations available.');
  }).catch(()=>{clear(strip);empty(strip,'Series recommendations are unavailable.')}));
  return;
 }
 if((i.genres||[]).length){
  const g=i.genres[0],s=section(p,'More Like This',g),strip=el('div','strip');add(s,strip);
  later(s,()=>cached('catalog',{owner:'cinema',type:i.type,id:'top',extra:{genre:g}},v=>{
   const items=v.items.filter(x=>!sameTitle(x,i)&&(x.genres||[]).includes(g));
   if(items.length)populate(strip,items.slice(0,12));else s.hidden=true;
  }).catch(()=>s.hidden=true));
 }
}
function episodeState(ref,item={}){
 const saved=read('progress:'+ref,{});
 const position=Math.max(0,Number(saved.position)||0);
 const percent=Math.min(100,Math.max(0,Number(saved.remotePercent||item.remotePercent)||0));
 const watched=!!(saved.finished||read('watched:'+ref,false));
 return {position,percent,watched,label:watched?'✓ Watched':position||percent?'↩ Return':''};
}
function episodeTime(ms){
 const seconds=Math.floor(ms/1000),minutes=Math.floor(seconds/60);
 return (minutes>=60?Math.floor(minutes/60)+':'+String(minutes%60).padStart(2,'0'):minutes)+':'+String(seconds%60).padStart(2,'0');
}
// Ask on the originating card, before metadata or sources can change focus.
function continueCard(item,wide=false){
 const cardButton=wide&&typeof tvRemote!=='undefined'?tvRemote.resumeCard(item):card(item);
 // A refresh may replace the launching node while this choice is open.
 cardButton.dataset.continueKey=JSON.stringify([key(item),item.episodeId||'',item.episodeSeason,item.episodeNumber]);
 const showDetails=cardButton.onclick;
 cardButton.onclick=()=>{if(!beginContinue(item,cardButton))showDetails()};
 return cardButton;
}
function beginContinue(item,origin){
 const base=key(item),series=item.type==='series';
 // Next-up cards can carry the previous episode's entryKey for removal only.
 if(series&&!item.episodeId&&item.position>0&&String(item.entryKey||'').startsWith(base+'|')){
  item=Object.assign({},item,{episodeId:item.entryKey.slice(base.length+1)});
 }
 if(series&&!requestedEpisode(item))return false;
 const ref=series?(item.episodeId?base+'|'+item.episodeId:null):base;
 const local=ref&&read('progress:'+ref,null);
 const saved=local&&(local.at||0)>=(item.at||0)?local:item;
 if(saved.finished)return false;
 const position=Math.max(0,Number(saved.position)||0);
 const percent=Math.min(100,Math.max(0,Number(saved.remotePercent)||0));
 if(!position&&!percent)return false;
 if(origin)okFocus(origin);
 const parent=origin?(route.parent||route.name):'Home';
 resumePrompt(item.episodeLabel||item.name,{position,percent},offset=>{
  openPage('Details',{item,autoplay:true,parent,resumeStart:offset,resumePercent:percent});
 },origin?null:()=>call('exit').catch(err=>note(err.message)));
 return true;
}
let nextResumeId=0;
function resumePrompt(title,saved,choose,cancel){
 const id=++nextResumeId;
 const native=Owl.tv()&&typeof Niteowl.resumeDialog==='function';
 let chosen=false,active=false,buttons=[],selected=0;
 const background=[by('mobile'),rail,main].filter(n=>n&&!n.hasAttribute('inert'));
 function accept(offset){if(active&&!chosen){chosen=true;closeModal();choose(offset)}}
 function restore(){
  if(!active||shade.hidden)return;
  const target=buttons[selected];
  if(document.activeElement!==target)okFocus(target);
 }
 function keepFocus(e){
  const index=buttons.indexOf(e.target);
  if(index>=0)selected=index;
  else{e.stopImmediatePropagation();restore()}
 }
 function restoreIfBlurred(){Promise.resolve().then(restore)}
 // The TV activity routes Android D-pad releases to this exact popup only.
 // Browser keys and native remote input share one selected element.
 function command(serial,key,repeat=false,shift=false){
  if(!active||serial!==id||shade.hidden)return false;
  if(['Escape','Backspace','BrowserBack','GoBack'].includes(key)){
   if(!repeat)closeModal();
  }else if(key==='Enter'||key==='Select'||key===' '){
   if(!repeat){restore();buttons[selected].click()}
  }else{
   if(key==='Tab'||['ArrowLeft','ArrowRight','ArrowUp','ArrowDown'].includes(key)){
    const step=key==='Tab'?(shift?-1:1):key==='ArrowLeft'||key==='ArrowUp'?-1:1;
    const next=selected+step;
    selected=key==='Tab'?(next+buttons.length)%buttons.length:Math.max(0,Math.min(next,buttons.length-1));
   }
   restore();
  }
  return true;
 }
 function keys(e){
  e.stopImmediatePropagation();e.preventDefault();
  if(e.type==='keydown')command(id,e.keyCode===23?'Enter':e.key,e.repeat,e.shiftKey);
 }
 openModal(title,d=>{
  d.classList.add('resumePrompt');
  const restart=btn('Start from beginning',()=>accept(0));
  const stamp=saved.position?episodeTime(saved.position):Math.round(saved.percent)+'%';
  const resume=btn('Return · '+stamp,()=>accept(saved.position||-1),'act primary');
  buttons=saved.position||saved.percent?(saved.watched?[restart,resume]:[resume,restart]):[restart];
  buttons.push(btn('Cancel',closeModal));
  actions(d,...buttons);
  active=true;
  background.forEach(n=>n.setAttribute('inert',''));
  window.addEventListener('focusin',keepFocus,true);
  window.addEventListener('focus',restore);
  window.addEventListener('niteowl:foreground',restore);
  d.addEventListener('focusout',restoreIfBlurred);
  window.addEventListener('keydown',keys,true);
  window.addEventListener('keyup',keys,true);
  restore();
  requestAnimationFrame(restore);
  if(native){
   window.onResumeRemote=command;
   Niteowl.resumeDialog(pageToken,id,true);
  }
 },()=>{
  active=false;
  if(native){
   delete window.onResumeRemote;
   Niteowl.resumeDialog(pageToken,id,false);
  }
  window.removeEventListener('keydown',keys,true);
  window.removeEventListener('keyup',keys,true);
  window.removeEventListener('focusin',keepFocus,true);
  window.removeEventListener('focus',restore);
  window.removeEventListener('niteowl:foreground',restore);
  dialog.removeEventListener('focusout',restoreIfBlurred);
  background.forEach(n=>n.removeAttribute('inert'));
  dialog.classList.remove('resumePrompt');
  if(prevFocus&&!prevFocus.isConnected&&prevFocus.dataset.continueKey){
   const original=prevFocus.dataset.continueKey;
   prevFocus=Array.from(main.querySelectorAll('[data-continue-key]')).find(b=>b.dataset.continueKey===original)||prevFocus;
  }
  if(!chosen&&cancel)cancel();
 });
}
function titleSynopsis(){
 const box=el('div','titleSynopsis'),text=el('p');add(box,text);
 return {box,update(value){const full=tidy(value).trim();let short=full;if(full.length>260){const cut=full.lastIndexOf(' ',257);short=full.slice(0,cut>180?cut:257)+'…'}text.textContent=short;box.hidden=!short}};
}
async function details(p,r){const i=r.item;let info=Object.assign({},i);const cover=el('div'),bar=el('div','actions'),spec=el('div','section'),epWrap=el('div'),related=el('div'),sourceKey=key(i);const synopsis=titleSynopsis();
 const revealKey='episode:spoilers:reveals:'+sourceKey,reveals=new Set(read(revealKey,[]));
 function forgetReveal(){if(ep&&reveals.delete(ep.id))write(revealKey,Array.from(reveals))}
 p.classList.add('titlePage');cover.classList.add('detailHero');bar.classList.add('detailActions');
 related.classList.add('titleRelated');
 const factsHost=el('div'),recommendationsHost=el('div');
 let factsKey,relatedKey;
 function paintSeriesFooter(){
  const facts=JSON.stringify(titleDetailRows(info));
  if(facts!==factsKey){
   const hadFocus=factsHost.contains(document.activeElement);
   clear(factsHost);titleDetailsPanel(factsHost,info);factsKey=facts;
   if(hadFocus)okFocus(factsHost.querySelector('[tabindex]'));
  }
  const choices=JSON.stringify([info.genres,info.moreLikeThis]);
  if(choices!==relatedKey){
   clear(recommendationsHost);relatedTitles(recommendationsHost,info);relatedKey=choices;
  }
 }
 add(related,factsHost,recommendationsHost);
 function paintHero(){
  hero(cover,info,i.type==='movie'?'Feature film':'TV series',true);
  const text=cover.querySelector('.heroText');
  titleRatings(text,info);add(text,synopsis.box);add(cover,bar);
  synopsis.update(info.description||info.overview);
 }
 add(p,cover,spec,epWrap,related);if(i.type==='series')paintSeriesFooter();paintHero();let videos=[],ep=null,ready=false,focusedPrimary=false,pendingAuto=!!r.autoplay&&!(i.upcomingRelease&&i.upcomingRelease.day>pacificDay());const selection=read('episode:'+sourceKey,{});function id(){return ep?ep.id:(info.playId||info.defaultVideoId||info.id)}function entry(){return sourceKey+(ep?'|'+ep.id:'')}
 function choose(e){ep=e;write('episode:'+sourceKey,{id:e.id,season:e.season});controls()}
 function controls(){const hadBarFocus=bar.contains(document.activeElement);const prevLabel=hadBarFocus?document.activeElement.textContent:'';clear(bar);let progress=read('progress:'+entry(),{});const upcoming=i.upcomingRelease&&i.upcomingRelease.day>pacificDay();if(ready&&(i.type==='movie'||ep)){if(!upcoming)add(bar,btn(progress.position&&!progress.finished?(ep&&typeof tvRemote!=='undefined'?'↩ Return':'▶  Resume'):'▶  Watch Now',()=>sources(false),'act primary'));add(bar,btn(upcoming?'Check availability':'Choose Source',()=>sources(true)));if(progress.position&&!upcoming)add(bar,btn('Start Over',()=>sources(false,0)))}
 personalActions(bar,info,controls);if(upcoming)add(bar,btn('Remind me',()=>reminderDialog({eventId:'coming:'+i.type+':'+i.id,item:info,day:i.upcomingRelease.day,releaseRegion:'US',regionVerified:true,kinds:[i.upcomingRelease.kind]})));add(bar,btn(favorite(i)?'♥  In Favorites':'♡  Favorite',()=>{toggleFav(i);controls()}));const watched=read('watched:'+entry(),false)||progress.finished;
 add(bar,btn(watched?'Mark unwatched':'Mark watched',()=>{forgetReveal();write('watched:'+entry(),!watched);call('traktRecord',{action:watched?'unwatched':'watched',item:Object.assign({},info,ep?{episodeSeason:ep.season,episodeNumber:ep.episode}:{})}).catch(()=>{});const k=entry(),item=Object.assign({},simple(info),progress,{entryKey:k,episodeLabel:ep?'S'+ep.season+' E'+ep.episode:'',finished:!watched,at:Date.now()});write('progress:'+k,item);write('progressIndex',[k,...read('progressIndex',[]).filter(x=>x!==k)]);controls();if(ep&&typeof tvRemote!=='undefined')episodes()}));
 if(/^maze:[0-9]+$/.test(info.id))add(bar,btn('Programming data · TVmaze',()=>call('external',{url:'https://www.tvmaze.com/shows/'+info.id.slice(5)})));
 if(info.type==='series'&&!ep){const site=url(info.officialSite)|| (info.originalNetwork===39?'https://www.espn.com/watch/':'');if(site)add(bar,btn('Official program page',()=>call('external',{url:site})))}
 const trailer=(info.trailers||[]).find(t=>/^youtube$/i.test(t.site||'YouTube')&&/^[\w-]{11}$/.test(t.key||t.id));if(trailer)add(bar,btn('Trailer',()=>call('external',{url:'https://www.youtube.com/watch?v='+(trailer.key||trailer.id)})));if(p.isConnected&&shade.hidden&&!navigationOpen()){const primaryBtn=bar.querySelector('.act.primary')||bar.querySelector('button');if(ready&&!focusedPrimary&&primaryBtn&&(!document.activeElement||document.activeElement===document.body||document.activeElement===by('menu')||cover.contains(document.activeElement))){focusedPrimary=true;okFocus(primaryBtn)}else if(hadBarFocus){const same=Array.from(bar.querySelectorAll('button')).find(b=>b.textContent===prevLabel);okFocus(same||primaryBtn)}}}
 function episodes(){
  clear(epWrap);
  if(!videos.length)return;
  const sec=section(epWrap,'Episodes');
  const seasons=Array.from(new Set(videos.map(e=>e.season))).sort((a,b)=>a-b);
  const pick=select(seasons.map(s=>[String(s),s===0?'Specials':s==null||s<0?'Unnumbered':'Season '+s]),
   (ep||{}).season,v=>{choose(videos.find(e=>String(e.season)===v));episodes()},'Season');
  const rows=el('div','episodes episodeRail'),protect=pref('episode:spoilers:enabled','on')!=='off';
  add(sec,pick,rows);
  for(const e of videos.filter(x=>x.season===(ep||videos[0]).season)){
   const ref=sourceKey+'|'+e.id,pr=read('progress:'+ref,{});
   const epPos=Math.max(0,Number(pr.position)||0),epPct=Math.min(100,Math.max(0,Number(pr.remotePercent||(i.episodeId===e.id?i.remotePercent:0))||0)),epWatched=!!(pr.finished||read('watched:'+ref,false));
   const status={position:epPos,percent:epPct,watched:epWatched,label:epWatched?'✓ Watched':epPos||epPct?'↩ Return':''};
   const row=el('div','actions episodeRow'),copy=el('div','episodeCopy');
   const playButton=btn('',()=>{
    choose(e);
    for(const button of rows.querySelectorAll('.itemline'))button.removeAttribute('aria-current');
    playButton.setAttribute('aria-current','true');
    sources(true);
   },'itemline');
   if(ep&&e.id===ep.id)playButton.setAttribute('aria-current','true');
   const num=e.episode!=null&&e.episode>=0?'E'+e.episode:'';
   const title=[num,tidy(e.title).trim()].filter(Boolean).join(' · ')||'Episode';
   const runtime=runtimeLabel(e.runtime)||runtimeLabel(pr.duration>0?Math.round(pr.duration/60000):'');
   const day=tidy(e.released).slice(0,10);
   const date=/^\d{4}-\d{2}-\d{2}$/.test(day)?dateLabel(day,{month:'short',day:'numeric',year:'numeric'}):day;
   const facts=[date,runtime,pr.duration&&pr.position?Math.round(Math.min(1,pr.position/pr.duration)*100)+'% watched':''].filter(Boolean).join(' · ');
   add(copy,el('b','',title),facts?el('small','',facts):null);
   const plot=tidy(e.overview).trim()||tidy(e.description).trim()||tidy(e.summary).trim();
   const summary=plot?el('p','episodeSummary',plot):null,photo=img(e.thumbnail);
   const frame=photo?add(el('span','episodeThumb'),photo):null;
   add(copy,summary,status.label?el('small','episodeStatus',status.label):null);
   add(row,add(playButton,frame,copy));
   if(protect&&!status.watched&&(summary||photo)){
    const toggle=btn('',()=>{
     if(reveals.has(e.id))reveals.delete(e.id);else reveals.add(e.id);
     write(revealKey,Array.from(reveals));mask();
    },'act spoilerToggle');
    function mask(){
     const hidden=!reveals.has(e.id);
     row.classList.toggle('spoilersHidden',hidden);
     for(const node of [summary,frame])if(node){if(hidden)node.setAttribute('aria-hidden','true');else node.removeAttribute('aria-hidden')}
     toggle.textContent=hidden?'Reveal Spoilers':'Hide Spoilers';
     toggle.setAttribute('aria-label',toggle.textContent+' · '+title);
     toggle.setAttribute('aria-pressed',String(!hidden));
    }
    mask();add(row,toggle);
   }
   add(rows,row);
  }
 }
 async function sources(manual,start){if(!ready||(i.type==='series'&&!ep))return;if(pref('parental','off')==='on'&&!r.unlocked){pinPrompt('Playback PIN',async code=>{if(!(await call('pinVerify',{pin:code})))throw Error('Incorrect PIN.');r.unlocked=true;sources(manual,start)});return}
 if(ep && typeof tvRemote!=='undefined' && start==null){
  const saved=episodeState(entry(),selectEpisode(i,videos)===ep?i:{});
  if(saved.position||saved.percent||saved.watched){
   resumePrompt(episodeLabel(ep),saved,offset=>sources(manual,offset));
   return;
  }
 }
 const streamId=id(),en=entry(),queue=episodeQueue(videos),selected=ep?queue.find(v=>v.id===ep.id):null,showItem=simple(info);if(!streamId)return;let all=[],gen=0,filterProvider='',filterQuality='',filterLang='',remember=pref('remember','on')==='on',closed=false,prefer=pref('preferredInstance','');let noteBox,filters,results,sourceRequest=null;
 function play(s){const ix=ep?videos.findIndex(v=>v.id===ep.id):-1;const item=Object.assign(simple(info),{entryKey:en});if(ep)Object.assign(item,{episodeId:ep.id,episodeDate:(ep.released||'').slice(0,10),episodeTitle:ep.title,episodeLabel:episodeLabel(ep),episodeSeason:ep.season,episodeNumber:ep.episode});if(ix>=0&&videos[ix+1]){const v=videos[ix+1];item.nextItem=Object.assign(simple(info),{episodeId:v.id,episodeDate:(v.released||'').slice(0,10),episodeTitle:v.title,episodeLabel:'Next · '+episodeLabel(v),episodeSeason:v.season,episodeNumber:v.episode})}if(start!=null&&start!==-1)delete item.remotePercent;
 else if(start===-1&&r.resumePercent&&(!ep||selectEpisode(i,videos)===ep))item.remotePercent=r.resumePercent;
 else if(ep&&typeof tvRemote!=='undefined'){
 if(start===-1)item.remotePercent=episodeState(en,selectEpisode(i,videos)===ep?i:{}).percent;
 else delete item.remotePercent;
 }if(remember&&manual)Owl.set('preferredInstance',s.instance);closeModal();return call('play',{token:s.token,episodes:queue,type:i.type,id:streamId,entry:en,item:JSON.stringify(item),start:start==null?(read('progress:'+en,{}).finished?0:read('progress:'+en,{}).position||0):Math.max(0,start),hasNext:ix>=0&&ix+1<videos.length,hasPrev:ix>0})}
 const successful=pref('successfulInstance','');const desc=s=>[s.name,s.description].filter(Boolean).join(' ');function quality(s){const q=desc(s).match(/(?:2160|1080|720|480|360)p|4k|uhd/i);return q?q[0].toLowerCase():''}
 function show(){clear(results);const yes=all.filter(s=>(!filterProvider||s.instance===filterProvider)&&(!filterQuality||quality(s)===filterQuality)&&(!filterLang||desc(s).toLowerCase().includes(filterLang.toLowerCase())));for(const s of yes){let b=btn('',()=>play(s),'itemline');const info=el('div');const name=tidy(s.name)||s.provider;add(info,el('b','',name),el('small','',[s.provider,s.kind||(s.external?'Open provider link':quality(s)),s.bytes?(s.bytes/1073741824).toFixed(2)+' GB':''].filter(Boolean).join(' · ')));if(s.description)add(info,el('p','',s.description.slice(0,240)));add(b,info);add(results,b)}}
 async function load(force=false){if(sourceRequest)sourceRequest.abort();sourceRequest=new AbortController();const n=++gen;all=[];clear(results);clear(filters);noteBox.textContent='Checking enabled playback sources…';
 let response;try{response=await call('matchedSources',{show:showItem,episode:selected,id:streamId,force},{signal:sourceRequest.signal})}catch(e){if(!closed&&n===gen)noteBox.textContent=e.message;return}
 if(closed||n!==gen)return;all=response.items||[];
 all.sort((a,b)=>Number(b.instance===prefer)-Number(a.instance===prefer)||Number(a.external)-Number(b.external)||Number(b.instance===successful)-Number(a.instance===successful)||res(b)-res(a));function res(s){const q=quality(s);return /4k|uhd/.test(q)?2160:parseInt(q)||0}
 const hasPlayable=all.some(s=>!s.external&&s.full!==false);
 const checked=response.diagnostics||[];
 const byProvider=new Map();for(const d of checked){const label=d.provider||'Provider',v=byProvider.get(label)||{returned:0,matched:0,needsResolution:0};v.returned+=Number(d.returned)||0;v.matched+=Number(d.matched)||0;v.needsResolution+=Number(d.needsResolution)||0;byProvider.set(label,v)}
 const details=!hasPlayable&&byProvider.size?Array.from(byProvider,([label,v])=>label+': '+v.returned+' returned, '+v.matched+' matched'+(v.needsResolution?', '+v.needsResolution+' require resolution':'')).slice(0,3).join(' · '):'';
 noteBox.textContent=(hasPlayable?'Playback source options':'No internal episode or movie source returned.')+(details?' · '+details:'')+((response.issues||[]).length?' · '+response.issues.join(' · '):'');
 if(!manual&&pref('sourceMode','auto')==='auto'){const playable=all.find(s=>!s.external&&s.full!==false);if(playable){play(playable);return}}
 if(selected&&showItem.originalNetwork===39){add(filters,btn('Official ESPN videos',async()=>{const published=await call('officialVideos',{show:showItem,episode:selected});if(closed||n!==gen)return;all=all.filter(s=>s.instance!=='youtube').concat(published);if(!published.length)noteBox.textContent='No matching official published videos.';show()}))}
 const providers=Array.from(new Map(all.map(s=>[s.instance,s.provider])).entries());const lang=formInput('Filter source language');lang.className='';lang.oninput=()=>{filterLang=lang.value;show()};
 add(filters,select([['','Every provider'],...providers],filterProvider,v=>{filterProvider=v;show()},'Provider'),select([['','Any quality'],...Array.from(new Set(all.map(quality).filter(Boolean)))],filterQuality,v=>{filterQuality=v;show()},'Quality'),lang);show()}
 openModal('Choose Source',d=>{add(d,el('p','',info.name+(ep?' · '+ep.title:'')));noteBox=el('p','muted');filters=el('div','filters');results=el('div');add(d,noteBox,filters,results);actions(d,btn('Refresh sources',()=>load(true)),btn('Close',closeModal));load().catch(e=>noteBox.textContent=e.message)},()=>{closed=true;if(sourceRequest)sourceRequest.abort()})
 }
 r.playerEvent=act=>{const saved=read('episode:'+sourceKey,{}),chosen=videos.find(v=>v.id===saved.id);if(chosen)ep=chosen;if(ep)episodes();if(act==='source'){sources(true);return}if(act==='next'||act==='previous'){let at=videos.findIndex(v=>ep&&v.id===ep.id)+(act==='next'?1:-1);if(videos[at]){choose(videos[at]);episodes();sources(false,typeof tvRemote==='undefined'?0:undefined)}return}controls()};
 controls();let playTriggered=false;let enriched=false;
 function finish(m,enrichment=false){if(!enrichment&&m.owner==="cinema"&&/^tt[0-9]+$/.test(m.id)&&!m.ratingLabel)m=Object.assign({},m,{baseImdb:m.imdbRating});info=Object.assign({},i,m);
 if(i.factualPreferTmdb&&i.tmdb&&(!m.tmdb||i.tmdb===m.tmdb)){
  for(const k of ['poster','background','tmdbScore','description'])if(i[k])info[k]=i[k];
  info.genres=Array.from(new Set([...(i.genres||[]),...(m.genres||[])]));
 }
 if(i.type==='series'){
  info.type='series';
  for(const field of ['genres','moreLikeThis']){
   if(!(Array.isArray(info[field])&&info[field].length))info[field]=Array.isArray(i[field])?i[field]:[];
  }
  paintSeriesFooter();
 }
 ready=true;videos=(m.videos||[]).filter(e=>e.id).sort((a,b)=>(a.season==null?-1:a.season)-(b.season==null?-1:b.season)||(a.episode==null?-1:a.episode)-(b.episode==null?-1:b.episode)||String(a.released||'').localeCompare(b.released||''));ep=(ep&&videos.find(e=>e.id===ep.id))||(requestedEpisode(i)?selectEpisode(i,videos):videos.find(e=>e.id===selection.id)||videos.find(e=>e.season>0)||videos[0])||null;paintHero();controls();episodes();clear(spec);if(!ep&&requestedEpisode(i)&&i.type==='series')add(spec,el('p','muted','The requested broadcast could not be matched. Select a published episode below.'));if(i.type!=='series')paintSeriesFooter();if(!enriched){enriched=true;call('enrich',{id:info.playId||info.id,type:i.type}).then(m=>{if(p.isConnected&&Object.keys(m).length){const merged=Object.assign({},m,info);Object.keys(m).forEach(k=>{if(!merged[k]||['offers','watchOffers','justwatchOffers','justwatchPath','awards','playId'].includes(k))merged[k]=m[k]});if(Array.isArray(m.videos)&&m.videos.length){
 if(!videos.length){merged.videos=m.videos}
 else{
  const byId=new Map(),byCoord=new Map();
  for(const v of m.videos){
   if(!v)continue;
   if(v.id)byId.set(v.id,v);
   if(v.season!=null&&v.episode!=null)byCoord.set(v.season+':'+v.episode,v);
  }
  const seenIds=new Set(),seenCoords=new Set();
  const combined=videos.map(v=>{
   if(v.id)seenIds.add(v.id);
   const coord=v.season!=null&&v.episode!=null?v.season+':'+v.episode:'';
   if(coord)seenCoords.add(coord);
   const other=byId.get(v.id)||(coord?byCoord.get(coord):null);
   if(!other)return v;
   const row=Object.assign({},v);
   for(const field of ['overview','thumbnail','runtime','released','title','imdbEpisode','tvdbEpisode','tmdbEpisode','mazeEpisode'])if(!tidy(row[field])&&other[field])row[field]=other[field];
   return row;
  });
  const seriesImdb=/^tt[0-9]+$/.test(info.playId||'')?info.playId:/^tt[0-9]+$/.test(info.imdbId||'')?info.imdbId:/^tt[0-9]+$/.test(info.id||'')?info.id:'';
  for(const v of m.videos){
   if(!v||!v.id)continue;
   const coord=v.season!=null&&v.episode!=null?v.season+':'+v.episode:'';
   if(seenIds.has(v.id)||(coord&&seenCoords.has(coord)))continue;
   const addRow=Object.assign({},v);
   if(seriesImdb&&v.season!=null&&v.episode!=null&&v.episode>0&&!/^tt[0-9]+:/.test(addRow.id))addRow.id=seriesImdb+':'+v.season+':'+v.episode;
   combined.push(addRow);
   seenIds.add(addRow.id);if(coord)seenCoords.add(coord);
  }
  merged.videos=combined;
 }
}finish(merged,true)}}).catch(()=>{})}if(pendingAuto&&p.isConnected&&!playTriggered&&(i.type!=='series'||ep)){playTriggered=true;sources(false,r.resumeStart)}}
 try{await cached('meta',{id:i.id,type:i.type,owner:i.owner||'cinema',playId:i.playId||i.imdbId||'',episodeSchema:2},finish)}catch(e){finish(i);empty(spec,e.message)}
}
