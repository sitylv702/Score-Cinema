// Run production navigation/date/calendar code with deterministic bridge and DOM stubs.
// This is behavioral coverage, not rendered layout or Android device validation.
const assert=require('node:assert/strict'),fs=require('node:fs'),path=require('node:path'),vm=require('node:vm');
const root=path.resolve(__dirname,'../..');
const read=name=>fs.readFileSync(path.join(root,name),'utf8');
const shared='unified/app/src/main/assets/',tv='unified/app/src/tv/assets/';
function fn(source,name){
 const start=source.indexOf('function '+name+'(');assert(start>=0,name);
 const from=source.indexOf('{',start);let depth=0,quote='',escape=false;
 for(let i=from;i<source.length;i++){
  const c=source[i];
  if(quote){if(escape)escape=false;else if(c==='\\')escape=true;else if(c===quote)quote='';continue}
  if(c==='"'||c==="'"||c==='`'){quote=c;continue}
  if(c==='{')depth++;if(c==='}'&&!--depth)return source.slice(start,i+1);
 }
 throw Error('Unclosed function '+name);
}
let passed=0;
function check(name,work){return Promise.resolve().then(work).then(()=>{passed++;console.log('PASS: '+name)})}
const tick=()=>new Promise(resolve=>setImmediate(resolve));

function fixture(options={}){
 let now=Date.parse('2027-03-14T07:30:00Z');
 class Clock extends Date {constructor(...args){super(...(args.length?args:[now]))}static now(){return now}}
 const doc={hidden:false,activeElement:null,events:new Map(),addEventListener(name,f){this.events.set(name,f)},removeEventListener(name,f){if(this.events.get(name)===f)this.events.delete(name)}};
 class Element{
  constructor(tag,classes='',text=''){
   this.tagName=tag.toUpperCase();this.className=classes;this._text=text;this.children=[];this.attrs={};this.dataset={};this.hidden=false;this.parentNode=null;this.disabled=false;
   this.classList={add:(...names)=>{this.className=Array.from(new Set(this.className.split(' ').filter(Boolean).concat(names))).join(' ')},
    contains:name=>this.className.split(' ').includes(name),remove:(...names)=>{this.className=this.className.split(' ').filter(n=>!names.includes(n)).join(' ')},
    toggle:(name,on)=>{const active=on===undefined?!this.classList.contains(name):on;this.classList[active?'add':'remove'](name);return active}};
  }
  get isConnected(){return this===doc.body||!!(this.parentNode&&this.parentNode.isConnected)}
  get firstChild(){return this.children[0]||null}
  get nextSibling(){if(!this.parentNode)return null;return this.parentNode.children[this.parentNode.children.indexOf(this)+1]||null}
  get textContent(){return this._text+this.children.map(n=>n.textContent).join('')}
  set textContent(value){for(const n of [...this.children])n.remove();this._text=String(value)}
  contains(node){return this===node||this.children.some(n=>n.contains(node))}
  appendChild(node){return this.insertBefore(node,null)}
  insertBefore(node,reference){
   if(node===reference)return node;
   if(node.parentNode){const parent=node.parentNode;parent.children.splice(parent.children.indexOf(node),1)}
   const at=reference?this.children.indexOf(reference):this.children.length;assert(at>=0);
   this.children.splice(at,0,node);node.parentNode=this;return node;
  }
  remove(){if(!this.parentNode)return;if(this.contains(doc.activeElement))doc.activeElement=doc.body;const p=this.parentNode;p.children.splice(p.children.indexOf(this),1);this.parentNode=null}
  setAttribute(name,value){this.attrs[name]=String(value)}
  getAttribute(name){return this.attrs[name]??null}
  removeAttribute(name){delete this.attrs[name]}
  focus(){doc.activeElement=this}
 }
 doc.body=new Element('body');doc.activeElement=doc.body;
 const win={events:new Map(),addEventListener(name,f){this.events.set(name,f)},removeEventListener(name,f){if(this.events.get(name)===f)this.events.delete(name)}};
 const el=(tag,cls,text)=>new Element(tag,cls,text),add=(p,...nodes)=>{for(const n of nodes)if(n)p.appendChild(n);return p};
 const calls=[],images=[],opened=[],host=add(doc.body,el('main')).firstChild,route={};
 const context={console,Map,Set,Date:Clock,Intl,AbortController,document:doc,window:win,Owl:{tv:()=>true},el,add,
  btn:(label,action,cls='act')=>{const node=el('button',cls,label);node.onclick=action;return node},
  formInput:(label,value)=>{const node=el('input');node.value=value;node.setAttribute('aria-label',label);return node},
  img:(src,alt,cls='')=>{if(!src)return null;images.push({src,cls});const node=el('img',cls);node.src=src;return node},
  clear:node=>{for(const child of [...node.children])child.remove()},pauseDeferred:()=>{},
  okFocus:node=>{if(node&&node.isConnected)node.focus()},url:src=>typeof src==='string'&&src.startsWith('https://')?src:'',
  openPage:(name,args)=>opened.push({name,args}),
  call:async(op,args,extra)=>{calls.push({op,args,signal:extra.signal});return options.call?options.call(op,args,extra):response(args,[])},
 };
 vm.createContext(context);
 vm.runInContext(fn(read(shared+'programming.js'),'pacificDay'),context);
 for(const name of ['dayDate','isoDay','addDays','dateLabel','eventTime'])vm.runInContext(fn(read(shared+'release-calendar.js'),name),context);
 vm.runInContext(read(shared+'trakt-calendar.js'),context);
 const descendants=node=>[node,...node.children.flatMap(descendants)];
 const all=cls=>descendants(host).filter(n=>n.classList.contains(cls));
 const button=label=>descendants(host).find(n=>n.tagName==='BUTTON'&&(n.getAttribute('aria-label')===label||n.textContent===label));
 return {context,host,route,doc,win,calls,images,opened,all,button,now:value=>{now=Date.parse(value)},mount:()=>context.traktCalendar(host,route)};
}
function response(args,items,extra={}){return {connected:true,account:'viewer-a',accountName:'Viewer A',day:args.day,days:args.days,timeZone:'America/Los_Angeles',items,savedAt:1000,fresh:true,stale:false,refreshing:false,retryAt:0,...extra}}
function episode(day,name='Example show',extra={}){return {eventId:'episode:1',day,at:Date.parse(day+'T19:00:00Z'),season:2,number:3,title:'Third episode',item:{id:'tt123',type:'series',name,poster:'https://fixture.test/poster.png'},watchedState:'unknown',...extra}}

async function main(){
 await check('both production menus use the requested order without losing remaining entries',()=>{
  const expected=['Home','Search','Trakt','Continue Watching','Movies','TV Shows','Reality TV','True Crime','Release Calendar','Streaming Services','TV Networks','Favorites','Settings','Profiles'];
  for(const prefix of [shared,tv]){
   const source=read(prefix+'shell.js'),literal=source.match(/sections=(\[.*\]);/)[1];
   assert.deepEqual(JSON.parse(JSON.stringify(vm.runInNewContext(literal))).map(v=>v[0]),expected);
  }
 });
 await check('actual TV Back opens the drawer, then exits to native Home; modal handling retained',()=>{
  const context={drawerReturn:null,previousContent:null,pendingPage:null,browsingRail:false,profileGate:false,route:{name:'Home'},stack:[],closeModal:()=>false,
   Owl:{tv:()=>true},notifyNavigation:()=>{},focus:node=>{context.document.activeElement=node;return !!node},menu:{setAttribute:()=>{}}};
  const target={},navButton={},classes=new Set();context.document={activeElement:target,body:{classList:{contains:n=>classes.has(n),toggle:(n,on)=>on?classes.add(n):classes.delete(n)}}};
  context.main={contains:n=>n===target};context.nav={querySelector:()=>navButton};
  vm.createContext(context);vm.runInContext(fn(read(tv+'tv-remote.js'),'drawer'),context);
  context.tvRemote={back:()=>false};context.setDrawer=context.drawer;
  vm.runInContext(fn(read(tv+'shell.js'),'back'),context);
  assert.equal(context.back(),true);assert(classes.has('drawer'));assert.equal(context.document.activeElement,navButton);
  assert.equal(context.back(),false);assert(classes.has('drawer'));
  context.setDrawer(false);assert.equal(context.document.activeElement,target);
  context.route={name:'Settings'};assert.equal(context.back(),true);assert.equal(context.back(),false);context.setDrawer(false);assert.equal(context.document.activeElement,target);
  context.browsingRail=true;assert.equal(context.back(),false);context.browsingRail=false;
  context.tvRemote.back=()=>true;assert.equal(context.back(),true);assert(!classes.has('drawer'));
  context.tvRemote.back=()=>false;context.closeModal=()=>true;assert.equal(context.back(),true);assert(!classes.has('drawer'));
 });
 await check('mobile closed-Home Back retains its original unhandled result',()=>{
  const context={closeModal:()=>false,document:{body:{classList:{contains:()=>false}}},profileGate:false,stack:[],route:{name:'Home'}};
  vm.createContext(context);vm.runInContext(fn(read(shared+'shell.js'),'back'),context);assert.equal(context.back(),false);
 });
 await check('Pacific dates and real airtimes remain correct across both DST boundaries',()=>{
  const f=fixture();assert.equal(f.context.pacificDay(),'2027-03-13');
  assert.equal(f.context.traktCalendarWindow('Upcoming').day,'2027-03-14');
  assert.equal(f.context.addDays('2027-03-14',1),'2027-03-15');
  assert.equal(f.context.addDays('2027-11-07',-1),'2027-11-06');
  f.now('2027-03-14T10:30:00Z');assert.equal(f.context.traktCalendarWindow('Today').day,'2027-03-14');
  assert.match(f.context.eventTime({at:Date.parse('2027-03-14T09:30:00Z')}),/1:30.*PST/);
  assert.match(f.context.eventTime({at:Date.parse('2027-03-14T10:30:00Z')}),/3:30.*PDT/);
  assert.match(f.context.eventTime({at:Date.parse('2027-11-07T08:30:00Z')}),/1:30.*PDT/);
  assert.match(f.context.eventTime({at:Date.parse('2027-11-07T09:30:00Z')}),/1:30.*PST/);
  assert.equal(f.context.traktCalendarDay('2027-02-30'),false);
 });
 await check('only valid returned episodes inside the requested window appear',()=>{
  const f=fixture(),day='2027-03-13',row=episode(day);
  const data=[row,{...row,title:'Updated title'},episode('2027-03-12','Outside',{eventId:'outside'}),{...row,eventId:'film',item:{type:'movie',name:'Film'}},{...row,eventId:'bad',day:'2027-02-30'}];
  const actual=f.context.traktCalendarEvents(data,{day,days:1});assert.equal(actual.length,1);assert.equal(actual[0].title,'Updated title');
 });
 await check('cached rows display before refresh and retain their focused DOM node',async()=>{
  let finish;
  const f=fixture({call:(op,args)=>op==='traktCalendarRead'?response(args,[episode(args.day)],{fresh:false,stale:true}):new Promise(resolve=>finish=()=>resolve(response(args,[episode(args.day,'Updated show',{watchedState:'watched'})])))});
  f.mount();await tick();const row=f.all('traktCalendarEntry')[0];assert(row);row.focus();assert.equal(f.calls.length,2);assert.equal(f.images[0].cls,'');
  finish();await tick();assert.equal(f.all('traktCalendarEntry')[0],row);assert.equal(f.doc.activeElement,row);assert.match(row.textContent,/Updated show/);assert.match(row.textContent,/Watched/);
  row.onclick();assert.equal(f.opened[0].name,'Details');assert.equal(f.opened[0].args.item.episodeSeason,2);assert.equal(f.opened[0].args.item.episodeNumber,3);assert.equal(f.opened[0].args.item.episodeId,undefined);
 });
 await check('date changes cancel old work and ignore a deliberately late old reply',async()=>{
  let finish;
  const f=fixture({call:(op,args)=>op==='traktCalendarRead'?response(args,[episode(args.day,args.day)],{fresh:args.day!=='2027-03-13'}):new Promise(resolve=>finish=()=>resolve(response(args,[episode(args.day,'Obsolete')])))});
  f.mount();await tick();const old=f.calls[1];f.button('Next calendar period').onclick();await tick();assert.equal(old.signal.aborted,true);
  finish();await tick();assert.equal(f.all('traktCalendarEntry').length,1);assert.match(f.all('traktCalendarEntry')[0].textContent,/2027-03-14/);assert.doesNotMatch(f.host.textContent,/Obsolete/);
 });
 await check('failed refresh preserves saved rows and unknown progress is never called unwatched',async()=>{
  const f=fixture({call:(op,args)=>op==='traktCalendarRead'?response(args,[episode(args.day)],{fresh:false,stale:true}):Promise.reject(Error('Trakt is temporarily unavailable.'))});
  f.mount();await tick();assert.equal(f.all('traktCalendarEntry').length,1);assert.match(f.all('traktCalendarStatus')[0].textContent,/temporarily unavailable/);
  assert.equal(f.all('traktCalendarWatched')[0].textContent,'Watch status unavailable');
 });
 await check('successful empty response removes older saved rows without inventing an episode',async()=>{
  const f=fixture({call:(op,args)=>op==='traktCalendarRead'?response(args,[episode(args.day)],{fresh:false}):response(args,[])});
  f.mount();await tick();assert.equal(f.all('traktCalendarEntry').length,0);assert.match(f.host.textContent,/No episodes on this date/);
 });
 await check('disconnected response removes private rows and performs no network refresh',async()=>{
  const f=fixture({call:(op,args)=>response(args,[episode(args.day,'Private title')],{connected:false,account:'',fresh:false})});
  f.mount();await tick();assert.equal(f.calls.length,1);assert.equal(f.all('traktCalendarEntry').length,0);assert.doesNotMatch(f.host.textContent,/Private title/);assert(f.button('Connect Trakt'));
 });
 await check('account replacement and disconnect remove the earlier account display',async()=>{
  let account='viewer-a',connected=true;
  const f=fixture({call:(op,args)=>response(args,[episode(args.day,account,{watchedState:account==='viewer-a'?'watched':'unknown'})],{account,accountName:account,connected})});
  f.mount();await tick();assert.match(f.host.textContent,/viewer-a/);
  account='viewer-b';f.button('Refresh Trakt calendar').onclick();await tick();assert.doesNotMatch(f.host.textContent,/viewer-a/);assert.match(f.host.textContent,/viewer-b/);
  assert.equal(f.all('traktCalendarWatched')[0].textContent,'Watch status unavailable');
  connected=false;f.button('Refresh Trakt calendar').onclick();await tick();assert.equal(f.all('traktCalendarEntry').length,0);assert.doesNotMatch(f.host.textContent,/viewer-b/);
 });
 await check('repeated Refresh activation starts only one pending refresh',async()=>{
  let finish;
  const f=fixture({call:(op,args)=>op==='traktCalendarRead'?response(args,[episode(args.day)]):new Promise(resolve=>finish=()=>resolve(response(args,[episode(args.day)])))});
  f.mount();await tick();f.button('Refresh Trakt calendar').onclick();f.button('Refresh Trakt calendar').onclick();await tick();
  assert.equal(f.calls.filter(v=>v.op==='traktCalendarRefresh').length,1);finish();await tick();assert.equal(f.button('Refresh Trakt calendar').getAttribute('aria-busy'),'false');
 });
 await check('refresh rolls relative periods across Pacific midnight and preserves an explicit selected date',async()=>{
  const f=fixture({call:(op,args)=>response(args,[episode(args.day,args.day)])});
  f.mount();await tick();assert.equal(f.calls.at(-1).args.day,'2027-03-13');
  f.now('2027-03-14T08:30:00Z');f.button('Refresh Trakt calendar').onclick();await tick();
  assert.equal(f.calls.at(-1).args.day,'2027-03-14');
  f.button('Show upcoming in Trakt calendar').onclick();await tick();assert.equal(f.calls.at(-1).args.day,'2027-03-15');
  f.now('2027-03-15T08:30:00Z');f.button('Refresh Trakt calendar').onclick();await tick();
  assert.equal(f.calls.at(-1).args.day,'2027-03-16');
  f.button('Show previous in Trakt calendar').onclick();await tick();assert.equal(f.calls.at(-1).args.day,'2027-03-08');
  f.now('2027-03-16T08:30:00Z');f.button('Refresh Trakt calendar').onclick();await tick();
  assert.equal(f.calls.at(-1).args.day,'2027-03-09');
  f.button('Next calendar period').onclick();await tick();const selected=f.calls.at(-1).args.day;
  f.now('2027-03-17T08:30:00Z');f.button('Refresh Trakt calendar').onclick();await tick();
  assert.equal(f.calls.at(-1).args.day,selected);
 });
 await check('retry timing blocks both automatic and repeated forced refresh',async()=>{
  const f=fixture({call:(op,args)=>response(args,[episode(args.day)],{fresh:false,stale:true,retryAt:Date.parse('2027-03-15T00:00:00Z')})});
  f.mount();await tick();f.button('Refresh Trakt calendar').onclick();f.button('Refresh Trakt calendar').onclick();await tick();assert.equal(f.calls.length,1);assert.match(f.host.textContent,/Refresh available after/);
 });
 await check('leave/dispose aborts in-flight work and removes page lifecycle listeners',async()=>{
  let finish;
  const f=fixture({call:(op,args)=>op==='traktCalendarRead'?response(args,[episode(args.day)],{fresh:false}):new Promise(resolve=>finish=()=>resolve(response(args,[episode(args.day,'Late private title')])))});
  f.mount();await tick();f.route.onLeave();assert.equal(f.calls[1].signal.aborted,true);const before=f.host.textContent;
  finish();await tick();assert.equal(f.host.textContent,before);f.route.dispose();assert.equal(f.doc.events.size,0);assert.equal(f.win.events.size,0);
 });
 console.log(JSON.stringify({passed,scope:'Production JavaScript with bridge/DOM stubs; no rendered or device validation.'}));
}
main().catch(error=>{console.error(error);process.exitCode=1});
