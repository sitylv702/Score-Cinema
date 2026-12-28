const fs = require('node:fs');
const vm = require('node:vm');
const assert = require('node:assert/strict');
const app = vm.createContext({});
vm.runInContext(fs.readFileSync('app/src/main/assets/playback.js','utf8'),app);
const episodes=[
  {id:'tvmaze:100',mazeEpisode:100,season:17,episode:19,title:'Reunion Part 2',released:'2026-08-16'},
  {id:'tvmaze:101',mazeEpisode:101,season:17,episode:20,title:'Reunion Part 3',released:'2026-08-23'}
];
const event={item:{id:'maze:597',type:'series'},eventId:'maze:101',sourceDay:'2026-08-23',day:'2026-08-22',title:'Reunion Part 3',season:17,number:20};
const requested=app.releaseItem(event);
assert.equal(requested.episodeDate,'2026-08-23');
assert.equal(app.selectEpisode(requested,episodes).id,'tvmaze:101');
assert.equal(app.selectEpisode({...requested,episodeId:'maze:102'},episodes),null);
assert.equal(app.selectEpisode({...requested,episodeDate:'2026-08-16'},episodes),null);
const daily={season:2026,episode:11,released:'2026-09-04',title:'Fall edition',id:'one'};
assert.equal(app.selectEpisode({episodeDate:daily.released,episodeTitle:'Fall edition'},[daily]).id,'one');
assert.equal(app.selectEpisode({episodeDate:daily.released,episodeTitle:'Fall edition'},[daily,{...daily,id:'two'}]),null);
const queue=app.episodeQueue([daily,{...daily,id:'two',episode:12}]);assert.ok(queue.every(v=>v.uniqueDay===false));
assert.equal(app.episodeQueue(episodes)[0].uniqueDay,true);
console.log('Passed broadcast day, provider episode IDs, multi-part reunion, date conflicts and ambiguous daily selections.');

