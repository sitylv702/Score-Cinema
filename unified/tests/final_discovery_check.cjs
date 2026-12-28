// Exercise the frontend's actual date and provider planning functions without a Trakt session.
const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict'),path=require('node:path');
const assets=path.join(__dirname,'../app/src/main/assets');
const context=vm.createContext({Date,Intl,Set,Map,pacificDay:()=> '2026-12-07',followed:()=>[{id:'tt001',type:'series'}],sameTitle:(a,b)=>a.id===b.id,optEnglish:r=>r.language==='English'});
for(const file of ['release-calendar.js','explore.js'])vm.runInContext(fs.readFileSync(path.join(assets,file),'utf8'),context);
const run=expr=>JSON.parse(JSON.stringify(vm.runInContext(expr,context)));
assert.deepEqual(run("rangeFor('Next week','2026-12-07')"),['2026-12-14','2026-12-20']);
assert.deepEqual(run("rangeFor('Next month','2026-12-07')"),['2027-01-01','2027-01-31']);
assert.equal(run("adjacentMonth('2028-01-31',1)"),'2028-02-29');
assert.equal(run("addDays('2026-03-08',1)"),'2026-03-09');
const candidate={eventId:'fixture',day:'2026-12-08',item:{type:'series',id:'tt001',language:'English'},service:'netflix',kinds:['Episode','Season premiere']};
context.sample=candidate;
assert.equal(run("matchesRelease(sample,{kind:'Season premiere',mine:true,service:'netflix',english:true})"),true);
assert.equal(run("matchesRelease(sample,{kind:'Series finale'})"),false);
assert.equal(run("matchesRelease(sample,{service:'zeus'})"),false);
assert.equal(run("sourceFor('cinema',{service:'netflix'})"),false);
context.catalogs=[{id:'top',owner:'cinema',label:'Popular',extra:[{name:'genre',options:['Reality-TV','Documentary']},{name:'skip'}]},{id:'year',owner:'cinema',label:'New Releases',extra:[{name:'genre',isRequired:true,options:['2026','2025','2019','2017']}]},{id:'award',owner:'instance-a',label:'A · Award Winners',extra:[]},{id:'award',owner:'instance-b',label:'B · Award Winners',extra:[]}];
assert.deepEqual(run("catalogPlan(catalogs,'Award winners',2026,'').map(j=>j.owner)"),['instance-a','instance-b']);
for(const m of ['Popular','Documentaries','Reality TV','Most anticipated','Coming soon','English only','A–Z'])
 assert.ok(run("catalogPlan(catalogs,"+JSON.stringify(m)+",2026,'Documentary').length")>0,m);
assert.equal(run("catalogPlan(catalogs,'Leaving soon',2026,'').length"),0);
assert.equal(run("catalogPlan(catalogs,'Decade',2010,'').filter(j=>j.label==='New Releases').length"),2);
console.log('Passed independent discovery, calendar ranges, leap day, My Shows and service filters.');

