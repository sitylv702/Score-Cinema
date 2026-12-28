'use strict';
// Classification is shared by the release indexer and all live TVmaze reads.
// A network, a title match or an episode synopsis alone never establishes format.
const Factual = (() => {
 const reality = {
  'Dating': /\b(?:dating|dates? with|find(?:ing)? love|looking for love|bachelor(?:ette)?s?|matchmak\w+|speed dat\w+|blind dates?|singles)\b/i,
  'Relationships': /\b(?:couples?|marri\w+|marry|spouses?|divorc\w+|relationship\w*|newlyweds?|fianc\w*|weddings?|romance|romantic)\b/i,
  'Celebrity Reality': /\b(?:celebrit\w+|famous|superstars?|real housewives|socialites?|pop stars?|hip hop stars?|rappe[rs]+|influencers?)\b/i,
  'Competition': /\b(?:competi\w+|competes?|competing|contestants?|judges?|elimination|finalists?|grand prize|winner|championship)\b/i,
  'Lifestyle': /\b(?:lifestyle|luxury|home[s]?|makeovers?|fashion|beauty|fitness|shopping|style|wellness|interior design|real estate)\b/i,
  'Family Reality': /\b(?:family|families|siblings?|parent\w*|mother[s]?|fathers?|daughters?|sisters?|brothers?|raising (?:their|her|his) kids)\b/i,
  'Food & Cooking': /\b(?:food|bak(?:e|ing|ers?)|chefs?|cook\w*|culinary|restaurants?|kitchen)\b/i,
  'Home & Renovation': /\b(?:DIY|renov\w+|remodel\w+|real estate|interior design|house hunt\w+|house flip\w+)\b/i,
  'Music & Talent': /\b(?:talent|singing|dancers?|dancing|music\w*|singers?|hip[- ]hop|drag race)\b/i,
  'Travel & Adventure': /\b(?:travel\w*|adventure\w*|surviv\w+|expedition\w*|wilderness|explorers?)\b/i,
  'Work & Business': /\b(?:business\w*|entrepreneurs?|employees?|workplace|bosses|companies|investors?)\b/i
 };
 const crime = {
  'Murder Investigations': /\b(?:murder\w*|homicide\w*|serial killers?|killings?|killer[s]?|slayings?)\b/i,
  'Police & Law Enforcement': /\b(?:police|cops?|sheriffs?|state troopers?|FBI|law enforcement|detectives?|policing|body ?cam\w*|patrol officers?|SWAT|constabulary)\b/i,
  'Cold Cases': /\b(?:cold[- ]case\w*|unsolved|unresolved murders?|reopen\w* (?:the |a )?(?:case|investigation))\b/i,
  'Forensic Investigations': /\b(?:forensic\w*|autops\w+|crime scenes?|medical examiners?|coroners?|DNA evidence)\b/i,
  'Interrogations': /\b(?:interrogat\w+|confessions?|suspect interviews?|interview room)\b/i,
  'Missing Persons': /\b(?:missing (?:people|person\w*|children|woman|girl|boy|man|teen\w*)|went missing|goes missing|vanished|kidnap\w*|abduct\w*|disappearances?)\b/i,
  'Prison & Jail': /\b(?:prison\w*|jails?|inmates?|incarcerat\w+|penitentiar\w+|correctional|death row|behind bars|lockup)\b/i,
  'Courtroom & Trials': /\b(?:courtrooms?|trials?|court cases?|prosecut\w+|criminal justice|verdicts?|conviction\w*)\b/i,
  'Fraud': /\b(?:fraud\w*|scam\w*|con (?:artists?|men|man)|swindl\w*|ponzi|embezzl\w+|identity theft)\b/i,
  'Organized Crime': /\b(?:organi[sz]ed crime|mafia|mobsters?|cartels?|gangsters?|criminal networks?|drug rings?|trafficking|street gangs?)\b/i
 };
 const modes=['Popular','Trending','Top Rated','New Shows','Recently Aired','New Episodes','New Seasons','Coming Soon','A–Z'];
 const tags=(rules,text)=>Object.keys(rules).filter(k=>rules[k].test(text));
 const day=s=>typeof s==='string'&&/^\d{4}-\d\d-\d\d$/.test(s)&&Number.isFinite(Date.parse(s))&&new Date(s).toISOString().slice(0,10)===s?s:'';
 const normal=s=>String(s||'').normalize('NFD').replace(/[\u0300-\u036f]/g,'').toLowerCase().replace(/[^a-z0-9\u0080-\uffff]+/g,' ').trim();
 const aliases={'the zeus network':'Zeus','zeus network':'Zeus','oprah winfrey network':'OWN','oxygen true crime':'Oxygen','we tv':'WE tv','black entertainment television':'BET','amazon prime video':'Prime Video','reelzchannel':'REELZ'};
 const outlet=v=>v&&v.name?(aliases[normal(v.name)]||v.name):'';
 const prefix='https://static.tvmaze.com/uploads/images/medium_portrait/';
 function record(s){
  if(!s||!Number.isInteger(s.id)||s.id<=0||!s.name||!['Reality','Documentary'].includes(s.type))return null;
  const genres=Array.isArray(s.genres)?s.genres:[];
  const summary=String(s.summary||'').replace(/<[^>]*>/g,' ').replace(/&\w+;/g,' ').replace(/\s+/g,' ');
  const text=s.name+' '+genres.join(' ')+' '+summary;
  const r=s.type==='Reality';
  const excluded=/\b(?:fictional(?:ized|ised)?|docu[- ]?drama|scripted (?:crime|series|drama)|crime drama series|fictional detective|mockumentary|unscripted comedy|police (?:sitcom|comedy)|prank show|crime fiction|true crime parody|role[- ]playing game)\b/i.test(text);
  const ctags=tags(crime,text);
  // Non-crime documentaries mentioning a trial or a murder in passing are not enough.
  const evidence=genres.includes('Crime')||/\b(?:true[- ]crime|real[- ]life (?:crimes?|murder\w*)|homicide detectives?|murder investigations?|law enforcement officers?|police officers?|criminal investigations?|unsolved (?:murders?|crimes?)|police departments?|forensic investigators?|serial killers?|cold cases?|prison inmates?|criminal trials?|street gangs?|organized crime|death row inmates?)\b/i.test(text.slice(0,360));
  const simulation=r&&/\b(?:competitions?|contestants?|game show|game of deduction|grand prize|players compete|murder mystery game|improvisational|simulated crimes?|whodunnit|mock trial)\b/i.test(text);
  const factualSubject=!r||ctags.length>0||/\b(?:true[- ]crime|criminals?|investigators?|contraband|smuggl\w*|border security|real[- ]life crime|fugitives?|arrests?|bounty hunters?|arson|theft)\b/i.test(text);
  const c=!excluded && !simulation && factualSubject && evidence && !genres.some(g=>['Fantasy','Science-Fiction','Anime','Supernatural'].includes(g));
  if(!r&&!c)return null;
  const art=s.image&&(s.image.medium||s.image.original)||'',ids=s.externals||{};
  return {id:s.id,n:s.name,r:r?1:0,c:c?1:0,g:(r?tags(reality,text):[]).concat(c?ctags:[]),
   l:s.language||'',d:day(s.premiered),b:outlet(s.network),w:outlet(s.webChannel),a:s.network&&s.network.id||0,
   i:/^tt\d+$/.test(ids.imdb)?ids.imdb:'',v:ids.thetvdb||0,p:art.startsWith(prefix)?art.slice(prefix.length):art,
   h:Number(s.weight)||0,t:s.rating&&Number(s.rating.average)||0};
 }
 function indexed(list,id){
  if(!id||!list)return false;
  let a=0,b=list.length;
  while(a<b){const m=(a+b)>>>1;if(list[m]<id)a=m+1;else b=m}
  return list[a]===id;
 }
 // Companion to NEXUS ExactMatcher. Require a stable shared ID and reject
 // contradictory identity evidence, even when titles happen to coincide.
 function crosswalk(rows,scripted={}){
  const im=new Map(),tv=new Map(),titles=new Set(),web=new Set();
  function id(map,key,r){if(key)map.set(key,map.has(key)?null:r)}
  for(const r of rows){
   id(im,r.i,r);id(tv,r.v,r);titles.add(normal(r.n)+'|'+r.d.slice(0,4));if(r.w)web.add(r.w);
  }
  return (v,crime,primary)=>{
   const genres=v.genres||[],isReality=genres.includes('Reality');
   if(!v.tmdb||v.type!=='series'||!v.name||genres.some(g=>['Drama','Animation','Sci-Fi & Fantasy'].includes(g)))return null;
   if(crime?(!genres.includes('Crime')||!(isReality||genres.includes('Documentary'))):!isReality)return null;
   const i=v.playId||'',t=v.tvdb||0;
   if(indexed(scripted.imdb,Number(i.slice(2)))||indexed(scripted.tvdb,t))return null;
   const a=im.get(i),b=tv.get(t);
   if(a===null||b===null||a&&b&&a.id!==b.id)return null;
   const base=a||b,year=day(v.releaseDate).slice(0,4);
   if(base){
    if((base.i&&i&&base.i!==i)||(base.v&&t&&base.v!==t)||(year&&base.d&&base.d.slice(0,4)!==year))return null;
    if(!crime&&!base.r)return null;
   }else if(titles.has(normal(v.name)+'|'+year))return null;
   const nets=(v.networks||[]).map(outlet).filter(Boolean);
   const service=nets.find(n=>web.has(n)||['Netflix','Hulu','Disney+','Prime Video','Apple TV+','Peacock','Paramount+','Max','discovery+','Zeus'].includes(n));
   const tm=record({id:v.tmdb,type:isReality?'Reality':'Documentary',name:v.name,genres,
    summary:[v.description,...(v.keywords||[])].join(' '),language:v.language==='en'?'English':v.language,
    premiered:v.releaseDate,externals:{imdb:i,thetvdb:t},image:{medium:v.poster},rating:{average:v.tmdbScore}});
   if(!tm||crime&&!tm.c)return null;
   // A TMDB-only ID has its own namespace. Never invent a TVmaze/IMDb ID.
   const merged=Object.assign({},base||tm);
   merged.id=base?base.id:v.id;
   merged.tm=v;merged.primary=primary;merged.networks=nets;
   merged.b=merged.b||nets.find(n=>n!==service)||'';merged.w=merged.w||service||'';
   merged.g=[...new Set(merged.g.concat(tm.g))];merged.c=Number(!!(merged.c||tm.c));
   merged.i=merged.i||i;merged.v=merged.v||t;merged.d=merged.d||tm.d;merged.l=merged.l||tm.l;
   if(primary||!merged.p)merged.p=tm.p||merged.p;
   if(primary||!merged.t)merged.t=tm.t||merged.t;
   return merged;
  };
 }
 function item(row,episode){
  if(typeof row.id==='string')return Object.assign({},row.tm);

  const x={type:'series',owner:'maze',id:'maze:'+row.id,maze:row.id,name:row.n,language:row.l,releaseDate:row.d,
   releaseInfo:row.d.slice(0,4),genres:row.r?(row.c?['Reality','Crime']:['Reality']):['Documentary','Crime']};
  if(row.p)x.poster=row.p.startsWith('https://')?row.p:prefix+row.p;
  if(row.i)x.playId=row.i;if(row.v)x.tvdb=row.v;if(row.a)x.originalNetwork=row.a;
  if(row.tm){
   const v=row.tm;
   x.tmdb=v.tmdb;
   if(v.tmdbScore>0)x.tmdbScore=v.tmdbScore;
   if(v.background)x.background=v.background;
   if(v.description)x.description=v.description;
   x.genres=[...new Set((row.primary?v.genres.concat(x.genres):x.genres.concat(v.genres)))];
  }
  if(episode)x.episodeLabel=[episode[2]>0&&episode[3]>0?'S'+episode[2]+' E'+episode[3]:'',episode[1]].filter(Boolean).join(' · ');
  return x;
 }
 const useDates=mode=>['Trending','Recently Aired','New Episodes','New Seasons','Coming Soon'].includes(mode);
 function episodeMap(episodes,mode,today,now){
  const out=new Map(),future=mode==='Coming Soon';
  if(!useDates(mode))return out;
  for(const ep of episodes){
   if(!day(ep[1]))continue;
   const at=Date.parse(ep[5]),known=Number.isFinite(at);
   // Date-only records for today cannot establish that an episode has aired.
   const diff=(Date.parse(today)-Date.parse(ep[1]))/86400000;
   if(future?(known?at<=now:diff>=0):(known?at>now:diff<=0))continue;
   if(diff>(mode==='New Seasons'?29:6)||diff< -14)continue;
   if(mode==='New Episodes'&&!(ep[4]==='regular'&&ep[2]>0&&ep[3]>0))continue;
   if(mode==='New Seasons'&&!(ep[4]==='regular'&&ep[2]>1&&ep[3]===1))continue;
   const old=out.get(ep[0]);
   if(!old||(future?ep[1]<old[1]:ep[1]>old[1])||(old[1]===ep[1]&&(future?ep[3]<old[3]:ep[3]>old[3])))out.set(ep[0],ep);
  }
  return out;
 }
 const collator=new Intl.Collator(undefined,{sensitivity:'base',numeric:true});
 function selectRows(rows,episodes,f,today,now=Date.now()){
  const query=normal(f.query),mode=f.mode,airs=episodeMap(episodes,mode,today,now),hits=[];
  const cutoff=new Date(Date.parse(today)-89*86400000).toISOString().slice(0,10);
  for(const row of rows){
   if(!(f.crime?row.c:row.r)||f.net&&f.net!==row.b&&!(row.networks||[]).includes(f.net)||f.service&&f.service!==row.w&&!(row.networks||[]).includes(f.service)||
     f.genre&&!row.g.includes(f.genre)||f.year&&!row.d.startsWith(f.year)||f.english&&row.l!=='English'||
     query&&!normal(row.n).includes(query))continue;
   const ep=airs.get(row.id);
   if(mode==='Coming Soon'){if(!ep&&row.d<=today)continue}
   else if(row.d>today||useDates(mode)&&!ep)continue;
   if(mode==='New Shows'&&(!row.d||row.d<cutoff)||mode==='Top Rated'&&!row.t)continue;
   hits.push(row);
  }
  const when=r=>{const ep=airs.get(r.id);return ep?ep[1]:r.d};
  const alpha=(a,b)=>collator.compare(a.n,b.n)||String(a.id).localeCompare(String(b.id));
  const cmp=mode==='A–Z'?alpha:mode==='Top Rated'?(a,b)=>b.t-a.t||b.h-a.h:
   mode==='Coming Soon'?(a,b)=>when(a).localeCompare(when(b)):
   ['New Shows','Recently Aired','New Episodes','New Seasons'].includes(mode)?(a,b)=>when(b).localeCompare(when(a)):
   (a,b)=>b.h-a.h||Number(!!b.p)-Number(!!a.p)||b.t-a.t;
  hits.sort((a,b)=>{
   // Do not compare unrelated providers' raw popularity scores.
   if(['Popular','Trending'].includes(mode)){
    const priority=x=>x.tm&&x.primary?0:typeof x.id==='number'?1:2;
    const order=priority(a)-priority(b);if(order)return order;
   }
   if(mode==='Popular'&&a.tm&&b.tm&&a.primary&&b.primary)return (b.tm.providerPopularity||0)-(a.tm.providerPopularity||0)||alpha(a,b);
   return cmp(a,b)||alpha(a,b);
  });
  const ids=new Set(),imdb=new Set(),tvdb=new Set();
  const matches=hits.filter(r=>{
   if(ids.has(r.id)||r.i&&imdb.has(r.i)||r.v&&tvdb.has(r.v))return false;
   ids.add(r.id);if(r.i)imdb.add(r.i);if(r.v)tvdb.add(r.v);return true;
  });
  // Secondary-only matches belong on the first page, not behind the entire
  // domestic catalog. Keep a provider's order within its own selection.
  if(mode==='Popular'&&matches.some(r=>r.tm)){
   const first=[],second=[];
   for(const row of matches)(typeof row.id==='string'&&!row.primary?second:first).push(row);
   if(second.length&&first.length){
    matches.length=0;
    let i=0,j=0;
    while(i<first.length||j<second.length){
     for(let n=0;n<5&&i<first.length;n++)matches.push(first[i++]);
     if(j<second.length)matches.push(second[j++]);
    }
   }
  }
  return {matches,airs};
 }
 return {record,item,crosswalk,selectRows,modes,useDates,normal,genres:crimeOnly=>Object.keys(crimeOnly?crime:reality)};
})();
if(typeof module!=='undefined')module.exports=Factual;
