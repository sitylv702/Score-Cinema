'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path');
const main=path.resolve(__dirname,'../app/src/main/assets');
const model=require(main+'/factual-model.js'),data=require(main+'/factual-index.json');
const {shows,episodes}=data;
const today=data.date,now=Date.parse(today+'T23:55:00Z');
const plots=(f,rows=shows,eps=episodes)=>model.selectRows(rows,eps,{mode:'Popular',...f},today,now).matches;
assert.ok(data.pages.every((v,i)=>i===v));
assert.ok(data.scanned>=90000&&shows.length>=10000);
for(const dir of [main,main.replace('/main/','/tv/')]){
 const nav=fs.readFileSync(dir+'/shell.js','utf8').split('sections=')[1].split(';')[0];
 const names=[...nav.matchAll(/\['([^']+)'/g)].map(m=>m[1]);
 assert.deepEqual(names.slice(names.indexOf('TV Shows'),names.indexOf('Release Calendar')+1),
   ['TV Shows','Reality TV','True Crime','Release Calendar']);
 const code=fs.readFileSync((fs.existsSync(dir+'/explore.js')?dir:main)+'/explore.js','utf8');
 for(const name of ['New Movies','New Shows','Coming soon','Upcoming premieres'])assert.ok(code.includes(name));
}
for(const crime of [false,true]){
 const options={crime};
 const list=plots(options);
 assert.ok(list.length>1200);
 assert.equal(new Set(list.map(r=>r.id)).size,list.length);
 for(const key of ['i','v']){
  const ids=list.map(r=>r[key]).filter(Boolean);
  assert.equal(new Set(ids).size,ids.length);
 }
 for(const mode of model.modes){
  const rows=plots({crime,mode});
  assert.ok(rows.every(row=>crime?row.c:row.r));
  if(mode==='Top Rated')assert.ok(rows.every((r,i)=>r.t>0&&(!i||rows[i-1].t>=r.t)));
  if(mode==='New Shows')assert.ok(rows.every(r=>r.d<=today&&Date.parse(today)-Date.parse(r.d)<90*86400000));
  if(mode==='A–Z')assert.ok(rows.every((r,i)=>!i||new Intl.Collator(undefined,{numeric:true,sensitivity:'base'}).compare(rows[i-1].n,r.n)<=0));
  console.log(crime?'True Crime':'Reality TV',mode,rows.length);
 }
 for(const genre of model.genres(crime)){
  const rows=plots({crime,genre});
  assert.ok(rows.length>0&&rows.every(r=>r.g.includes(genre)),genre);
 }
 const networks=crime?['Investigation Discovery','Oxygen','A&E','REELZ','Court TV']:['BET','VH1','MTV','Bravo','TLC','WE tv','OWN'];
 for(const net of networks){
  const rows=plots({crime,net});assert.ok(rows.length>0&&rows.every(r=>r.b===net),net);
 }
 assert.ok(list.some(r=>r.l&&r.l!=='English'));
 assert.ok(plots({crime,english:true}).every(r=>r.l==='English'));
 assert.ok(list.some(r=>r.d&&r.d<'2000-01-01'));
 const y=list.find(r=>r.w&&r.d);
 const rows=plots({crime,year:y.d.slice(0,4),service:y.w});
 assert.ok(rows.length&&rows.every(r=>r.w===y.w&&r.d.startsWith(y.d.slice(0,4))));
}
assert.ok(plots({service:'Zeus',query:'baddies'}).length);
assert.ok(plots({crime:true,query:'cops'}).some(r=>r.n==='Cops'));
assert.ok(!plots({crime:true}).some(r=>['Whodunnit?','Breaking Bad','Sherlock','Mantracker','Combat Missions'].includes(r.n)));
// Artificial records below exercise conflicting IDs, episode boundaries and provider failure cases.
// These are isolated fixtures and never ship in Android assets.
const probe={id:51,name:'Example',type:'Documentary',genres:['Crime'],language:'English',premiered:'2000-01-01',
 network:{name:'A&E'},image:{medium:'https://example.invalid/maze'},externals:{imdb:'tt501',thetvdb:201}};
const row=model.record(probe);
for(const type of ['Game Show','Scripted','Animation','Talk Show','News',null])assert.equal(model.record({...probe,type}),null);
assert.equal(model.record({...probe,summary:'A fictional detective investigates crimes.'}),null);
assert.equal(model.record({...probe,genres:[],summary:'A weekly look at gardens.'}),null);
assert.equal(model.record({...probe,type:'Reality',summary:'A competition where contestants solve a simulated crime.'}).c,0);
const tm={type:'series',owner:'tmdb',id:'tmdb:81',tmdb:81,name:'Example',releaseDate:probe.premiered,playId:'tt501',tvdb:201,
 genres:['Documentary','Crime'],poster:'https://example.invalid/poster',background:'https://example.invalid/bg',tmdbScore:8,networks:[{name:'A&E',id:7}]};
const match=model.crosswalk([row]);
for(const primary of [false,true]){
 const merged=match(tm,true,primary),item=model.item(merged);
 assert.equal(item.id,'maze:51');assert.equal(item.tmdb,81);assert.equal(item.tvdb,201);assert.equal(item.playId,'tt501');
 assert.equal(item.poster,primary?tm.poster:probe.image.medium);
 assert.equal(item.background,tm.background);assert.equal(item.tmdbScore,8);
 assert.equal(plots({crime:true},[row,merged]).length,1);
}
for(const v of [{tvdb:100},{playId:'tt900'},{genres:['Drama','Crime']},{genres:['Crime']},{type:'movie'},{releaseDate:'2001-01-01'}]){
 assert.equal(match({...tm,...v},true,true),null);
}
assert.equal(model.crosswalk([],{imdb:[501]})(tm,true,true),null);
const independent=model.crosswalk([])(tm,true,true);
assert.equal(model.item(independent).id,'tmdb:81');assert.ok(!model.item(independent).maze);
const ep=(season,num,at,kind='regular')=>[[51,today,season,num,kind,today+'T'+at+':00Z']];
for(const [mode,events,n] of [
 ['New Seasons',ep(2,1,'18:00'),1],['New Seasons',ep(1,1,'18:00'),0],['New Seasons',ep(3,2,'18:00'),0],
 ['New Episodes',ep(2,4,'18:00'),1],['New Episodes',ep(2,4,'18:00','special'),0],
 ['New Episodes',ep(2,4,'23:59'),0],['Coming Soon',ep(2,4,'23:59'),1],['Recently Aired',ep(2,4,'23:59'),0]
])assert.equal(plots({crime:true,mode},[row],events).length,n,mode);
console.log('PASS navigation, both classifications, all modes, subgenres, outlet, language, year, search, ID and schedule edge cases');
