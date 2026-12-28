// Behavioral tests use the production bridge and identity helpers, no network or credentials.
'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const base=path.resolve(__dirname,'../../unified/app/src');
function bridge(flavor){
 const source=fs.readFileSync(path.join(base,flavor,'assets/shell.js'),'utf8');
 const code=source.slice(source.indexOf('// Coalesce only reads.'),source.indexOf('\nfunction read('));
 const sent=[],cancelled=[],timers=new Map();let clock=0;
 const c={console,AbortController,Map,Set,JSON,Error,window:{},document:{hidden:false},setTimeout:(fn,ms)=>{timers.set(++clock,{fn,ms});return clock},clearTimeout:n=>timers.delete(n),Niteowl:{cancel:(token,n)=>cancelled.push(n)},send:(n,op,args)=>sent.push({n,op,args})};
 vm.createContext(c);vm.runInContext("const requests=new Map();let seq=0,browseSuspended=false,route=null;const pageToken='test';const Owl={call:send};"+code+'\nfunction pauseDeferred(){}\n'+source.match(/function disposeRoute\(r\)\{[^\n]+/)[0],c);
 return {c,sent,cancelled,timers,call:(op,a,o)=>c.call(op,a,o),reply:(id,value)=>c.window.onReply(id,{ok:true,value})};
}
async function testBridge(flavor){
 const b=bridge(flavor),a=b.call('catalog',{type:'movie',id:'popular'}),c=b.call('catalog',{id:'popular',type:'movie'});assert.equal(b.sent.length,1,'identical reads coalesce independent of argument order');
 b.reply(b.sent[0].n,{items:[{id:'tt1'}]});const [one,two]=await Promise.all([a,c]);one.items[0].id='changed';assert.equal(two.items[0].id,'tt1','read consumers cannot mutate each other');assert.equal(b.timers.size,0);
 const m1=b.call('providerSave',{id:'tmdb'}),m2=b.call('providerSave',{id:'tmdb'});assert.equal(b.sent.length,3,'writes are never coalesced');b.reply(b.sent[1].n,true);b.reply(b.sent[2].n,true);await Promise.all([m1,m2]);
 const ac=new AbortController(),bc=new AbortController(),x=b.call('lookup',{query:'A'},{signal:ac.signal}),y=b.call('lookup',{query:'A'},{signal:bc.signal});const caught=x.catch(e=>e.name);ac.abort();assert.equal(await caught,'AbortError');assert.equal(b.cancelled.length,0,'one subscriber cannot cancel another');b.reply(b.sent[3].n,{items:[]});await y;
 const only=new AbortController(),p=b.call('lookup',{query:'B'},{signal:only.signal}).catch(e=>e.name);only.abort();assert.equal(await p,'AbortError');assert.equal(b.cancelled.length,1);assert.equal(b.timers.size,0);
 const timed=b.call('catalog',{id:'timeout'}).catch(e=>e.name);const deadline=Array.from(b.timers.values())[0];deadline.fn();assert.equal(await timed,'TimeoutError');assert.equal(b.cancelled.length,2);assert.equal(b.timers.size,0,'timed-out reads release listener state');
 const pause=b.call('catalog',{id:'resume'});const old=b.sent.at(-1).n;vm.runInContext('browseSuspended=true',b.c);b.c.window.onReply(old,{ok:false,paused:true,error:'Browsing paused'});assert.equal(b.timers.size,0,'background has no running request timer');vm.runInContext('browseSuspended=false;resumeReadJobs()',b.c);const next=b.sent.at(-1).n;assert.notEqual(next,old);b.reply(old,{ignored:true});b.reply(next,{resumed:true});assert.equal((await pause).resumed,true);assert.equal(b.timers.size,0);
 const beforeHidden=b.sent.length;vm.runInContext('browseSuspended=true',b.c);const queued=b.call('lookup',{query:'hidden'});assert.equal(b.sent.length,beforeHidden,'background metadata is deferred');const local=b.call('profileState');b.reply(b.sent.at(-1).n,{});await local;vm.runInContext('browseSuspended=false;resumeReadJobs()',b.c);b.reply(b.sent.at(-1).n,{items:[]});await queued;
 vm.runInContext('globalThis.ownerOne={};globalThis.ownerTwo={};route=ownerOne',b.c);const own1=b.call('catalog',{id:'owners'}).catch(e=>e.name);vm.runInContext('route=ownerTwo',b.c);const own2=b.call('catalog',{id:'owners'});const ownerRequest=b.sent.at(-1).n;const cancelsBefore=b.cancelled.length;vm.runInContext('disposeRoute(ownerOne)',b.c);assert.equal(await own1,'AbortError');assert.equal(b.cancelled.length,cancelsBefore,'disposing one route preserves the other reader');b.reply(ownerRequest,{items:[]});await own2;
 console.log(flavor+': bridge coalescing, write isolation, cancellation, timeout, background resume/defer, route ownership passed');
}
function testIdentity(flavor){
 const text=fs.readFileSync(path.join(base,flavor,'assets/premium.js'),'utf8');const c={Map,Set,Array,String};vm.createContext(c);vm.runInContext(text.slice(text.indexOf('function titleRefs('),text.indexOf('\nfunction member(')),c);
 const distinct=c.distinctTitles([{type:'movie',id:'tmdb:3',tmdb:3},{type:'movie',id:'tt7',playId:'tt7'},{type:'movie',id:'tmdb:3',playId:'tt7',tmdb:3},{type:'series',id:'tt7'}]);assert.equal(distinct.length,2,'cross-provider bridge merges aliases but not movies with series');
 assert.equal(c.distinctTitles([{type:'movie',id:17,owner:'one'},{type:'movie',id:17,owner:'two'}]).length,2,'unqualified numeric provider IDs must not collide');
 const rows=[];for(let n=0;n<12000;n++){rows.push({type:'movie',id:'tt'+n,tmdb:n+1});rows.push({type:'movie',id:'tmdb:'+(n+1),tmdb:n+1})}assert.equal(c.distinctTitles(rows).length,12000,'large paginated catalogs deduplicate without a title cap');
 console.log(flavor+': canonical title identity and 24,000-row deduplication passed');
}
(async()=>{for(const flavor of ['main','tv']){await testBridge(flavor);testIdentity(flavor)}})().catch(e=>{console.error(e);process.exitCode=1});
