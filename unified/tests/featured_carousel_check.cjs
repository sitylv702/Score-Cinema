const fs=require('node:fs'),vm=require('node:vm'),assert=require('node:assert/strict');
const js=fs.readFileSync('app/src/main/assets/featured.js','utf8')+'\nfeaturedBackdrop=()=>Object.assign(()=>{},{dispose(){}});';
let timerCounter=0,timers=new Map(),clock=0,resolveFull;
let menuOpen=false;const listeners={};const doc={hidden:false,activeElement:null,addEventListener(k,fn){listeners[k]=fn},removeEventListener(k){delete listeners[k]}};
class Node{
 constructor(tag,cls,txt){this.tag=tag;this.className=cls;this.textContent=txt||'';this.children=[];this.attrs={};this.events={};this.isConnected=true;this.hidden=false;this.classes=new Set();this.classList={add:x=>this.classes.add(x),remove:x=>this.classes.delete(x),toggle:(x,b)=>b?this.classes.add(x):this.classes.delete(x)}}
 appendChild(x){if(x){this.children.push(x);x.parent=this}return x}
 contains(x){return x===this||this.children.some(c=>c.contains(x))}
 setAttribute(k,v){this.attrs[k]=v}removeAttribute(k){delete this.attrs[k]}
 addEventListener(k,cb){(this.events[k]||(this.events[k]=[])).push(cb)}
 fire(k,data={}){for(const cb of this.events[k]||[])cb({target:this,preventDefault(){},stopPropagation(){},...data})}
}
const el=(tag,c,t)=>new Node(tag,c,t),add=(p,...xs)=>{xs.forEach(x=>p.appendChild(x));return p};
const rows=p=>['1','2','3'].map(n=>({eventId:p+n,item:{name:p+n,type:'movie',id:p+n},day:'2026-12-08',kinds:[]}));
const scheduled=(fn,delay)=>{timers.set(++timerCounter,{fn,when:clock+delay});return timerCounter};
function advance(ms){const end=clock+ms;while(true){const next=Array.from(timers.entries()).sort((a,b)=>a[1].when-b[1].when)[0];if(!next||next[1].when>end)break;clock=next[1].when;timers.delete(next[0]);next[1].fn()}clock=end}
const host=el('div'),view={};
const scope={releaseItem:v=>v.item,navigationOpen:()=>menuOpen,document:doc,window:{matchMedia:()=>({matches:false})},setTimeout:scheduled,clearTimeout:id=>timers.delete(id),setInterval:()=>0,clearInterval(){},Map,Set,Image:class{},MutationObserver:class{observe(){} disconnect(){}},el,add,btn:(s,fn,cls)=>{const x=el('button',cls,s);x.onclick=fn;return x},clear:p=>p.children=[],Owl:{tv:()=>true},lineup:[],networks:[],member:()=>false,shade:{hidden:true},url:()=>'',dateLabel:s=>s,pacificDay:()=> '2026-12-07',okFocus:n=>doc.activeElement=n,call:async op=>{if(op==='featuredSnapshot')return {items:rows('Old'),fresh:false};if(op==='featured')return new Promise(r=>resolveFull=r);if(op==='addons')return [];if(op==='meta')return {};throw Error(op)}};
vm.createContext(scope);vm.runInContext(js,scope);
(async()=>{scope.featuredCarousel(host,view);await new Promise(r=>setImmediate(r));
 doc.activeElement=host;host.fire('focusin');host.fire('keydown',{key:'ArrowRight'});const after=host.attrs['aria-label'];assert.equal(after,'Featured · Old2');
 resolveFull({items:rows('New')});await new Promise(r=>setImmediate(r));advance(8400);assert.equal(host.attrs['aria-label'],after);
 doc.activeElement=el('button');host.fire('focusout');advance(0);assert.equal(host.attrs['aria-label'],'Featured · New1');
 advance(7999);assert.equal(host.attrs['aria-label'],'Featured · New1');advance(1);assert.equal(host.attrs['aria-label'],'Featured · New2');
 advance(7999);menuOpen=true;listeners['niteowl-navigation']();advance(17000);assert.equal(host.attrs['aria-label'],'Featured · New2');
 menuOpen=false;listeners['niteowl-navigation']();advance(7999);assert.equal(host.attrs['aria-label'],'Featured · New2');advance(1);assert.equal(host.attrs['aria-label'],'Featured · New3');
 console.log('PASS: navigation pauses rotation and closing starts a full eight-second interval.');
 console.log('PASS: focused remote selection survives a daily feed replacement and eight seconds; blurred carousel rotates at exactly 8000 ms.');
})().catch(e=>{console.error(e);process.exitCode=1});

