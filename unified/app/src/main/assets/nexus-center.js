'use strict';
// NEXUS is a child of Settings, not a new Home or sidebar. All writes go through the
// existing profile-scoped encrypted Android bridge. No tokens/stream URLs enter this view.
const nexusOptions=[
 ['WATCH_INTELLIGENCE','enabled','Watch Intelligence'],
 ['LEARN_VIEWING_HISTORY','learn','Automatic Viewing History Learning'],
 ['NEW_EPISODES','episode','New Episode Alerts'],
 ['NEW_SEASONS','season','New Season Alerts'],
 ['MOVIE_RELEASES','movie','Movie Release Alerts'],
 ['MISSING_CONTENT','missing','Missing Content Recovery Alerts'],
 ['SEQUELS','sequel','Sequel Alerts'],
 ['PERSONALIZED_RECOMMENDATIONS','recommend','Personalized Recommendations'],
 ['ONLY_WHEN_PLAYABLE','playable','Only Notify When Playable'],
 ['SUPPRESS_DUPLICATES','dedupe','Suppress Duplicate Notifications'],
 ['DND_DURING_PLAYBACK','dnd','Do Not Disturb During Playback'],
 ['NATIVE_NOTIFICATIONS','native','Device Notifications']
];
function nexusTime(n){const m=((Number(n)||0)%1440+1440)%1440;return String(Math.floor(m/60)).padStart(2,'0')+':'+String(m%60).padStart(2,'0')}
function nexusMinutes(v){if(!/^\d\d:\d\d$/.test(v))throw Error('Use HH:MM');const [h,m]=v.split(':').map(Number);if(h>23||m>59)throw Error('Choose a valid time');return 60*h+m}
async function nexusPage(p,r){
 heading(p,'NEXUS AI Control Center','Private device intelligence · notifications and controls','Settings');
 const message=el('p','muted','Loading local NEXUS settings…');add(p,message);
 const shell=el('div','nexusCenter');add(p,shell);
 let cancelled=false;r.dispose=()=>{cancelled=true};
 async function refresh(){
  try{
   const state=await call('nexusStatus');if(cancelled||!p.isConnected)return;
   const masterOn=!!state.masterEnabled;
   message.textContent=(masterOn&&state.onDemandActive?'NEXUS active · On Demand only':'NEXUS paused · On Demand only')+' · '+state.unread+' unread';
   clear(shell);
   const master=section(shell,'NEXUS AI Master Control','Automatically runs only while On Demand is open. Never runs behind Live TV.');
   const masterButton=btn(masterOn?'NEXUS AI: ON — Tap to pause all intelligence':'NEXUS AI: OFF — Tap to activate',async()=>{
     await call('nexusMaster',{enabled:!masterOn});await refresh();
   },'nexusToggle');masterButton.setAttribute('aria-pressed',String(masterOn));add(master,masterButton);
   if(!masterOn)add(master,el('p','muted','All NEXUS background jobs, learning, automatic checks and playback recovery are suspended. Your existing settings, add-ons and history are retained.'));
   else if(state.liveTvProtection)add(master,el('p','muted','Live TV is active: NEXUS background work is suspended automatically.'));
   const intel=section(shell,'Learned Intelligence','Computed locally from your watch history, favorites, and monitored shows.');
   const statsRow=el('div','nexusStatsRow');
   const monitoredCount=(state.monitored||[]).length;
   add(statsRow,el('span','nexusStatPill','Titles learned: '+(state.learnedCount||0)),el('span','nexusStatPill','Monitored series: '+monitoredCount),el('span','nexusStatPill','Missing watched: '+(state.missingCount||0)));
   add(intel,statsRow);
   const topG=Array.isArray(state.topGenres)?state.topGenres:[];
   add(intel,el('p','muted',topG.length?'Top learned genres: '+topG.join(' · '):'Watch or favorite movies and shows to build your local taste profile.'));
   const cfg=state.settings||{},settings=section(shell,'Watch Intelligence',masterOn?'All controls apply only to the active Score Cinema profile.':'Saved preferences shown below are inactive until the master switch is ON.');
   for(const [name,key,label] of nexusOptions){
    const enabled=!!cfg[key],button=btn((enabled?'On  ·  ':'Off ·  ')+label,async()=>{
      if(name==='NATIVE_NOTIFICATIONS'&&!enabled&& !state.nativeAllowed)note('Android may request notification permission; in-app notices still work.');
      await call('nexusToggle',{name,enabled:!enabled});await refresh();
    },'nexusToggle');button.setAttribute('aria-pressed',String(enabled));add(settings,button);
   }
   const timing=section(shell,'Notification Timing','Quiet hours are interpreted in the device’s local time zone.');
   const qs=cfg.quiet||{},start=formInput('Start HH:MM',nexusTime(qs.start||0),'text');
   const end=formInput('End HH:MM',nexusTime(qs.end||0),'text');
   const quiet=btn(qs.enabled?'Quiet Hours: On':'Quiet Hours: Off',async()=>{
      await call('nexusQuiet',{start:nexusMinutes(start.value),end:nexusMinutes(end.value),enabled:!qs.enabled});await refresh();
   });actions(timing,start,end,quiet);
   actions(timing,btn('Save quiet-hours times',async()=>{await call('nexusQuiet',{start:nexusMinutes(start.value),end:nexusMinutes(end.value),enabled:!!qs.enabled});await refresh()}));
   const frequency=select([['IMMEDIATE','Immediate'],['DAILY_SUMMARY','Daily summary'],['WEEKLY_SUMMARY','Weekly summary']],cfg.frequency||'IMMEDIATE',async v=>{await call('nexusFrequency',{frequency:v});note('Preference saved')},'Notification frequency');
   actions(timing,frequency);
   const history=section(shell,'Notification Center','Announcements are separate from verified playable content.');
   actions(history,btn('Refresh notification history',loadNotices),btn('Mark all read',async()=>{await call('nexusMarkAll');await loadNotices()}),btn('Clear history',()=>confirmAction('Clear NEXUS history','Clear notices without clearing your watch history?',async()=>{await call('nexusClear');await loadNotices()})));
   const rows=el('div','nexusNotices');add(history,rows);await loadNotices();
   async function loadNotices(){
     let notices=await call('nexusNotices');if(cancelled||!rows.isConnected)return;clear(rows);
     if(!Array.isArray(notices)||!notices.length){empty(rows,'No verified personal notifications yet.');return}
     for(const n of notices){
       const block=el('article','nexusNotice');const heading=el('div','nexusNoticeHeading');
       const artId=n.catalog==='imdb'&&/^tt\d+$/.test(n.contentId)?n.contentId:/^tt\d+$/.test(n.artworkId||'')?n.artworkId:'';
       const artwork=artId?'https://images.metahub.space/poster/medium/'+artId+'/img':'';
       add(heading,img(artwork,n.title,'nexusNoticeArt'));
       const epSeason=n.episodeSeason!=null?n.episodeSeason:n.season!=null?n.season:0;
       const title=el('div');add(title,el('strong','',n.title),el('small','',String(n.type).replaceAll('_',' ')+(n.episode!=null?' · S'+epSeason+'E'+n.episode:'')),
           el('small','',n.status==='VERIFIED_PLAYABLE'?'Verified playable':'Announcement or recommendation'));
       add(heading,title);add(block,heading);
       actions(block,btn('Details',async()=>{const route=await call('nexusNoticeRoute',{id:n.id});if(route.item)openPage('Details',{item:route.item,parent:'Settings'});}));
       if(n.playNow&&n.status==='VERIFIED_PLAYABLE')actions(block,btn('Recheck & Play',async()=>{
         const route=await call('nexusNoticeRoute',{id:n.id,playNow:true});
         if(route.item)openPage('Details',{item:route.item,parent:'Settings'});
         note('Choose a currently verified authorized source before playback.');
       }));
       actions(block,btn('Mark read',async()=>{await call('nexusMarkRead',{id:n.id});await loadNotices()}),
         btn('Dismiss',async()=>{await call('nexusDismiss',{id:n.id});await loadNotices()}));
       add(rows,block);
     }
   }
   const watched=section(shell,'Manage Monitored Shows','Monitoring is inferred from local viewing activity; you can stop any show.');
   const shows=state.monitored||[];
   if(!shows.length)empty(watched,'Watching a series will build your private monitored list.');
   for(const show of shows.slice(0,100))actions(watched,el('span','nexusSeries',show.name),btn('Stop monitoring',async()=>{
     await call('nexusMonitored',{catalog:show.catalog,id:show.id,enabled:false});await refresh();
   }));
   const reset=section(shell,'Private Data','Reset learning without erasing original watch history, profiles, or manually stopped shows.');
   actions(reset,btn('Reset Learned Preferences',()=>confirmAction('Reset NEXUS learning','Clear derived preferences for this profile?',async()=>{
      await call('nexusReset',{confirm:'RESET LEARNING'});await refresh();
   })));
  }catch(e){if(!cancelled&&p.isConnected){message.textContent='NEXUS unavailable: '+e.message;clear(shell)}}
 }
 await refresh();
}

// Native notification taps always navigate to existing details and reverify there.
async function nexusOpenIncoming(){
 try{
  if(typeof profileGate!=='undefined'&&profileGate)return;
  const n=await call('nexusIncoming');
  if(n?.item?.id)openPage('Details',{item:n.item,parent:'NEXUS AI Control Center'});
 }catch(e){ /* Incoming notification is optional. */ }
}
window.addEventListener('niteowl:nexus-notification',()=>void nexusOpenIncoming());
