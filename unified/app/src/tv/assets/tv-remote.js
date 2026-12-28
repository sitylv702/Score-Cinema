'use strict';

// Android TV only. The mobile entry point loads the original touch controls.
const tvRemote = (() => {
 const menu = by('menu');
 const selector = 'button,input,textarea,select,[tabindex="0"]';
 let previousContent = null, drawerReturn = null, picker = null, pickerTrigger = null;
 let lastControl = null, lastScope = null;

 function visible(node) {
  return !!(node && node.isConnected && !node.disabled && node.tabIndex >= 0 && node.offsetWidth > 0 && node.offsetHeight > 0);
 }
 function controls(scope) {
  return Array.from(scope.querySelectorAll(selector)).filter(node => visible(node) &&
   !node.matches('.featureDot,.featureArrow') &&
   !(node.closest('.releaseCard') && node !== node.closest('.releaseCard') &&
     node.closest('.releaseCard').getAttribute('aria-expanded') !== 'true'));
 }
 function focus(node) {
  if (!visible(node)) return false;
  okFocus(node);
  if (document.activeElement !== node) return false;
  const strip = node.closest('.strip,.episodeRail,.detailActions,.featureActions');
  if (strip) {
   const box=(node.closest('.episodeRow')||node).getBoundingClientRect(), view=strip.getBoundingClientRect();
   if(box.left < view.left+5) strip.scrollLeft += box.left-view.left-5;
   else if(box.right > view.right-5) strip.scrollLeft += box.right-view.right+5;
  }
  const scroller = picker || (rail.contains(node)?rail:dialog.contains(node)?dialog:main.contains(node)?main:null);
  if(scroller) {
   const banner=node.closest('.hero');
   const item=(banner||node).getBoundingClientRect(), bounds=scroller.getBoundingClientRect();
   if(item.top < bounds.top+5) scroller.scrollTop += item.top-bounds.top-5;
   else if(item.bottom > bounds.bottom-5) scroller.scrollTop += item.bottom-bounds.bottom+5;
  }
  return true;
 }
 let initialFocusObs = null, initialFocusTimer = 0, awaitingInitial = false, allowMenuFocus = false;
 function focusMenu() {
  allowMenuFocus = true;
  const ok = focus(menu);
  if (!ok) allowMenuFocus = false;
  return ok;
 }
 function cancelInitialFocus() {
  awaitingInitial = false;
  if (initialFocusObs) { initialFocusObs.disconnect(); initialFocusObs = null; }
  if (initialFocusTimer) { clearTimeout(initialFocusTimer); initialFocusTimer = 0; }
 }
 function firstContent(scope) {
  const list = controls(scope);
  return list.find(n => !n.matches('.hero,.featuredCarousel')) || list[0] || null;
 }
 function bestInitialTarget(page) {
  if (!page || !page.isConnected) return null;
  const heroBtn = page.querySelector('.featuredCarousel .featureActions button:not([disabled]), .featuredCarousel .actions button:not([disabled])');
  if (visible(heroBtn)) return heroBtn;
  return firstContent(page);
 }
 function tryInitialFocus(page) {
  if (!awaitingInitial || !page || !page.isConnected || navigationOpen() || !shade.hidden || picker || profileGate) {
   if (navigationOpen() || !shade.hidden || picker) cancelInitialFocus();
   return false;
  }
  const isHome = !!(route && route.name === 'Home');
  const heroBtn = isHome ? page.querySelector('.featuredCarousel .featureActions button:not([disabled]), .featuredCarousel .actions button:not([disabled])') : null;
  if (visible(heroBtn)) {
   if (focus(heroBtn)) { cancelInitialFocus(); return true; }
   return false;
  }
  const target = firstContent(page);
  if (target && document.activeElement !== target) focus(target);
  if (!isHome && target && document.activeElement === target) {
   cancelInitialFocus();
   return true;
  }
  return false;
 }
 function first(scope) { return focus(firstContent(scope)); }
 function drawer(open) {
  if(open) cancelInitialFocus();
  if(open===document.body.classList.contains('drawer')) return;
  if(open) drawerReturn = main.contains(document.activeElement)?document.activeElement:previousContent;
  document.body.classList.toggle('drawer',open);
  menu.setAttribute('aria-expanded',String(open)); browsingRail=false;
  if(open) {
   const target=nav.querySelector('.current') || nav.querySelector('button');
   if(document.activeElement===menu) menu.blur();
   focus(target);
   requestAnimationFrame(()=>{if(document.body.classList.contains('drawer')&&!rail.contains(document.activeElement))focus(target)});
  } else if(!focus(drawerReturn) && !first(main)) focusMenu();
  notifyNavigation();
 }
 function pageReady(page) {
  previousContent=null;
  allowMenuFocus=false;
  cancelInitialFocus();
  awaitingInitial=true;
  if(menu && document.activeElement===menu) menu.blur();
  if(!tryInitialFocus(page)) {
   requestAnimationFrame(()=>tryInitialFocus(page));
   setTimeout(()=>tryInitialFocus(page),120);
   if(window.MutationObserver && page) {
    initialFocusObs=new MutationObserver(()=>tryInitialFocus(page));
    initialFocusObs.observe(page,{childList:true,subtree:true,attributes:true,attributeFilter:['hidden','disabled','class']});
    initialFocusTimer=setTimeout(cancelInitialFocus,4000);
   }
  }
 }
 function activeScope() {
  return picker || (!shade.hidden ? dialog : navigationOpen() ? rail : main);
 }
 function restoreTrigger(trigger) {
  if(focus(trigger))return;
  if(!trigger)return;
  const label=trigger.getAttribute('aria-label');
  const match=controls(activeScope()).find(node=>label && node.getAttribute('aria-label')===label);
  if(!focus(match))first(activeScope()) || focusMenu();
 }
 function closePicker() {
  if(!picker)return false;
  const anchor=pickerTrigger;picker.parentElement.remove();picker=null;pickerTrigger=null;
  anchor.setAttribute('aria-expanded','false');restoreTrigger(anchor);notifyNavigation();return true;
 }
 function openPicker(anchor,title) {
  const veil=el('div','tvPickerShade');picker=el('section','tvPicker');
  picker.setAttribute('role','dialog');picker.setAttribute('aria-modal','true');picker.setAttribute('aria-label',title);
  add(picker,el('h2','',title));add(veil,picker);add(document.body,veil);
  pickerTrigger=anchor;anchor.setAttribute('aria-expanded','true');
  veil.onclick=e=>{if(e.target===veil)closePicker()};notifyNavigation();return picker;
 }
 function trigger(label,action) {
  const node=btn('',action,'act tvChoice');node.setAttribute('aria-label',label);
  node.setAttribute('aria-haspopup','dialog');node.setAttribute('aria-expanded','false');return node;
 }
 function select(values,current,change,label) {
  const options=values.map(v=>Array.isArray(v)?v:[v,v]);
  const name=label||'Select';
  const node=trigger(name,()=>{
   const panel=openPicker(node,name);let selected=null;
   options.forEach(([id,text])=>{
    const option=btn(text,()=>{
     const changed=node.value!==String(id);set(id);closePicker();
     if(changed){const result=change(node.value);restoreTrigger(node);return result}
    },'tvOption');
    if(String(id)===node.value){option.setAttribute('aria-current','true');selected=option}
    add(panel,option);
   });focus(selected)||first(panel);
  });
  function set(id){const match=options.find(v=>String(v[0])===String(id))||options[0];node.value=match?String(match[0]):'';node.textContent=match?match[1]:name}
  set(current);return node;
 }
 function date(label,initial) {
  const node=trigger(label,()=>{
   const panel=openPicker(node,label), base=node.value||pacificDay();
   let month=base.slice(0,7)+'-01';
   function pick(day){node.value=day;closePicker();if(node.onchange)node.onchange();restoreTrigger(node)}
   function draw(selected){
    clear(panel);add(panel,el('h2','',dateLabel(month,{month:'long',year:'numeric'})));
    const tools=el('div','actions');add(panel,tools);
    for(const [caption,delta] of [['Previous month',-1],['Next month',1]])add(tools,btn(caption,()=>{month=adjacentMonth(month,delta).slice(0,7)+'-01';draw(delta<0?'prev':'next')}));
    add(tools,btn('Today',()=>pick(pacificDay())));
    const days=el('div','monthGrid');add(panel,days);
    for(let i=0;i<dayDate(month).getUTCDay();i++)add(days,el('span'));
    const end=addDays(adjacentMonth(month,1),-1);
    for(let d=month;d<=end;d=addDays(d,1)){const day=d,b=btn(String(+day.slice(-2)),()=>pick(day),'monthDay');b.dataset.day=day;add(days,b)}
    const dest=selected==='prev'?tools.children[0]:selected==='next'?tools.children[1]:days.querySelector('[data-day="'+base+'"]');
    focus(dest)||first(days);
   }draw();
  });
  let value='';Object.defineProperty(node,'value',{get:()=>value,set:x=>{value=x||'';node.textContent=value||label}});
  node.value=initial;return node;
 }
 function prepareCard(card,name) {
  card.tabIndex=0;card.setAttribute('role','group');card.setAttribute('aria-label',name);
  card.setAttribute('aria-expanded','false');
  card.querySelectorAll('button').forEach(b=>b.tabIndex=-1);
  card.addEventListener('click',e=>{
   if(card.getAttribute('aria-expanded')==='true')return;
   e.preventDefault();e.stopPropagation();restoreCard(card,0);
  },true);
 }
 function restoreCard(card,index) {
  const buttons=Array.from(card.querySelectorAll('button'));
  const expanded=index>=0;card.setAttribute('aria-expanded',String(expanded));
  buttons.forEach(b=>b.tabIndex=expanded?0:-1);
  focus(expanded?(buttons[index]||buttons[0]):card);
 }
 let editing=null;
 function searchField(field){
  field.dataset.remoteSearch='1';field.readOnly=true;field.inputMode='none';
  field.addEventListener('blur',()=>{if(editing===field)finishSearch(false)});
 }
 function finishSearch(restore=true){
  if(!editing)return false;
  const field=editing;editing=null;field.readOnly=true;field.inputMode='none';
  if(restore&&field.isConnected)okFocus(field);
  if(typeof Niteowl.searchKeyboard==='function')Niteowl.searchKeyboard(pageToken,false);
  return true;
 }
 window.onSearchDismissed=()=>finishSearch();
 function back() {
  if(finishSearch())return true;
  if(closePicker())return true;
  if(!shade.hidden)return false;
  const card=document.activeElement.closest('.releaseCard[aria-expanded="true"]');
  if(card){restoreCard(card,-1);return true}
  return false;
 }
 document.addEventListener('focusin',e=>{
  if(e.target!==menu) allowMenuFocus=false;
  if(e.target===menu && !allowMenuFocus && !navigationOpen() && shade.hidden && !picker && !profileGate && root && root.isConnected) {
   const target=bestInitialTarget(root);
   if(target && focus(target)) return;
  }
  if(main.contains(e.target))previousContent=e.target;
  lastControl=e.target;lastScope=activeScope();
 });
 function reclaimInitialFocus() {
  if(navigationOpen() || !shade.hidden || picker || profileGate || !root || !root.isConnected) return;
  const cur=document.activeElement;
  if(!cur || cur===document.body || (cur===menu && !allowMenuFocus)) {
   const target=bestInitialTarget(root);
   if(target) focus(target);
  }
 }
 window.addEventListener('focus',()=>requestAnimationFrame(reclaimInitialFocus));
 window.addEventListener('niteowl:foreground',()=>requestAnimationFrame(reclaimInitialFocus));
 // Calendar/filter updates can replace the active element while the page stays open.
 new MutationObserver(()=>{
  if(document.activeElement!==document.body || !lastControl || lastControl.isConnected)return;
  if(lastScope!==activeScope())return;
  const lost=lastControl,scope=lastScope,page=root;
  if(!Owl.tv())return;
  function restore(attempt){
   if(document.activeElement!==document.body||lastControl!==lost||root!==page||scope!==activeScope())return;
   const label=lost.getAttribute('aria-label'),day=lost.dataset.day,targets=controls(scope);
   const match=targets.find(b=>day?b.dataset.day===day:label?b.getAttribute('aria-label')===label:b.textContent===lost.textContent);
   if(focus(match))return;
   if(attempt<3)requestAnimationFrame(()=>restore(attempt+1));else focus(targets[0])||focusMenu();
  }
  requestAnimationFrame(()=>requestAnimationFrame(()=>restore(0)));
 }).observe(document.body,{childList:true,subtree:true});

 function step(current,scope,dx,dy) {
  if(scope===rail && dy && current.parentElement===nav) {
   let sib=dy>0?current.nextElementSibling:current.previousElementSibling;
   while(sib){if(visible(sib))return focus(sib);sib=dy>0?sib.nextElementSibling:sib.previousElementSibling}
   return false;
  }
  if(dx && current.parentElement && current.parentElement.matches('.strip,.detailActions,.featureActions,.sectionHead,.hubChipRow')) {
   let sib=dx>0?current.nextElementSibling:current.previousElementSibling;
   while(sib){if(visible(sib))return focus(sib);sib=dx>0?sib.nextElementSibling:sib.previousElementSibling}
   return false;
  }
  const a=current.getBoundingClientRect(),cx=(a.left+a.right)/2,cy=(a.top+a.bottom)/2;
  const group='.strip,.grid,.virtualGrid,.netGrid,.monthGrid,.releaseList,.filters,.actions,.services,.providerGrid,.profileGrid,.releaseCommands,.sectionHead,.hubChipRow';
  const row=current.closest(group);
  let best=null,bestBand=Infinity,bestCross=Infinity;
  for(const node of controls(scope)) {
   if(node===current || node.contains(current) || current.contains(node))continue;
   const r=node.getBoundingClientRect(),x=(r.left+r.right)/2,y=(r.top+r.bottom)/2;
   if(dx) {
    // Both centers must belong to the same visual row. Stop at its ends.
    if(row!==node.closest(group)|| (x-cx)*dx<=1 || cy<r.top-1 || cy>r.bottom+1 || y<a.top-1 || y>a.bottom+1)continue;
   }else {
    if(dy>0 ? r.top<a.bottom-3 : r.bottom>a.top+3)continue;
    const strip=node.closest('.strip,.episodeRail,.detailActions,.featureActions');
    if(strip){const view=strip.getBoundingClientRect();if(x<view.left||x>view.right)continue}
   }
   const band=dx?Math.abs(x-cx):dy>0?r.top-a.bottom:a.top-r.bottom;
   const cross=dx?Math.abs(y-cy):Math.abs(x-cx);
   if(band<bestBand-3 || Math.abs(band-bestBand)<=3&&cross<bestCross){best=node;bestBand=band;bestCross=cross}
  }
  if(dy<0&&best&&best.matches('.hero')&&current!==best){
   const inside=best.querySelector('.actions');
   if(inside&&first(inside))return true;
  }
  return focus(best);
 }
 function keys(e) {
  const key=e.key,cur=document.activeElement;
  if(['ArrowLeft','ArrowRight','ArrowUp','ArrowDown','Enter','Escape','BrowserBack'].includes(key)) cancelInitialFocus();
  function consume(){e.preventDefault();e.stopImmediatePropagation()}
  if(cur.matches('[data-remote-search]')){
   if(key==='Enter'&&!e.isComposing){
    if(e.repeat){consume();return}
    if(editing!==cur){
     consume();cur.blur();cur.readOnly=false;cur.inputMode='search';editing=cur;okFocus(cur);
     if(typeof Niteowl.searchKeyboard==='function')Niteowl.searchKeyboard(pageToken,true);
     return;
    }
    // Let the page's existing submission handler run before leaving text mode.
    queueMicrotask(()=>{if(editing===cur)finishSearch()});
    return;
   }
   if(key==='ArrowDown'||key==='ArrowUp'){
    finishSearch();
    if(key==='ArrowDown'&&activeScope()===main){
     const tiles=Array.from(root.querySelectorAll('.virtualGrid .tile')).filter(visible);
     const firstTile=tiles.sort((a,b)=>Number(a.dataset.index)-Number(b.dataset.index))[0];
     if(firstTile){consume();focus(firstTile);return}
    }
   }
  }
  if(key==='Escape'||key==='BrowserBack'){
   consume();
   if(!e.repeat && !window.goBack())call('exit').catch(err=>note(err.message));
   return;
  }
  if((key==='ContextMenu'||e.keyCode===82)&&!picker&&shade.hidden&&!profileGate){consume();drawer(!navigationOpen());return}
  const card=cur.closest('.releaseCard');
  if(key==='Enter'&&cur.matches('.featuredCarousel')){consume();if(!e.repeat)first(cur.querySelector('.featureActions'));return}
  if(key==='Enter'&&cur===card&&card){consume();if(!e.repeat)restoreCard(card,0);return}
  if(!['ArrowLeft','ArrowRight','ArrowUp','ArrowDown'].includes(key))return;
  const dx=key==='ArrowLeft'?-1:key==='ArrowRight'?1:0,dy=key==='ArrowUp'?-1:key==='ArrowDown'?1:0;
  if(dx && cur.matches('input,textarea')){e.stopImmediatePropagation();return}
  consume();
  const scope=activeScope();
  if(scope===rail){
   if(dx>0){drawer(false);return}
   if(dy)step(cur,rail,0,dy);
   return;
  }
  if(cur===menu){if(dy>0||dx>0)focus(previousContent)||first(main);return}
  if(!scope.contains(cur)){first(scope)||focusMenu();return}
  const episodeRow=cur.closest('.episodeRow');
  if(episodeRow&&scope===main){
   if(dx){
    const next=dx>0?episodeRow.nextElementSibling:episodeRow.previousElementSibling;
    if(next)focus(next.querySelector('.itemline'));
    else if(dx>0&&cur.matches('.itemline'))focus(episodeRow.querySelector('.spoilerToggle'));
    return;
   }
   if(dy<0){focus(episodeRow.closest('.section').querySelector('[aria-label="Season"]'));return}
   if(dy>0){
    if(cur.matches('.itemline')&&focus(episodeRow.querySelector('.spoilerToggle')))return;
    const recommended=main.querySelector('.titleRelated');
    if(recommended)first(recommended);
    return;
   }
  }
  if(dy>0&&cur.matches('[aria-label="Season"]')&&cur.closest('.titlePage')){
   const rail=cur.closest('.section').querySelector('.episodeRail');
   if(rail)focus(rail.querySelector('[aria-current="true"]')||rail.querySelector('.itemline'));
   return;
  }
  const hero=cur.closest('.hero');
  if(hero&&scope===main){
   if(cur===hero){
    if(dx&&hero.matches('.featuredCarousel')){const arrow=hero.querySelector(dx<0?'.prev':'.next');if(arrow&&!arrow.hidden)arrow.click();return}
    if(dy<0){if(!step(hero,main,0,-1))focusMenu();return}
    const actions=hero.querySelector('.actions');
    if(dy>0&&hero.matches('.detailHero')&&focus(hero.querySelector('.synopsisMore:not([hidden])')))return;
    if(dy>0&&actions&&first(actions))return;
   }else if(cur.matches('.synopsisMore')){
    if(dy<0){focus(hero);return}
    if(dy>0){first(hero.querySelector('.detailActions'));return}
   }else if(cur.closest('.actions,.featureActions,.detailActions')){
    if(dy<0){if(hero.matches('.featuredCarousel')){if(!profileGate)focusMenu();return}if(focus(hero.querySelector('.synopsisMore:not([hidden])'))||focus(hero))return;if(!step(hero,main,0,-1)&&!profileGate)focusMenu();return}
    if(dx){step(cur,cur.closest('.actions,.featureActions,.detailActions'),dx,0);return}
    if(dy>0){step(hero,main,0,1);return}
   }
  }
  if(scope===main&&card&&card.getAttribute('aria-expanded')==='true'){step(cur,card,dx,dy);return}
  if(!step(cur,scope,dx,dy)){if(dy<0&&scope===main&&!profileGate)focusMenu();}
 }
 document.addEventListener('pointerdown',cancelInitialFocus,true);
 document.addEventListener('keydown',keys,true);

 const sizes = {Compact:104,Dense:112,Standard:120,Balanced:126,Comfort:134,Large:140};
 let posterSize=pref('tvPosterSize','Compact');
 if(!Object.prototype.hasOwnProperty.call(sizes,posterSize))posterSize='Compact';
 function posterWidth(){
  return sizes[posterSize];
 }
 function applySize(){
  document.documentElement.style.setProperty('--tv-poster-width',posterWidth()+'px');
 }
 function posterSettings(page){
  const row=el('div','settingLine'),label=el('span','','Poster size');
  const choice=select(Object.keys(sizes),posterSize,size=>{
   Owl.set('tvPosterSize',size);posterSize=size;applySize();window.dispatchEvent(new Event('resize'));
  },'Poster size');
  add(row,label,choice);add(page,row);
 }
 window.addEventListener('resize',applySize);
 applySize();

 function resumeCard(item){
  // Preserve the existing Details / resume flow and the original progress record.
  const button=card(item);button.classList.add('tvResume');
  const photo=button.querySelector('.photo'),image=photo.querySelector('img');
  const landscape=url(item.background||item.banner||item.landscapePoster);
  if(landscape){
   const wide=img(landscape,'','tvBackdrop');
   wide.onerror=()=>wide.remove();photo.insertBefore(wide,photo.firstChild);
   if(image)image.classList.add('tvFallback');
  }
  const duration=Number(item.duration),position=Number(item.position);
  if(duration>position&&position>0){
   const minutes=Math.ceil((duration-position)/60000),hours=Math.floor(minutes/60);
   const time=hours?hours+'h'+(minutes%60?' '+(minutes%60)+'m':''):minutes+'m';
   add(button,el('small','tvRemaining',time+' left'));
  }
  return button;
 }
 function posterDetails(button,item){
  if(item.type==='series'&&item.episodeId){
   const saved=episodeState(key(item)+'|'+item.episodeId,item);
   if(saved.label)add(button.querySelector('.photo'),el('span','episodeBadge',saved.label));
  }
  const year=String(item.releaseInfo||item.releaseDate||'').match(/^(?:19|20)\d{2}/);
  if(year&&!item.episodeLabel)button.querySelector('small').textContent=year[0];
  const metadata=[(item.genres||[])[0],Number(item.imdbRating)>0?'★ '+item.imdbRating:''].filter(Boolean);
  if(metadata.length)add(button.querySelector('.photo'),el('small','tvPosterMeta',metadata.join(' · ')));
 }
 return {searchField,posterDetails,resumeCard,drawer,pageReady,first,back,prepareCard,restoreCard,select,date,posterWidth,posterSettings};
})();
