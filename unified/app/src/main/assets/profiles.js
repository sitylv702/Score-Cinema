'use strict';
// Keep the encrypted registry and its eight legacy identifiers intact. The same
// mapping is used at startup, in the drawer, in the picker and while editing.
const profileAvatars={
 owl:['Platinum SC','owl'],mountain:['Silver wolf','wolf'],sun:['Gold lion','lion'],
 star:['Platinum eagle','eagle'],wave:['Black panther','panther'],planet:['Gold astronaut','astronaut'],moon:['Silver crescent moon','moon']
};
function avatarArtKey(key){
 if(key==='comet')return 'planet';
 return Object.prototype.hasOwnProperty.call(profileAvatars,key)?key:'owl';
}
function avatarBadge(key){
 const [label,file]=profileAvatars[avatarArtKey(key)],mark=el('span','avatarBadge');
 mark.dataset.avatar=key;
 const picture=img('art/profiles/'+file+'.webp',label,'avatarPortrait');
 picture.loading='eager';
 return add(mark,picture);
}
async function profilePage(p,r){
 let state=await call('profileState');if(!p.isConnected)return;
 let managing=false;
 async function refresh(){state=await call('profileState');if(p.isConnected)paint()}
 function edit(viewer){
  const create=!viewer;let selected=create?'owl':viewer.avatar;
  openModal(create?'Add Profile':'Edit Profile',d=>{
   d.classList.add('profileEditor');
   const name=formInput('Profile name',create?'':viewer.name);name.maxLength=32;name.setAttribute('aria-label','Profile name');add(d,name);
   const avatars=el('div','avatarChoices');avatars.setAttribute('role','group');avatars.setAttribute('aria-label','Choose profile artwork');
   add(d,avatars);const error=el('p','muted');error.setAttribute('role','alert');add(d,error);
   for(const key of Object.keys(profileAvatars)){
    if(!state.avatars.includes(key))continue;
    const b=btn('',()=>{
     selected=viewer&&avatarArtKey(viewer.avatar)===key?viewer.avatar:key;
     Array.from(avatars.children).forEach(x=>x.setAttribute('aria-pressed',String(x===b)))
    },'avatarChoice');
    b.setAttribute('aria-label',profileAvatars[key][0]);b.setAttribute('aria-pressed',String(key===avatarArtKey(selected)));
    add(b,avatarBadge(key));add(avatars,b);
   }
   const save=btn('Save',async()=>{const value=name.value.trim();if(!value){error.textContent='Enter a profile name.';name.focus();return}
    await call(create?'profileAdd':'profileEdit',{id:viewer?viewer.id:'',name:value,avatar:selected});closeModal();await refresh()},'act primary');
   const remove=!create&&state.rows.length>1?btn('Delete Profile',()=>confirmAction('Delete '+viewer.name+'?', 'This removes this profile’s lists, viewing history, reminders and Trakt connection from this device.',async()=>{
    await call('profileDelete',{id:viewer.id,confirm:viewer.id});if(viewer.id!==state.active)await refresh()
   })):null;
   actions(d,save,btn('Cancel',closeModal),remove);
  },()=>dialog.classList.remove('profileEditor'));
 }
 function paint(){clear(p);p.classList.add('profilePage');
  const title=el('div','profileHeading');
  if(document.body.classList.contains('choosingProfile'))add(title,img('art/compact-owl.webp','Score Cinema','profileBrand'));
  add(title,el('h1','',managing?'Manage Profiles':"Who's Watching?"));add(p,title);
  const grid=el('div','profileGrid');add(p,grid);
  for(const v of state.rows){const active=v.id===state.active;const b=btn('',()=>managing?edit(v):call('profileSwitch',{id:v.id}),'profileCard');
   b.setAttribute('aria-label',(managing?'Edit ':'Switch to ')+v.name+(active?', current profile':''));
   b.title=v.name;add(b,avatarBadge(v.avatar),el('b','',v.name));if(active)add(b,el('small','','Current profile'));add(grid,b)}
  if(state.rows.length<6){const b=btn('',()=>edit(null),'profileCard addProfile');add(b,el('span','avatarBadge','+'),el('b','','Add Profile'));add(grid,b)}
  const tools=el('div','profileTools');add(p,tools);actions(tools,btn(managing?'Done':'Manage Profiles',()=>{managing=!managing;paint()}));
  const startup=select([['remember','Remember last profile'],['choose','Choose a profile at startup']],state.remember?'remember':'choose',async v=>{await call('profileRemember',{remember:v==='remember'});state.remember=v==='remember'},'Startup profile selection');add(tools,startup);
  if(Owl.tv())okFocus(grid.querySelector('button'));
 }
 paint();
}
