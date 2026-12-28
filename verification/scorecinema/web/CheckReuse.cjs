'use strict';
// CHROMIUM=/path/to/chromium node CheckReuse.cjs /path/to/M0845 /tmp/check-output
// Model replacement of local artwork at the same URL, across navigations.
// A loopback HTTP fixture deliberately supplies no cache headers or validators.
// No Playwright routing, request interception, cache clear or cache buster.
// This exercises Chromium. It cannot model Android launcher or WebView-specific caches.
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const http=require('node:http');
const {once}=require('node:events');
const {chromium}=require('playwright');

assert(process.argv[2] && process.argv[3], 'Supply the prior source root and temporary output directory.');
const roots=[path.resolve(process.argv[2]),path.resolve(__dirname,'../../..')];
const out=path.resolve(process.argv[3]);
fs.mkdirSync(out,{recursive:true});
const fileMap={
  '/art/compact-owl.webp':'unified/app/src/main/assets/art/compact-owl.webp',
  '/art/profiles/owl.webp':'unified/app/src/main/assets/art/profiles/owl.webp',
  '/NITEOWL-TV-Elite-Platinum.webp':'app/src/main/assets/NITEOWL-TV-Elite-Platinum.webp',
  '/art/mark.webp':'unified/app/src/main/assets/art/mark.webp'
};
const buffers=roots.map(root=>Object.fromEntries(Object.entries(fileMap).map(([url,name])=>[url,fs.readFileSync(path.join(root,name))])));
for(const url of Object.keys(fileMap))assert(!buffers[0][url].equals(buffers[1][url]),url+' unchanged');
let version=0;
const requests=[];
const server=http.createServer((req,res)=>{
  const url=req.url;
  const file=buffers[version][url];
  if(Object.hasOwn(fileMap,url)){
    requests.push([version,url]);
    res.setHeader('Content-Type','image/webp');
    res.end(file);
  }else if(url==='/index.html'){
    res.setHeader('Content-Type','text/html; charset=utf-8');
    res.end('<!doctype html><html><body>'+Object.keys(fileMap).map(key=>'<img src="'+key+'">').join('')+'</body></html>');
  }else {res.statusCode=404;res.end()}
});
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROMIUM||'/usr/bin/chromium',
    args:['--disable-dev-shm-usage','--disable-background-networking','--disable-gpu']});
  try{
    server.listen(0,'127.0.0.1');await once(server,'listening');
    const url='http://127.0.0.1:'+server.address().port+'/index.html';
    const capture=async context=>{
      const page=await context.newPage();
      try{
        await page.goto(url);
        return await page.evaluate(async()=>{
          const digests={};
          for(const image of document.images){
            await image.decode();
            const canvas=document.createElement('canvas');
            canvas.width=image.naturalWidth;canvas.height=image.naturalHeight;
            const ctx=canvas.getContext('2d');
            ctx.drawImage(image,0,0);
            const bytes=ctx.getImageData(0,0,canvas.width,canvas.height).data;
            const hash=await crypto.subtle.digest('SHA-256',bytes);
            digests[new URL(image.src).pathname]=[...new Uint8Array(hash)].map(n=>n.toString(16).padStart(2,'0')).join('');
          }
          return digests;
        });
      }finally{await page.close()}
    };
    const retained=await browser.newContext();
    const previous=await capture(retained);
    version=1;
    const upgraded=await capture(retained);
    const fresh=await capture(await browser.newContext());
    assert.deepEqual(upgraded,fresh);
    for(const url of Object.keys(fileMap))assert.notEqual(upgraded[url],previous[url],url+' retained old pixels');
    const result={chromium:browser.version(),model:'local HTTP, same paths, no response validators or cache directives',requests,previous,upgraded,fresh};
    fs.writeFileSync(path.join(out,'cache-results.json'),JSON.stringify(result,null,2)+'\n');
    console.log('All',Object.keys(fileMap).length,'decoded image hashes after replacement match clean-context 1.0 and differ from M08.4.5.');
  }finally{server.close();await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
