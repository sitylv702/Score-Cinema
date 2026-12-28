'use strict';

// Personal Trakt dates stay separate from the public Release Calendar.
function traktCalendarDay(value){
 if(typeof value!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(value))return false;
 const date=new Date(value+'T12:00:00Z');
 return Number.isFinite(date.getTime())&&date.toISOString().slice(0,10)===value;
}
function traktCalendarWindow(period,day=pacificDay(),days=1){
 const today=pacificDay();
 if(period==='Today')return {day:today,days:1};
 if(period==='Upcoming')return {day:addDays(today,1),days:7};
 if(period==='Previous')return {day:addDays(today,-7),days:7};
 return {day:traktCalendarDay(day)?day:today,days:days===7?7:1};
}
function traktCalendarEvents(values,window,previous=false){
 const end=addDays(window.day,window.days),rows=new Map();
 for(const row of values||[]){
  if(!row||typeof row.eventId!=='string'||!row.eventId||!row.item||row.item.type!=='series'
    ||!row.item.name||!traktCalendarDay(row.day)||row.day<window.day||row.day>=end)continue;
  rows.set(row.eventId,row);
 }
 return Array.from(rows.values()).sort((a,b)=>(previous?-1:1)*a.day.localeCompare(b.day)
  ||(Number(a.at)||Infinity)-(Number(b.at)||Infinity)||String(a.item.name).localeCompare(String(b.item.name)));
}
function traktCalendarItem(event){
 const item=Object.assign({},event.item);
 if(Number.isInteger(event.season)&&event.season>=0)item.episodeSeason=event.season;
 if(Number.isInteger(event.number)&&event.number>0)item.episodeNumber=event.number;
 if(!item.episodeLabel)item.episodeLabel=[item.episodeSeason!=null?'S'+item.episodeSeason:'',
  item.episodeNumber?'E'+item.episodeNumber:'',event.title||''].filter(Boolean).join(' · ');
 return item;
}
function traktCalendar(p,r){
 p.classList.add('traktCalendar');
 const header=el('div','traktCalendarHeading'),title=el('h1','','Trakt Calendar'),subtitle=el('p','muted','Your shows · Pacific Time');
 add(header,title,subtitle);add(p,header);
 const periods=el('div','filters traktCalendarTabs'),tools=el('div','filters traktCalendarToolbar');
 periods.setAttribute('role','group');periods.setAttribute('aria-label','Trakt calendar period');
 const notice=el('p','traktCalendarStatus'),range=el('h2','traktCalendarRange'),list=el('div','traktCalendarList'),message=el('p','empty');
 notice.setAttribute('role','status');notice.setAttribute('aria-live','polite');
 list.setAttribute('aria-label','Your Trakt episodes');
 add(p,periods,tools,notice,range,list,message);
 let period='Today',selection=traktCalendarWindow(period),snapshot=null,revision=0,controller=null;
 let disposed=false,suspended=false,backgrounded=document.hidden,busy=false,errorText='';
 const entries=new Map(),dayLabels=new Map(),tabs=new Map();
 const alive=stamp=>!disposed&&!suspended&&!backgrounded&&!document.hidden&&p.isConnected&&stamp===revision;
 const date=formInput('Trakt calendar date',selection.day,'date');date.classList.add('traktCalendarDate');
 date.onchange=()=>{if(traktCalendarDay(date.value))choose('Selected',date.value,1);else date.value=selection.day};
 const previous=btn('‹',()=>choose('Selected',addDays(selection.day,-selection.days),selection.days));
 previous.setAttribute('aria-label','Previous calendar period');
 const next=btn('›',()=>choose('Selected',addDays(selection.day,selection.days),selection.days));
 next.setAttribute('aria-label','Next calendar period');
 const today=btn('Today',()=>choose('Today'));today.setAttribute('aria-label','Go to today');
 const refresh=btn('Refresh',()=>{if(!busy)load(true)});refresh.setAttribute('aria-label','Refresh Trakt calendar');
 const account=btn('Trakt account',()=>{
  // Account management can replace the identity while this page is on the stack.
  snapshot=null;paint();
  openPage(Owl.tv()?'Trakt account':'Trakt',{parent:'Trakt'});
 });
 for(const name of ['Today','Upcoming','Previous']){
  const button=btn(name,()=>choose(name));button.dataset.period=name;
  button.setAttribute('aria-label','Show '+name.toLowerCase()+' in Trakt calendar');
  tabs.set(name,button);add(periods,button);
 }
 add(tools,previous,date,next,today,refresh,account);
 function setBusy(value){
  busy=value;refresh.setAttribute('aria-busy',String(value));refresh.setAttribute('aria-disabled',String(value));
 }
 function stop(){revision++;if(controller)controller.abort();controller=null;setBusy(false)}
 function choose(name,day,days){
  stop();period=name;selection=traktCalendarWindow(name,day,days);snapshot=null;errorText='';paint();load();
 }
 function rowNode(event){
  const node=btn('',()=>openPage('Details',{item:traktCalendarItem(node.event),parent:'Trakt'}),'traktCalendarEntry');
  const art=el('span','traktCalendarArt'),copy=el('span','traktCalendarCopy'),name=el('b','traktCalendarName');
  const episode=el('span','traktCalendarEpisode'),when=el('small','traktCalendarWhen'),watched=el('small','traktCalendarWatched');
  add(copy,name,episode,when,watched);add(node,art,copy);
  let artwork='';
  node.update=value=>{
   node.event=value;node.dataset.eventId=value.eventId;
   const item=traktCalendarItem(value),state=['watched','unwatched'].includes(value.watchedState)?value.watchedState:'unknown';
   const label=state==='watched'?'Watched':state==='unwatched'?'Unwatched':'Watch status unavailable';
   name.textContent=item.name;episode.textContent=item.episodeLabel||value.title||'Episode';
   when.textContent=[eventTime(value),value.channel||''].filter(Boolean).join(' · ');
   watched.textContent=label;watched.dataset.state=state;
   node.setAttribute('aria-label',[item.name,episode.textContent,dateLabel(value.day),when.textContent,label].filter(Boolean).join(' · '));
   const source=url(item.poster)||url(value.picture)||'';
   if(source!==artwork||!art.firstChild){
    artwork=source;clear(art);
    // Empty image class uses the shell's existing lazy queue and concurrency limit.
    const image=img(source,'');if(image)add(art,image);else add(art,el('span','traktCalendarArtFallback','TV'));
   }
  };
  node.update(event);return node;
 }
 function paint(){
  date.value=selection.day;
  for(const [name,button] of tabs)button.setAttribute('aria-pressed',String(name===period));
  const end=addDays(selection.day,selection.days-1);
  range.textContent=selection.days===1?dateLabel(selection.day):dateLabel(selection.day)+' – '+dateLabel(end);
  const connected=snapshot&&snapshot.connected,verified=!!(snapshot&&(snapshot.savedAt||snapshot.fresh));
  subtitle.textContent=connected?(snapshot.accountName?snapshot.accountName+' · ':'')+'Your shows · Pacific Time':'Your shows · Pacific Time';
  account.textContent=snapshot&&!connected?'Connect Trakt':'Trakt account';
  const rows=connected?traktCalendarEvents(snapshot.items,selection,period==='Previous'):[];
  const wanted=[],ids=new Set(),days=new Set(),focused=list.contains(document.activeElement)?document.activeElement:null;
  let lastDay='';
  for(const event of rows){
   if(event.day!==lastDay){
    lastDay=event.day;days.add(lastDay);
    let heading=dayLabels.get(lastDay);
    if(!heading){heading=el('h3','traktCalendarDay',dateLabel(lastDay,{weekday:'long',month:'long',day:'numeric'}));dayLabels.set(lastDay,heading)}
    wanted.push(heading);
   }
   ids.add(event.eventId);let node=entries.get(event.eventId);
   if(node)node.update(event);else{node=rowNode(event);entries.set(event.eventId,node)}
   wanted.push(node);
  }
  for(const [id,node] of entries)if(!ids.has(id)){pauseDeferred(node,true);node.remove();entries.delete(id)}
  for(const [day,node] of dayLabels)if(!days.has(day)){node.remove();dayLabels.delete(day)}
  let cursor=list.firstChild;
  for(const node of wanted){if(node!==cursor)list.insertBefore(node,cursor);cursor=node.nextSibling}
  if(focused){if(focused.isConnected)okFocus(focused);else okFocus(refresh)}
  const parts=[];
  if(errorText)parts.push(errorText);
  if(snapshot&&snapshot.message)parts.push(snapshot.message);
  if(connected&&snapshot.stale&&snapshot.savedAt)parts.push('Showing saved calendar.');
  if(connected&&snapshot.watchedStale)parts.push('Watch progress may be out of date.');
  if(connected&&snapshot.refreshing&&!busy)parts.push('A calendar refresh is running.');
  if(snapshot&&Number(snapshot.retryAt)>Date.now())parts.push('Refresh available after '+eventTime({at:Number(snapshot.retryAt)})+'.');
  if(busy)parts.push(rows.length?'Refreshing your calendar…':'Loading your calendar…');
  notice.textContent=Array.from(new Set(parts)).join(' ');
  message.hidden=rows.length>0;
  if(!rows.length)message.textContent=snapshot&&!connected?'Connect Trakt to see the calendar for your shows.':
   verified?(selection.days===1?'No episodes on this date.':'No episodes in this period.'):
   busy?'Checking your scheduled episodes…':errorText?'Your calendar is unavailable. Try Refresh.':'Your calendar has not been loaded yet.';
 }
 function accept(value,request){
  if(!value||typeof value.connected!=='boolean'||!Array.isArray(value.items)
    ||value.day!==request.day||Number(value.days)!==request.days)throw Error('The Trakt calendar response was unavailable.');
  // A disconnected or changed account never inherits the previous account's rows.
  snapshot=Object.assign({},value,{items:value.connected?value.items:[]});errorText='';paint();
 }
 async function load(force=false){
  if(disposed||suspended||backgrounded||document.hidden||!p.isConnected)return;
  if(period!=='Selected'){
   const current=traktCalendarWindow(period);
   if(current.day!==selection.day){selection=current;snapshot=null;paint()}
  }
  if(force&&snapshot&&Number(snapshot.retryAt)>Date.now()){paint();return}
  stop();const stamp=revision,request={day:selection.day,days:selection.days};controller=new AbortController();const signal=controller.signal;
  setBusy(true);errorText='';paint();
  try{
   const saved=await call('traktCalendarRead',request,{signal});if(!alive(stamp))return;
   accept(saved,request);
   if(!saved.connected||Number(saved.retryAt)>Date.now()||(!force&&saved.fresh))return;
   const value=await call('traktCalendarRefresh',Object.assign({},request,force?{force:true}:{}),{signal});
   if(alive(stamp))accept(value,request);
  }catch(error){if(alive(stamp)&&error.name!=='AbortError'){errorText=error.message||'Calendar refresh is unavailable.';paint()}}
  finally{if(stamp===revision){controller=null;setBusy(false);if(alive(stamp))paint()}}
 }
 function resume(){
  if(disposed||suspended||backgrounded||document.hidden||!p.isConnected)return;
  load();
 }
 const visibility=()=>{if(document.hidden)stop();else resume()};
 const foreground=()=>{backgrounded=false;resume()};
 const background=()=>{backgrounded=true;stop()};
 document.addEventListener('visibilitychange',visibility);
 window.addEventListener('niteowl:foreground',foreground);window.addEventListener('niteowl:background',background);
 r.onLeave=()=>{suspended=true;stop()};r.onReturn=()=>{suspended=false;resume()};
 r.dispose=()=>{disposed=true;stop();document.removeEventListener('visibilitychange',visibility);
  window.removeEventListener('niteowl:foreground',foreground);window.removeEventListener('niteowl:background',background);entries.clear();dayLabels.clear()};
 paint();load();
}
