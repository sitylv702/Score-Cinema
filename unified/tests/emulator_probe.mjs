// Set CDP_PORT after forwarding the debug WebView socket. Never inspect add-on URLs or request headers.
import fs from 'node:fs';
const out=process.env.QA_OUTPUT, base='http://127.0.0.1:'+(process.env.CDP_PORT||9333);
const tabs=await (await fetch(base+'/json')).json();
const ws=new WebSocket(tabs[0].webSocketDebuggerUrl); await new Promise((r,j)=>{ws.onopen=r;ws.onerror=j});
let id=0;const jobs=new Map();ws.onmessage=e=>{const d=JSON.parse(e.data);if(d.id&&jobs.has(d.id)){jobs.get(d.id)(d);jobs.delete(d.id)}};
function send(method,params={}){return new Promise(r=>{jobs.set(++id,r);ws.send(JSON.stringify({id,method,params}))})}
async function js(expression){const v=await send('Runtime.evaluate',{expression,awaitPromise:true,returnByValue:true});if(v.result?.exceptionDetails)throw Error(v.result.exceptionDetails.exception?.description||'UI script error');return v.result?.result?.value}
const wait=n=>new Promise(r=>setTimeout(r,n));async function until(s,seconds){for(let n=0;n<seconds;n++){if(await js(s))return true;await wait(1000)}return false}
const result={};function save(){fs.writeFileSync(out+'/smoke.json',JSON.stringify(result,null,2))}
const {execFileSync}=await import('node:child_process');function shot(s){fs.writeFileSync(out+'/'+s+'.png',execFileSync('adb',['exec-out','screencap','-p'],{maxBuffer:16000000}))}
result.userAgent=await js('navigator.userAgent');result.homeReady=await until("!!document.querySelector('.heroText h1')",30);result.hero=await until("!!document.querySelector('.heroText .act')",70);
result.liveTitle=await js("document.querySelector('.heroText h1')?.textContent".replace('?.','&&document.querySelector(\'.heroText h1\').'));await wait(1200);shot('TV-Home');save();
await js("navTo('Streaming Services')");await wait(1200);result.serviceCount=await js("document.querySelectorAll('.services .service').length");result.logoCount=await js("Array.from(document.querySelectorAll('.services img')).filter(i=>i.naturalWidth>0).length");shot('TV-Services');save();
await js("document.querySelector('.services .service').click()");result.netflixPopulated=await until("!!document.querySelector('.heroText .act')",55);shot('TV-Hub');save();
await js("navTo('Settings')");await until("!!document.querySelector('.itemline')",12);result.addonCount=await js("(async()=> (await call('addons')).length)()");await js("pairing()");result.pairing=await until("!!document.querySelector('img.qr')",18);if(result.pairing){
 fs.writeFileSync(out+'/expected-fingerprint',await js("document.querySelector('.code').textContent"));const q=await js("document.querySelector('img.qr').src.split(',')[1]");fs.writeFileSync(out+'/active-qr-private.png',Buffer.from(q,'base64'),{mode:0o600});
 result.fingerprintShown=await js("document.querySelector('.code').textContent.length===95");
 result.phoneConfirmation=await until("!!document.querySelector('#dialog h2')&&document.querySelector('#dialog h2').textContent==='Confirm installation'",50);if(result.phoneConfirmation){await js("Array.from(document.querySelectorAll('#dialog button')).find(b=>b.textContent==='Install add-on').click()");await wait(2000);result.installedAfterApproval=await js("(async()=> (await call('addons')).length>3)()")}
}await js("closeModal()");save();
await js("navTo('Home')");if(await until("!!document.querySelector('.heroText .act')",15)){await js("document.querySelector('.heroText .act:last-child').click()");if(await until("!!Array.from(document.querySelectorAll('.actions button')).find(b=>b.textContent==='Choose Source')",35)){
 result.details=true;await js("Array.from(document.querySelectorAll('button')).find(b=>b.textContent==='♡  Favorite').click()");await js("navTo('Favorites')");result.favoriteCount=await js("document.querySelectorAll('.grid .tile').length");shot('TV-Favorites');}}
save();ws.close();
