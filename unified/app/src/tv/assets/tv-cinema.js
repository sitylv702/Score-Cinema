'use strict';
// Keep the compact TV banner; adapt the artwork instead of enlarging the frame.
// A provider may supply normalized backdropFocus/focalPoint {x,y} coordinates.
function tvArtworkFocus(host,item={}){
 const point=item.backdropFocus||item.focalPoint;
 const valid=point&&Number.isFinite(point.x)&&Number.isFinite(point.y)&&point.x>=0&&point.x<=1&&point.y>=0&&point.y<=1;
 host._tvFocalPoint=valid?{x:point.x,y:point.y}:null;
 const art=host.querySelector('.heroArt');
 if(art&&art.complete)tvPositionArtwork(host,art);
}
function tvPositionArtwork(host,art){
 if(host.classList.contains('titleBackdrop')||host.classList.contains('featuredCarousel'))return;
 host.classList.remove('tvFitArtwork');
 host.style.removeProperty('--tv-art-width');host.style.removeProperty('--tv-art-height');
 const point=host._tvFocalPoint,w=host.clientWidth,h=host.clientHeight;
 host.style.setProperty('--tv-art-x','50%');host.style.setProperty('--tv-art-y','22%');
 if(!point||!w||!h||!art.naturalWidth||!art.naturalHeight)return;
 const iw=art.naturalWidth,ih=art.naturalHeight;
 const scale=Math.max(w/iw,h/ih),rw=iw*scale,rh=ih*scale;
 const offset=(size,rendered,focus)=>rendered<=size?50:100*Math.max(0,Math.min(1,(rendered*focus-size/2)/(rendered-size)));
 host.style.setProperty('--tv-art-x',offset(w,rw,point.x)+'%');
 host.style.setProperty('--tv-art-y',offset(h,rh,point.y)+'%');
}
cinematicBanner=function(host,label){
 host.classList.add('hero');if(!host.classList.contains('detailHero'))host.tabIndex=0;else host.removeAttribute('tabindex');host.setAttribute('role','region');host.setAttribute('aria-label',label);
 const veil=el('div','heroVeil');add(host,veil);
 let serial=0,displayed=null,displayedUrl='',lastRequest='',pending=null;
 function reset(){
  if(displayed)displayed.remove();displayed=null;displayedUrl='';pending=null;
  host.classList.remove('hasBackdrop','tvFitArtwork');
  for(const name of ['--tv-hero-image','--tv-art-width','--tv-art-height'])host.style.removeProperty(name);
 }
 return function show(candidates,item){
  if(item)tvArtworkFocus(host,item);
  const urls=Array.from(new Set(candidates.map(url).filter(Boolean))),request=JSON.stringify(urls);
  if(request===lastRequest)return;lastRequest=request;
  const revision=++serial;
  if(pending){pending.onload=pending.onerror=null;pending.removeAttribute('src');pending=null;}
  function next(){
   if(revision!==serial)return;
   const src=urls.shift();if(!src){reset();return;}
   if(src===displayedUrl)return;
   const art=el('img','heroArt');pending=art;art.alt='';art.referrerPolicy='no-referrer';art.decoding='async';art.fetchPriority='high';
   art.onload=()=>{
    if(revision!==serial)return;
    if(art.naturalWidth/art.naturalHeight<1.45){next();return;}
    if(displayed)displayed.remove();host.insertBefore(art,veil);
    displayed=art;displayedUrl=src;pending=null;
    host.style.setProperty('--tv-hero-image','url('+JSON.stringify(src)+')');
    host.classList.add('hasBackdrop');tvPositionArtwork(host,art);
   };
   art.onerror=next;art.src=src;
  }
  next();
 };
};
const tvOriginalHero=hero;
hero=function(host,item,...rest){tvArtworkFocus(host,item);return tvOriginalHero(host,item,...rest);};
window.addEventListener('resize',()=>{
 for(const host of document.querySelectorAll('.hero.hasBackdrop:not(.featuredCarousel)')){
  const art=host.querySelector('.heroArt');if(art)tvPositionArtwork(host,art);
 }
},{passive:true});
