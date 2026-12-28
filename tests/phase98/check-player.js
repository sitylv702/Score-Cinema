const fs=require('fs'),vm=require('vm'),assert=require('assert/strict');
const script=fs.readFileSync('app/src/main/java/com/niteowltv/player/HighlightPlayerActivity.kt','utf8').match(/<script>([\s\S]*?)<\/script>/)[1].replace('$start','0').replace('$id','abcdefghijk').replace('$origin','https://com.niteowltv.player');
let state=-1,time=0,cfg=null;
const ctx={document:{body:{style:{}}},YT:{Player:class{
 constructor(_id,config){cfg=config}
 playVideo(){state=1} pauseVideo(){state=2} seekTo(t){time=t}
 getPlayerState(){return state} getCurrentTime(){return time} getDuration(){return 145}
}}};
vm.createContext(ctx);vm.runInContext(script,ctx);
ctx.onYouTubeIframeAPIReady();cfg.events.onReady({target:ctx.player});
assert.equal(state,1);ctx.toggleVideo();assert.equal(state,2);ctx.toggleVideo();assert.equal(state,1);
ctx.moveVideo(10);assert.equal(time,10);ctx.moveVideo(-50);assert.equal(time,0);ctx.moveVideo(300);assert.equal(time,145);
assert.deepEqual(Array.from(ctx.snapshot()),[true,145,145,1,0]);
for(const code of [100,101,150,153]){cfg.events.onError({data:code});assert.equal(ctx.snapshot()[4],code);assert.equal(ctx.document.body.style.opacity,"0")}
console.log('Publisher API callbacks: play, pause, forward/backward seek bounds, duration, progress and error codes 100/101/150/153 passed with controlled player.');
