const fs=require('node:fs');
const path=require('node:path');
const vm=require('node:vm');
const assert=require('node:assert/strict');
const dir=path.resolve(__dirname,'../app/src/main/assets');
const load=name=>fs.readFileSync(path.join(dir,name),'utf8');
const networks=JSON.parse(load('networks.json'));
const services=JSON.parse(load('services.json')).services;
assert.deepEqual(services.map(s=>s.label),['Netflix','Prime Video','Disney+','HBO Max','Apple TV+','Paramount+','Peacock','STARZ','Discovery+']);
for(const name of ['VH1','A&E','History','National Geographic','ESPN','HBO','Discovery Channel']){
 assert(networks.some(n=>n.label===name));assert(!services.some(s=>s.label===name));
}
assert.equal(networks.length,35);
assert.equal(new Set(networks.map(n=>n.maze)).size,35);
assert.equal(new Set(networks.map(n=>n.logo)).size,35);
assert(networks.every(n=>n.id==='network-'+n.maze&&n.categories.length&&new URL(n.logo).protocol==='https:'));
const ctx=vm.createContext({});
vm.runInContext(load('networks.js'),ctx);
for(const a of ['AMC','BET','ABC','HBO']){
 const n=networks.find(n=>n.label===a);
 assert(ctx.qualifiedNetworkCatalog({name:a+' Originals'},n));
 assert(!ctx.qualifiedNetworkCatalog({name:a+'+ Originals'},n));
 assert(!ctx.qualifiedNetworkCatalog({name:a+' Max Originals'},n));
}
assert.equal(networks.filter(n=>n.categories.includes('Broadcast')).length,5);
assert(load('shell.js').includes("['Streaming Services','▦'],['TV Networks','▤']"));
assert(load('featured.js').includes('8000)'));
assert(load('release-calendar.js').includes('state.network!==v.network'));
console.log('Passed 9 streaming services, 35 distinct affiliations and artwork references, broadcast grouping, exact catalog qualifiers, navigation and calendar wiring.');

