'use strict';
const calendarKinds=['All Releases','New Movies','New Series','TV shows only','New episodes','Season premiere','Season finale','Series premiere','Series finale','Full-season release','Digital release','Theatrical release','Streaming premiere'];
const weeks=['Sun','Mon','Tue','Wed','Thu','Fri','Sat'];
function dayDate(day){return new Date(day+'T12:00:00Z')}
function isoDay(d){return d.toISOString().slice(0,10)}
function addDays(day,n){const d=dayDate(day);d.setUTCDate(d.getUTCDate()+n);return isoDay(d)}
function adjacentMonth(day,n){const d=dayDate(day),requested=d.getUTCDate();d.setUTCDate(1);d.setUTCMonth(d.getUTCMonth()+n);const end=new Date(Date.UTC(d.getUTCFullYear(),d.getUTCMonth()+1,0)).getUTCDate();d.setUTCDate(Math.min(end,requested));return isoDay(d)}
function dateLabel(day,options){return dayDate(day).toLocaleDateString('en-US',Object.assign({timeZone:'UTC'},options||{weekday:'short',month:'short',day:'numeric'}))}
function rangeFor(period,day){
 const today=pacificDay(),weekday=(dayDate(today).getUTCDay()+6)%7;
 if(period==='Past week')return [addDays(today,-6),today];
 if(period==='Upcoming week')return [today,addDays(today,6)];if(period==='Today')return [today,today];if(period==='Tomorrow')return [addDays(today,1),addDays(today,1)];
 if(period==='This week'||period==='Next week'){const start=addDays(today,-weekday+(period==='Next week'?7:0));return [start,addDays(start,6)]}
 if(period==='This month'||period==='Next month'){const start=(period==='Next month'?adjacentMonth(today,1):today).slice(0,7)+'-01';return [start,addDays(adjacentMonth(start,1),-1)]}
 return [day,day];
}
function calendarEntertainment(v){
 const kind=String(v.showType||v.item&&v.item.showType||'').toLowerCase();
 const genres=(v.genres||v.item&&v.item.genres||[]).map(x=>String(x).toLowerCase());
 if(kind==='news'||genres.includes('news'))return false;
 // A weekly interview or entertainment special is not a daily talk broadcast.
 return !(kind==='talk show'&&new Set(v.scheduleDays||[]).size>=4);
}
function matchesRelease(v,state){
 const k=state.kind||'All Releases',item=v.item;
 if(!item||!v.day)return false;
 if(state.usOnly&&!(v.regionVerified===true&&v.releaseRegion==='US'))return false;
 if(!state.includeRoutine&&!calendarEntertainment(v))return false;
 if(state.coming&&(v.day<=pacificDay()||!((item.type==='movie'&&v.firstUsRelease===true&&(v.kinds||[]).some(k=>['Theatrical release','Digital release','Streaming premiere'].includes(k)))||(item.type==='series'&&(v.kinds||[]).includes('Series premiere')&&v.season===1))))return false;
 if(state.network&&state.network!==v.network||state.service&&state.service!==v.service||state.mine&&!followed().some(i=>sameTitle(i,item))||state.english&&!optEnglish(item))return false;
 if(k==='New Series')return item.type==='series'&&(v.kinds||[]).includes('Series premiere');
 if(k==='New Movies')return item.type==='movie';if(k==='TV shows only')return item.type==='series';
 return k==='All Releases'||(v.kinds||[]).includes(k==='New episodes'?'Episode':k);
}
function calendarAliases(item){
 if(typeof titleRefs==='function')return titleRefs(item);
 return Array.from(new Set([item.id,item.playId,item.providerId,item.imdb,item.tmdb?'tmdb:'+item.tmdb:'',item.tvdb?'tvdb:'+item.tvdb:''].filter(Boolean).map(id=>item.type+'|'+id)));
}
function mergeCalendarReleases(values){
 const out=[],byIdentity=new Map(),seen=new Map();
 for(const source of values){
  if(!source||!source.item||!source.day||!source.eventId)continue;
  const kinds=source.kinds||[],aliases=calendarAliases(source.item),candidates=new Set();
  for(const id of aliases)for(const old of byIdentity.get(source.day+'|'+id)||[])candidates.add(old);
  const duplicate=seen.get(source.eventId)||Array.from(candidates).find(old=>{
   if(old.channel&&source.channel&&old.channel!==source.channel)return false;
   if(old.service&&source.service&&old.service!==source.service)return false;
   if(source.number>0||old.number>0)return old.season===source.season&&old.number===source.number&&(!old.at||!source.at||old.at===source.at);
   return old.season===source.season&&kinds.length>0&&kinds.length===old.kinds.length&&kinds.every(k=>old.kinds.includes(k));
  });
  if(duplicate){
   duplicate.kinds=Array.from(new Set(duplicate.kinds.concat(kinds)));
   for(const field of ['picture','at','title','channel','service','network','showType','scheduleDays'])if(!duplicate[field]&&source[field])duplicate[field]=source[field];
   if(source.regionVerified&&source.releaseRegion==='US'){duplicate.regionVerified=true;duplicate.releaseRegion='US'}
   for(const id of aliases){const key=source.day+'|'+id,group=byIdentity.get(key)||[];if(!group.includes(duplicate))group.push(duplicate);byIdentity.set(key,group)}
   seen.set(source.eventId,duplicate);continue;
  }
  const value=Object.assign({},source,{kinds:kinds.slice()});out.push(value);seen.set(value.eventId,value);
  for(const id of aliases){const key=value.day+'|'+id,group=byIdentity.get(key)||[];group.push(value);byIdentity.set(key,group)}
 }
 return out.sort((a,b)=>a.day.localeCompare(b.day)||(a.at||Infinity)-(b.at||Infinity)||a.item.name.localeCompare(b.item.name));
}
function eventTime(v){return v.at?new Date(v.at).toLocaleTimeString('en-US',{timeZone:'America/Los_Angeles',hour:'numeric',minute:'2-digit',timeZoneName:'short'}):'Time TBA'}
function calendarIcon(symbol,label,action){
 const paths={'‹':'m14 6-6 6 6 6','›':'m10 6 6 6-6 6','▦':'M7 3v4m10-4v4M4 10h16M5 5h14a1 1 0 0 1 1 1v14H4V6a1 1 0 0 1 1-1Z','☷':'M4 6h16M7 12h10m-7 6h4','♧':'M5 17h14l-2-3V9a5 5 0 0 0-10 0v5Zm5 3h4','↻':'M19 8a8 8 0 1 0 1 8M19 3v5h-5','⋯':'M5 12h.01M12 12h.01M19 12h.01'};
 const b=btn('',action,'calendarIcon');b.title=label;b.setAttribute('aria-label',label);
 const icon=document.createElementNS('http://www.w3.org/2000/svg','svg'),path=document.createElementNS('http://www.w3.org/2000/svg','path');icon.setAttribute('viewBox','0 0 24 24');icon.setAttribute('aria-hidden','true');icon.setAttribute('fill','none');icon.setAttribute('stroke','currentColor');icon.setAttribute('stroke-width',symbol==='⋯'?'3':'1.7');icon.setAttribute('stroke-linecap','round');icon.setAttribute('stroke-linejoin','round');path.setAttribute('d',paths[symbol]||paths['⋯']);icon.appendChild(path);b.appendChild(icon);return b;
}
function releaseActions(v,parent){
 const item=releaseItem(v);openModal(item.name,d=>{
  add(d,el('p','muted',[dateLabel(v.day),eventTime(v)].join(' · ')));
  const list=btn(member('watchlist',item)?'✓ My List':'+ My List',()=>{flip('watchlist',item);list.textContent=member('watchlist',item)?'✓ My List':'+ My List'});
  actions(d,btn('Details',()=>{closeModal();openPage('Details',{item,parent})}),list);
  if(item.type==='series'){const follow=btn(member('following',item)?'Following':'Follow series',()=>{flip('following',item);follow.textContent=member('following',item)?'Following':'Follow series'});add(d,follow)}
  if(v.day>=pacificDay())add(d,btn('Remind me',()=>reminderDialog(v)));
  const upcoming=v.day>pacificDay()||Number(v.at)>Date.now();
  if(!upcoming&&item.type==='series'&&!requestedEpisode(item))add(d,btn('View episodes',()=>{closeModal();openPage('Details',{item,parent})}));
  if(!upcoming&&(item.type==='movie'||requestedEpisode(item))){const check=btn('Check playback',async()=>{check.disabled=true;let found=false;try{found=await releasePlayable(v)}finally{check.disabled=false}if(!check.isConnected)return;check.textContent=found?'Watch Now':'No playable source found';if(found)check.onclick=()=>{closeModal();openPage('Details',{item,parent,autoplay:true})}});add(d,check)}
  if(v.origin&&url(v.origin))add(d,btn('Release source',()=>call('external',{url:v.origin})));
  actions(d,btn('Close',closeModal));
 });
}
function datedCard(v,parent){
 let event=v,item=releaseItem(v);
 const holder=el('article','releaseListing'),b=btn('',()=>openPage('Details',{item,parent}),'releaseListingOpen');
 const art=el('div','releaseThumb'),text=el('div','releaseCopy'),kind=el('small','releaseKind'),name=el('b','releaseName'),episode=el('span','releaseEpisode'),when=el('small','releaseWhen');
 add(text,kind,name,episode,when);add(b,art,text);
 const more=calendarIcon('⋯','Options for '+item.name,()=>releaseActions(event,parent));add(holder,b,more);
 let imageUrl='';holder.update=function(value){
  event=value;item=releaseItem(value);holder.dataset.eventId=value.eventId;b.setAttribute('aria-label',item.name+' · '+dateLabel(value.day));more.setAttribute('aria-label','Options for '+item.name);
  const source=value.picture||item.poster||'';
  if(source!==imageUrl){imageUrl=source;clear(art);const pic=img(source,item.name,'releaseThumbnail');if(pic){pic.decoding='async';add(art,pic)}art.classList.toggle('portrait',!value.picture);}
  name.textContent=item.name;kind.dataset.type=item.type;kind.textContent=(value.kinds||[]).filter(k=>k!=='Episode').join(' · ')||(item.type==='movie'?'Movie':'Episode');
  episode.textContent=[value.season?'S'+value.season:'',value.number>0?'E'+value.number:'',value.title||''].filter(Boolean).join(' · ');episode.hidden=!episode.textContent;
  const service=lineup.find(s=>s.id===value.service)||networks.find(n=>n.id===value.network);
  when.textContent=[dateLabel(value.day),eventTime(value),value.channel||service&&service.label].filter(Boolean).join(' · ');
 };holder.update(v);return holder;
}
function reminderDialog(v){openModal('Release reminder',async d=>{
 add(d,el('p','',v.item.name+' · '+dateLabel(v.day)),el('p','muted',v.at?'Uses the verified release time in Pacific Time.':'Date-only releases use 9 a.m. Pacific. Android may deliver later.'));
 const stored=(await call('releaseReminders')).find(x=>x.event.eventId===v.eventId);if(!d.isConnected||shade.hidden)return;
 const field=select([['0','On release day'],['1','One day before'],['7','One week before']],stored?stored.lead:0,()=>{},'Reminder timing');add(d,field);
 actions(d,btn('Save reminder',async()=>{const status=await call('reminderSave',{event:v,lead:Number(field.value)});closeModal();note(status)}),stored?btn('Cancel reminder',async()=>{await call('reminderRemove',{id:v.eventId});closeModal();note('Reminder canceled')}):null,btn('Close',closeModal));
 })}
async function manageReminders(){const list=await call('releaseReminders');openModal('Release reminders',d=>{
 if(!list.length)empty(d,'Choose Remind me on an upcoming release.');for(const row of list.sort((a,b)=>a.due-b.due)){
 const v=row.event;const line=el('div','settingLine');add(line,el('span','',v.item.name+' · '+dateLabel(v.day)+(row.sent?' · Delivered':'')),btn('Edit',()=>reminderDialog(v)),btn('Cancel',async()=>{await call('reminderRemove',{id:v.eventId});manageReminders()}));add(d,line)}actions(d,btn('Close',closeModal))})}
function sourceFor(source,state){
 if(state.network)return source==='maze';
 if(state.service&&!['maze','watchmode'].includes(source))return false;
 const movie=source==='cinema'||source==='theatrical'||source==='digital'||source.endsWith('-movies')||source.startsWith('addon-movie:');
 const series=source==='maze'||source.endsWith('-series')||source==='trakt-episodes'||source.startsWith('addon-series:');
 if(state.kind==='New Movies')return !series;
 if(state.kind==='TV shows only'||state.kind==='New Series')return !movie;
 if(state.kind==='Theatrical release')return source==='theatrical'||source==='watchmode';
 if(state.kind==='Digital release')return source==='digital';
 if(state.kind==='Streaming premiere')return source==='watchmode'||source==='maze';
 if(['Season premiere','Season finale','Series finale','New episodes','Full-season release'].includes(state.kind))
  return ['maze','watchmode','trakt-episodes'].includes(source);
 if(state.kind==='Series premiere')return !movie;
 return true;
}
async function releaseCalendar(p,r){
 const state={coming:!!r.coming,usOnly:true,day:r.day||pacificDay(),range:r.range||'Selected date',view:'Agenda',service:r.serviceId||'',network:r.networkId||'',mine:!!r.mine,includeRoutine:false,english:pref('english','off')==='on',kind:r.kind==='All releases'||!r.kind?'All Releases':r.kind};
 p.classList.add('premiumCalendar','compactCalendar');
 const header=heading(p,'Release Calendar','Pacific Time','On Demand');header.removeAttribute('tabindex');
 const control=el('div','calendarDashboard'),top=el('div','calendarToolbar'),monthLabel=el('b','calendarMonthLabel'),week=el('div','calendarWeek'),board=el('div','calendarBoard'),status=el('p','calendarStatus'),agenda=el('div','calendarAgenda'),foot=el('div','calendarFoot');
 add(p,control,board,status,agenda,foot);add(control,top,week);board.hidden=true;status.setAttribute('aria-live','polite');
 let enabled=[],sourcesReady=false,sourcesLoading=false,serial=0,controller=new AbortController(),running=false,disposed=false,suspended=false,backgrounded=false,paintTimer=0,painted=[],pending=[],queue=[],morePages=[],forceRefresh=false,lastDay=pacificDay(),boardMonth='';
 const rows=new Map(),complete=new Map(),errors=new Set(),queued=new Set(),groups=new Map(),cards=new Map(),visibleByDay=new Map();
 const alive=()=>!disposed&&!suspended&&!backgrounded&&p.isConnected&&!document.hidden;
 const span=()=>rangeFor(state.range,state.day);
 const idOf=a=>[a.day,a.source,a.page,a.network||'',a.boundaries||false,a.catalog||0,a.offset||0,a.last||''].join('|');
 const sourceAllowed=s=>sourceFor(s,state)&&(!state.usOnly||['maze','theatrical','digital','watchmode'].includes(s));
 let observer=null;
 function addJob(a,pages=false){const id=idOf(a);if(queued.has(id)||!forceRefresh&&complete.get(id)===pacificDay())return;queued.add(id);(pages?morePages:queue).push(a)}
 function restoreControl(label){const target=Array.from(control.querySelectorAll('button')).find(b=>b.getAttribute('aria-label')===label);okFocus(target)}
 function changeDay(day,range='Selected date'){state.day=day;state.range=range;reload();}
 const monthButton=calendarIcon('▦','Choose month or date',()=>{state.view=board.hidden?'Month':'Agenda';drawBoard();monthButton.setAttribute('aria-expanded',String(!board.hidden));if(!board.hidden)okFocus(board.querySelector('[data-day="'+state.day+'"]')||board.querySelector('button'));});
 monthButton.setAttribute('aria-expanded','false');
 add(top,monthLabel,calendarIcon('‹','Previous week',()=>{changeDay(addDays(state.day,-7));restoreControl('Previous week')}),btn('Today',()=>changeDay(pacificDay(),'Today'),'calendarToday'),calendarIcon('›','Next week',()=>{changeDay(addDays(state.day,7));restoreControl('Next week')}),monthButton,calendarIcon('☷','Calendar filters',filters),calendarIcon('♧','Release reminders',manageReminders),calendarIcon('↻','Refresh release calendar',()=>reload(true)));
 function controls(){
  monthLabel.textContent=dateLabel(state.day,{month:'long',year:'numeric'});
  const focused=week.contains(document.activeElement)?document.activeElement.dataset.day:null;
  const start=addDays(state.day,-dayDate(state.day).getUTCDay());
  for(let n=0;n<7;n++){
   const day=addDays(start,n);let b=week.children[n];
   if(!b){b=btn('',()=>changeDay(b.dataset.day),'calendarDay');add(b,el('span'),el('b'));add(week,b)}
   b.dataset.day=day;b.children[0].textContent=dateLabel(day,{weekday:'short'});b.children[1].textContent=String(+day.slice(-2));b.setAttribute('aria-label',dateLabel(day,{weekday:'long',month:'long',day:'numeric'}));b.setAttribute('aria-pressed',String(day===state.day));
  }
  if(focused)okFocus(week.querySelector('[data-day="'+focused+'"]'));
 }
 function filters(){openModal('Calendar filters',d=>{
  const draft=Object.assign({},state),fields=el('div','calendarFilterPanel');add(d,fields);
  const field=(label,values,key,toValue=v=>v)=>{const line=el('label','calendarFilterField');add(line,el('span','',label),select(values,key==='usOnly'?(state.usOnly?'us':'all'):key==='includeRoutine'?(state.includeRoutine?'all':'entertainment'):key==='mine'?(state.mine?'my':'all'):key==='english'?(state.english?'en':'all'):state[key],v=>{draft[key]=toValue(v)},label));add(fields,line)};
  field('Region',[['us','U.S. releases'],['all','All regions']],'usOnly',v=>v==='us');
  field('Programming',[['entertainment','Entertainment'],['all','Include news and daily talk']],'includeRoutine',v=>v==='all');
  field('Release type',calendarKinds,'kind');field('View',['Agenda','Month'],'view');
  field('Date range',['Selected date','Past week','Upcoming week','Today','Tomorrow','This week','Next week','This month','Next month'],'range');
  field('Streaming service',[['','All services'],...lineup.map(s=>[s.id,s.label])],'service');
  field('TV network',[['','All networks'],...networks.map(n=>[n.id,n.label])],'network');
  field('My shows',[['all','All shows'],['my','My shows only']],'mine',v=>v==='my');
  field('Language',[['all','All languages'],['en','English only']],'english',v=>v==='en');
  actions(d,btn('Apply',()=>{if(draft.service!==state.service&&draft.service)draft.network='';else if(draft.network!==state.network&&draft.network)draft.service='';Object.assign(state,draft);closeModal();reload()}),btn('Cancel',closeModal));
 });}
 function drawBoard(){
  board.hidden=state.view!=='Month';monthButton.setAttribute('aria-expanded',String(!board.hidden));if(board.hidden)return;
  const month=state.day.slice(0,7);
  if(boardMonth!==month){
   boardMonth=month;clear(board);const tools=el('div','calendarMonthTools');add(tools,calendarIcon('‹','Previous month',()=>{changeDay(adjacentMonth(state.day,-1));okFocus(board.querySelector('[aria-label="Previous month"]'))}),el('b','',dateLabel(state.day,{month:'long',year:'numeric'})),calendarIcon('›','Next month',()=>{changeDay(adjacentMonth(state.day,1));okFocus(board.querySelector('[aria-label="Next month"]'))}));add(board,tools);
   const grid=el('div','monthGrid');add(board,grid);weeks.forEach(day=>add(grid,el('span','weekLabel',day)));
   const first=month+'-01',last=addDays(adjacentMonth(first,1),-1);for(let i=0;i<dayDate(first).getUTCDay();i++)add(grid,el('span','monthSpacer'));
   for(let day=first;day<=last;day=addDays(day,1)){const value=day,b=btn(String(+day.slice(-2)),()=>{state.view='Agenda';changeDay(value);okFocus(week.querySelector('[data-day="'+value+'"]'))},'monthDay');b.dataset.day=day;b.setAttribute('aria-label',dateLabel(day));add(grid,b)}
  }
  const days=new Set(painted.map(v=>v.day));for(const b of board.querySelectorAll('.monthDay')){b.setAttribute('aria-pressed',String(b.dataset.day===state.day));b.classList.toggle('hasReleases',days.has(b.dataset.day));b.classList.toggle('today',b.dataset.day===pacificDay())}
 }
 function scheduleDisplay(){if(paintTimer||!alive())return;paintTimer=requestAnimationFrame(()=>{paintTimer=0;if(alive())display()})}
 function display(){
  const [start,end]=span(),values=[];for(const entry of rows.values())if(entry.args.day>=start&&entry.args.day<=end&&sourceAllowed(entry.args.source))values.push(...entry.items);
  painted=mergeCalendarReleases(values).filter(v=>matchesRelease(v,state));
  const active=document.activeElement,focused=active&&active.closest('.releaseListing'),activeId=focused&&focused.dataset.eventId,activeOption=focused&&active===focused.lastElementChild,scroll=main.scrollTop;
  const days=new Map();for(const v of painted){if(!days.has(v.day))days.set(v.day,[]);days.get(v.day).push(v)}
  for(const [day,g]of groups)if(!days.has(day)){g.node.remove();groups.delete(day)}
  const used=new Set();let after=null;
  for(const [day,events]of days){
   let g=groups.get(day);if(!g){const node=el('section','calendarDayGroup'),title=el('h2','',dateLabel(day,{weekday:'long',month:'long',day:'numeric'})),list=el('div','releaseList');add(node,title,list);g={node,list,more:null};groups.set(day,g)}
   if(g.node.previousElementSibling!==after||g.node.parentNode!==agenda)agenda.insertBefore(g.node,after?after.nextElementSibling:agenda.firstElementChild);after=g.node;
   let limit=visibleByDay.get(day)||16;const activeIndex=activeId?events.findIndex(v=>v.eventId===activeId):-1;if(activeIndex>=limit){limit=activeIndex+1;visibleByDay.set(day,limit)}let previous=null;
   for(const event of events.slice(0,limit)){
    used.add(event.eventId);let card=cards.get(event.eventId);if(!card){card=datedCard(event,'Release Calendar');cards.set(event.eventId,card)}else card.update(event);
    if(card.previousElementSibling!==previous||card.parentNode!==g.list)g.list.insertBefore(card,previous?previous.nextElementSibling:g.list.firstElementChild);previous=card;
   }
   if(g.more){observer&&observer.unobserve(g.more);g.more.remove();g.more=null}
   if(events.length>limit){g.more=el('span','calendarContinuation');g.more.setAttribute('aria-hidden','true');g.more._load=()=>{visibleByDay.set(day,limit+16);display();observe()};add(g.list,g.more)}
  }
  for(const [id,card]of cards)if(!used.has(id)){card.remove();cards.delete(id)}
  drawBoard();status.textContent=painted.length?painted.length+' releases'+(running?' · Updating':''):running?'Checking release schedules…':errors.size?'Release sources are temporarily unavailable. Try refresh.':state.mine?'No matching dates for your followed shows.':'No matching releases for these dates and filters.';
  if(errors.size&&painted.length)status.textContent+=' · Some sources unavailable';
  if(!enabled.length)status.textContent='No release providers are enabled. Enable a metadata provider in Settings.';
  if(activeId){const card=cards.get(activeId);if(card&&active!==document.activeElement)okFocus(activeOption?card.lastElementChild:card.firstElementChild);main.scrollTop=scroll}
  updateFoot();observe();
 }
 function updateFoot(){
  const marker=foot.querySelector('.calendarContinuation');if(marker){observer&&observer.unobserve(marker);marker.remove()}
  if(queue.length||morePages.length){const next=el('span','calendarContinuation');next.setAttribute('aria-hidden','true');next._load=()=>load();add(foot,next)}
 }
 function observe(){if(!observer||!alive())return;for(const marker of p.querySelectorAll('.calendarContinuation'))observer.observe(marker)}
 if(window.IntersectionObserver)observer=new IntersectionObserver(entries=>{for(const entry of entries)if(entry.isIntersecting&&alive()){observer.unobserve(entry.target);if(entry.target._load)entry.target._load()}},{root:main,rootMargin:'240px'});
 function nearby(){if(!alive()||running||!shade.hidden)return;const rect=main.getBoundingClientRect();for(const marker of p.querySelectorAll('.calendarContinuation'))if(marker.getBoundingClientRect().top<rect.bottom+240){marker._load&&marker._load();break}}
 async function load(){
  if(running||!alive())return;if(!queue.length&&!morePages.length){display();return}
  running=true;const generation=serial,signal=controller.signal,current=()=>generation===serial&&alive()&&!signal.aborted;
  const batch=queue.splice(0,3);if(batch.length<3)batch.push(...morePages.splice(0,3-batch.length));pending=batch.slice();scheduleDisplay();
  await Promise.all(batch.map(async args=>{
   const id=idOf(args);try{
    const saved=await call('calendarRead',args,{signal});if(!current())return;
    if(saved.items&&!rows.has(id)){rows.set(id,{args,items:saved.items});scheduleDisplay()}
    const value=saved.fresh&&!forceRefresh?saved:await call('calendarPage',Object.assign({},args,{force:forceRefresh}),{signal});if(!current())return;
    const old=rows.get(id);rows.set(id,{args,items:value.partial&&old?mergeCalendarReleases(old.items.concat(value.items||[])):value.items||[]});
    if(value.partial)errors.add(id);else{errors.delete(id);complete.set(id,pacificDay())}
    if(value.more&&value.next>args.page&&(!value.fingerprint||value.fingerprint!==args.last)){const next=Object.assign({},args,{page:value.next,last:value.fingerprint||'',catalog:value.catalog||0,offset:value.offset||0});rows.get(id).next=next;addJob(next,true);}
    pending=pending.filter(a=>a!==args);scheduleDisplay();
   }catch(error){if(current()&&error.name!=='AbortError'){errors.add(id);pending=pending.filter(a=>a!==args)}}
  }));
  if(generation!==serial)return;running=false;if(!alive())return;display();requestAnimationFrame(nearby);
 }
 function stop(){sourcesLoading=false;controller.abort();controller=new AbortController();serial++;if(paintTimer)cancelAnimationFrame(paintTimer);paintTimer=0;for(const a of pending)queue.unshift(a);pending=[];running=false;observer&&observer.disconnect()}
 function reload(force=false){
  if(!sourcesReady){ensureSources();return}
  stop();forceRefresh=force;errors.clear();queue=[];morePages=[];queued.clear();controls();drawBoard();
  const [start,end]=span(),sources=enabled.filter(sourceAllowed);for(let day=start;day<=end;day=addDays(day,1))for(const source of sources){
   const a={day,source,page:1,network:state.network||'',boundaries:['Season finale','Series finale','Full-season release'].includes(state.kind)};
   if(force||complete.get(idOf(a))!==pacificDay())addJob(a);
  }
  // A cached page's continuation is retained on filter/date changes, without re-fetching its first page.
  for(const entry of rows.values())if(entry.args.day>=start&&entry.args.day<=end&&sourceAllowed(entry.args.source)&&entry.next)addJob(entry.next,true);
  if(state.mine){const generation=serial;episodesFor(followed(),()=>generation===serial&&alive()).then(items=>{
   if(generation!==serial||!alive())return;const local=items.filter(i=>i.date>=start&&i.date<=end).map(i=>{
    const flags=['Episode'];if(i.episodeNumber===1&&i.episodeSeason>0){flags.push('Season premiere');if(i.episodeSeason===1)flags.push('Series premiere')}if(i.finale)flags.push('Season finale');
    return{eventId:'personal:'+key(i)+':'+i.episodeSeason+':'+i.episodeNumber,item:i,day:i.date,season:i.episodeSeason,number:i.episodeNumber,title:i.episodeLabel,kinds:flags,source:'Followed series · metadata air date',regionVerified:i.regionVerified===true,releaseRegion:i.releaseRegion||''};
   });rows.set('personal',{args:{day:start,source:'maze'},items:local});display();
  }).catch(()=>{})}
  display();load().catch(error=>{status.textContent=error.message});
 }
 const resume=()=>{if(!alive())return;if(!sourcesReady){ensureSources();return}if(lastDay!==pacificDay()){lastDay=pacificDay();if(state.range==='Today')state.day=lastDay;reload()}else{observe();load();nearby()}};
 const visibility=()=>{if(document.hidden)stop();else resume()};
 const foreground=()=>{backgrounded=false;resume()},background=()=>{backgrounded=true;stop()};
 document.addEventListener('visibilitychange',visibility);window.addEventListener('niteowl:foreground',foreground);window.addEventListener('niteowl:background',background);
 main.addEventListener('scroll',nearby,{passive:true});
 r.onLeave=()=>{suspended=true;stop();sourcesLoading=false};r.onReturn=()=>{suspended=false;resume()};
 r.dispose=()=>{disposed=true;stop();document.removeEventListener('visibilitychange',visibility);window.removeEventListener('niteowl:foreground',foreground);window.removeEventListener('niteowl:background',background);main.removeEventListener('scroll',nearby);rows.clear();cards.clear();groups.clear()};
 async function ensureSources(){if(sourcesLoading||!alive())return;sourcesLoading=true;const generation=serial;try{const result=await call('calendarSources',{}, {signal:controller.signal});if(generation!==serial||!alive())return;enabled=result;sourcesReady=true;reload()}catch(error){if(error.name!=='AbortError'&&alive())status.textContent='Release sources are unavailable. '+error.message}finally{sourcesLoading=false}}
 controls();drawBoard();status.textContent='Checking saved schedules…';ensureSources();
}
function hubSchedule(p,s){
 const holder=section(p,'Release calendar',s.label);const action=(label,kind)=>btn(label,()=>openPage('Release Calendar',{parent:'Streaming Services',serviceId:s.id,kind,range:'Upcoming week'}));
 if(typeof tvRemote!=='undefined'){
  actions(holder,action('New episodes','New episodes'),action('Season premieres','Season premiere'));
  return;
 }
 actions(holder,action('Upcoming releases','All Releases'),action('New episodes','New episodes'),action('Season premieres','Season premiere'));
 later(holder,async()=>{const sources=(await call('calendarSources')).filter(src=>['maze','watchmode'].includes(src));const events=[];
  for(let n=0;n<3&&holder.isConnected;n++){const day=addDays(pacificDay(),n);for(const source of sources){if(!holder.isConnected)return;try{const a={source,day,page:1},cache=await call('calendarRead',a),v=cache.fresh?cache:await call('calendarPage',a);events.push(...(v.items||[]).filter(v=>v.service===s.id))}catch(e){}}}
  if(!holder.isConnected)return;const all=Array.from(new Map(events.map(v=>[v.eventId,v])).values());
  for(const [name,kind] of [['Upcoming releases',null],['New episodes','Episode'],['Season premieres','Season premiere']]){const hits=all.filter(v=>!kind||v.kinds.includes(kind));if(hits.length){const row=section(holder,name);const strip=el('div','strip');add(row,strip);for(const v of hits){const b=card(v.item);add(b,el('small','',dateLabel(v.day)));add(strip,b)}}}
  if(!all.length)empty(holder,'No verified releases in the next three calendar days. Browse the calendar for other dates.');
 });
}
