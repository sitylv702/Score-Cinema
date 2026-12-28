'use strict';
const exploreModes=['Popular','Trending','Top rated','Coming soon','Most anticipated','Hidden gems','Documentaries','Reality TV','Leaving soon','Award winners','Genres','Decade','Release year','English only','A–Z'];
const modeLabel=m=>({'Decade':'Browse by Decade','Top rated':'Top Rated','Coming soon':'Coming Soon','Most anticipated':'Most Anticipated','Hidden gems':'Hidden Gems','Leaving soon':'Leaving Soon','Award winners':'Award Winners','Release year':'Release Year','English only':'English Only'}[m]||m);
function exploreDropdown(p,r,type){
 const bar=el('div','filters');add(p,bar);
 const modes=exploreModes.filter(m=>type==='series'||m!=='Reality TV').map(m=>[m,modeLabel(m)]);
 modes.splice(3,0,['releases',type==='movie'?'New Movies':'New Shows']);
 if(type==='series')modes.splice(modes.findIndex(m=>m[0]==='Reality TV')+1,0,['True Crime','True Crime']);
 add(bar,select([['','Explore categories'],...modes],'',m=>{
  if(m==='releases')openPage('Browse',{type,newOnly:true,parent:r.name});
  else if(m==='Reality TV'||m==='True Crime')openPage(m);
  else if(m)openPage('Discovery',{mode:m,type,parent:r.name});
 },'Explore categories'));
}
const discoveryNotes={
 'Leaving soon':'A US departure date requires a participating Watchmode plan or an enabled catalog that explicitly lists departures.',
 'Award winners':'Enable a verified award-winners catalog or configure Watchmode with awards access.',
 'Hidden gems':'Uses a provider-curated selection or a TMDB rating of at least 7 with 20–500 votes.',
 'Most anticipated':'Provider anticipation lists and upcoming titles with a reported popularity score. Popularity is a proxy for interest.',
 'Trending':'Uses provider-designated trending charts.',
 'A–Z':'Alphabetical order updates as additional catalog pages load.'
};
function catalogPlan(options,mode,year,genre){
 const jobs=[];
 const patterns={'Popular':/popular/i,'Trending':/trend/i,'Top rated':/top rated|top 250|highest rated/i,'Coming soon':/coming soon|upcoming/i,'Most anticipated':/anticipated/i,'Hidden gems':/hidden gems/i,'Documentaries':/documentar/i,'Reality TV':/reality/i,'Leaving soon':/leaving soon|expiring/i,'Award winners':/award winners|oscar winners|emmy winners/i};
 for(const o of options){
  const extra=o.extra||[], field=extra.find(v=>v.name==='genre'), opts=(field&&field.options)||[];
  const name=o.label.split(' · ').slice(-1)[0];let values=[null],qualifies=false;
  if(o.id==='year'&&o.owner==='cinema'){
   if(mode==='Decade')values=opts.filter(v=>Number(v)>=year&&Number(v)<year+10);
   else if(mode==='Release year')values=[String(year)];
   else if(['Coming soon','Most anticipated'].includes(mode))values=opts.filter(v=>Number(v)>=Number(pacificDay().slice(0,4)));
   else continue;
   qualifies=true;
  }else if(['Genres','Documentaries','Reality TV'].includes(mode)&&field&&!extra.some(e=>e.isRequired&&e.name!=='genre')){
   const want=(mode==='Documentaries'?'documentary':mode==='Reality TV'?'reality':genre).toLowerCase();
   const actual=opts.find(v=>String(v).toLowerCase().replace(/[- ]tv$/,'')===want);
   if(actual){values=[actual];qualifies=true}else qualifies=!!patterns[mode]&&patterns[mode].test(name);
  }else if(['A–Z','English only','Genres','Decade','Release year'].includes(mode))qualifies=o.owner==='cinema'?o.id==='top':!extra.some(x=>x.isRequired);
  else qualifies=!!patterns[mode]&&patterns[mode].test(name);
  if(!qualifies||extra.some(v=>v.isRequired&&v.name!=='genre'))continue;
  for(const value of values){
   if(!value&&extra.some(x=>x.isRequired))continue;
   jobs.push({label:name,owner:o.owner,genreFiltered:!!value,cursor:0,fetch:async function(type,signal,preview){
    const args={};if(value)args.genre=String(value);if(this.cursor)args.skip=String(this.cursor);
    const query={owner:o.owner,type,id:o.id,extra:args};
    const v=this.cursor?await call('catalog',query,{signal}):await catalogData('catalog',query,signal,preview);
    this.cursor+=v.rawCount;
    let items=v.items;
    if(o.owner==='cinema'&&['Coming soon','Most anticipated'].includes(mode))items=items.filter(i=>String(i.releaseDate||'').slice(0,10)>pacificDay()&&(mode!=='Most anticipated'||i.providerPopularity>0));
    return {items,raw:v.items,more:v.rawCount>0&&extra.some(x=>x.name==='skip')};
   }});
  }
 }
 return jobs;
}
async function explorePage(p,r){
 const mode=r.mode,type=r.type;
 heading(p,modeLabel(mode),discoveryNotes[mode]||null,typeName(type));
 if(mode==='Coming soon')actions(p,btn('Upcoming premieres',()=>openPage('Coming Soon',{kind:type,parent:r.parent})));
 const filters=el('div','filters'),msg=el('p','muted'),host=el('div'),foot=el('div');add(p,filters,msg,host,foot);
 const grid=virtualGrid(host);let jobs=[];
 const current=Number(pacificDay().slice(0,4)),year=Number(r.year||(mode==='Decade'?Math.floor(current/10)*10:current));
 const genres=['Action','Adventure','Animation','Comedy','Crime','Documentary','Drama','Family','Fantasy','Horror','Music','Mystery','Romance','Science Fiction','Thriller'];const genre=r.genre||'Drama';
 let english=mode==='English only'||(r.english==null?pref('english','off')==='on':r.english);
 function change(values){openPage('Discovery',Object.assign({mode,type,parent:r.parent,year,genre,english},values),true)}
 add(filters,select(exploreModes.filter(m=>type==='series'||m!=='Reality TV').map(m=>[m,modeLabel(m)]),mode,m=>change({mode:m,year:undefined}), 'Category'));
 if(mode==='Decade'||mode==='Release year'){const values=[];for(let y=mode==='Decade'?Math.floor(current/10)*10:current+1;y>=1880;y-=mode==='Decade'?10:1)values.push([String(y),String(y)+(mode==='Decade'?'s':'')]);add(filters,select(values,year,v=>change({year:Number(v)}),'Year'))}
 if(mode==='Genres')add(filters,select(genres,genre,v=>change({genre:v}),'Genre'));
 if(mode!=='English only')add(filters,select([['all','All languages'],['en','English only']],english?'en':'all',v=>change({english:v==='en'}),'Language'));
 r.dispose=grid.dispose;
 msg.textContent='Finding enabled catalogs…';
 const [cfg,options]=await Promise.all([call('providers'),catalogOptions(type)]);if(!p.isConnected)return;
 jobs=catalogPlan(options,mode,year,genre);
 for(const job of jobs)job.read=function(signal,preview){return this.fetch(type,signal,preview)};
 function adapter(id,op,params){
  if(!cfg.some(c=>c.id===id&&c.enabled))return;
  jobs.push({...pageSource(op,{type,mode,year,genre,english,...params},null,['discovery','mazeExplore'].includes(op)),owner:id});
 }
 if(!['Award winners','Leaving soon'].includes(mode))adapter('tmdb','discovery',{});
 if(['Award winners','Leaving soon','Popular'].includes(mode))adapter('watchmode','watchExplore',{});
 if(type==='series'&&['Release year','Decade','Genres','Documentaries','Reality TV','English only','A–Z','Coming soon'].includes(mode))adapter('maze','mazeExplore',{});
 if(mode==='Most anticipated')adapter('trakt','publicAnticipated',{});
 if(mode==='Trending'&&!jobs.length){const has=(await call('addons')).some(a=>a.id==='service'&&a.enabled);
  if(has)for(const s of lineup.filter(v=>!v.networkProgramming&&(type!=='movie'||v.id!=='discovery-plus')))jobs.push({...pageSource('service',{id:s.id,type}),owner:'service'})}
 jobs.sort((a,b)=>(cfg.find(c=>c.id===a.owner)||{priority:50}).priority-(cfg.find(c=>c.id===b.owner)||{priority:50}).priority);
 for(const j of jobs){
  const filter=rows=>{
   if(mode==='Genres'&&j.owner!=='tmdb')rows=rows.filter(i=>(i.genres||[]).some(g=>g.toLowerCase().replace(/[- ]/g,'')===genre.toLowerCase().replace(/[- ]/g,''))||j.genreFiltered);
   if(['Release year','Decade'].includes(mode))rows=rows.filter(i=>{const y=Number(String(i.releaseDate||i.releaseInfo||'').slice(0,4));return mode==='Decade'?y>=year&&y<year+10:y===year});
   if(j.owner==='cinema'&&['Coming soon','Most anticipated'].includes(mode))rows=rows.filter(i=>String(i.releaseDate||'').slice(0,10)>pacificDay()&&(mode!=='Most anticipated'||i.providerPopularity>0));
   return rows;
  };
  j.filter=(rows,alive)=>enrichEnglish(filter(rows),english,alive);
  j.preview=rows=>filter(rows).filter(i=>!english||optEnglish(i));
 }
 const order=mode==='A–Z'?(a,b)=>a.name.localeCompare(b.name):mode==='Most anticipated'?(a,b)=>(b.providerPopularity||0)-(a.providerPopularity||0):null;
 const pager=catalogPager(p,r,grid,msg,foot,order,discoveryNotes[mode]);
 pager.start(jobs);
 if(!jobs.length)add(foot,btn('Metadata providers',()=>openPage('Providers',{parent:'Settings'})));
}
