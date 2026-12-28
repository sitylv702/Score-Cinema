'use strict';
// Offline build utility. Accept numbered TVmaze /shows?page=N snapshots pN.gz,
// and optional tv_YYYY-MM-DD / web_YYYY-MM-DD schedule JSON. No network on startup.
const fs=require('fs'),path=require('path'),zlib=require('zlib'),assert=require('assert');
const assets=path.resolve(__dirname,'../app/src/main/assets');
const F=require(path.join(assets,'factual-model.js'));
const [dir,date,out]=process.argv.slice(2);
assert(dir&&date&&out,'node factual-index.cjs <TVmaze input directory> <YYYY-MM-DD> <output.json>');
const files=fs.readdirSync(dir).sort(),rows=new Map(),episodes=[],pages=[];
let scanned=0;
const scripted={imdb:[],tvdb:[]};
for(const file of files){
 const m=/^p(\d+)\.gz$/.exec(file);if(!m)continue;
 pages.push(+m[1]);
 for(const show of JSON.parse(zlib.gunzipSync(fs.readFileSync(path.join(dir,file))))){
  scanned++;
  if(['Scripted','Animation'].includes(show.type)){
   const ids=show.externals||{};
   if(/^tt\d+$/.test(ids.imdb))scripted.imdb.push(+ids.imdb.slice(2));
   if(ids.thetvdb>0)scripted.tvdb.push(+ids.thetvdb);
  }
  const row=F.record(show);if(row)rows.set(row.id,row);
 }
}
pages.sort((a,b)=>a-b);
for(const file of files){
 if(!/^(tv|web)_\d{4}-\d\d-\d\d$/.test(file))continue;
 for(const ep of JSON.parse(fs.readFileSync(path.join(dir,file)))){
  const show=ep.show||(ep._embedded||{}).show,row=F.record(show);
  if(!row||!ep.airdate)continue;
  if(!rows.has(row.id))rows.set(row.id,row);
  episodes.push([row.id,ep.airdate,ep.season||0,ep.number||0,ep.type||'',ep.airstamp||'',file.startsWith('tv_')?'air':'web']);
 }
}
const shows=[...rows.values()].sort((a,b)=>a.id-b.id);
for(const a of Object.values(scripted))a.sort((a,b)=>a-b);
const data={scripted,credit:'TVmaze · https://www.tvmaze.com/api · adapted series index · CC BY-SA 4.0 · https://creativecommons.org/licenses/by-sa/4.0/',date,scanned,pages,shows,episodes};
fs.writeFileSync(out,JSON.stringify(data)+'\n');
console.log('Pages',pages.length,'last',pages.at(-1),'records',scanned,'distinct indexed',rows.size,'airings',episodes.length);
for(const crime of [false,true]){
 const hits=shows.filter(r=>crime?r.c:r.r);
 console.log(crime?'True Crime':'Reality TV',hits.length,'languages',new Set(hits.map(x=>x.l).filter(Boolean)).size);
 const providers={};for(const r of hits)for(const p of [r.b,r.w])if(p&&/^(Zeus|BET|VH1|MTV|Bravo|TLC|WE tv|OWN|Investigation Discovery|Oxygen|A&E|REELZ|Court TV)$/i.test(p))providers[p]=(providers[p]||0)+1;
 console.log(JSON.stringify(providers));
 console.log(F.selectRows(hits,episodes,{mode:'Popular',crime},date).matches.slice(0,15).map(r=>r.n).join(' · '));
}
