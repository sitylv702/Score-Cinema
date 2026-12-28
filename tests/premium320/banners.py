"""Render the production asset cascade; optional real photographs remain outside the patch.

TEST_CHROME=/path/to/chrome python3 tests/premium320/banners.py --art-dir /path --output /path
Tests TV source retention/focal handling and pixel-compares mobile to the v3.0.19 Git checkpoint.
A successful run requires a real browser; syntax checks alone are not visual verification.
"""
import argparse, base64, io, json, os, subprocess
from pathlib import Path
from urllib.parse import urlparse
from PIL import Image, ImageDraw, ImageChops
from playwright.sync_api import sync_playwright
from ui_wait import wait_until

root=Path(__file__).resolve().parents[2]
args=argparse.ArgumentParser();args.add_argument('--art-dir');args.add_argument('--output',default=str(root.parent/'banner-checks'))
opts=args.parse_args();output=Path(opts.output);output.mkdir(parents=True,exist_ok=True)
baseline_ref=os.environ.get('NITEOWL_BASE_REF','niteowl-v3.0.19-checkpoint')
def assets(flavor,baseline=False):
 out={}
 for part in ('main',flavor):
  prefix=f'unified/app/src/{part}/assets/'
  if baseline:
   names=subprocess.check_output(['git','ls-tree','-r','--name-only',baseline_ref,'--',prefix],cwd=root,text=True).splitlines()
   for name in names:out[name[len(prefix):]]=subprocess.check_output(['git','show',baseline_ref+':'+name],cwd=root)
  else:
   for p in (root/prefix).rglob('*'):
    if p.is_file():out[str(p.relative_to(root/prefix))]=p.read_bytes()
 return out
# Keep the original landmarks; additional fixtures exercise high and low heads.
marker_specs={
 'markers':(1600,900,[(160,270,55,65,'#ffaa99'),(800,450,55,65,'#ffee66'),(1440,180,55,65,'#ccffff')]),
 'markers-heights':(1600,900,[(320,72,48,54,'#ffaa99'),(1040,450,48,54,'#ffee66'),(1360,774,48,54,'#ccffff')]),
 'markers-wide':(4000,900,[(800,72,120,54,'#ffaa99'),(2600,360,120,54,'#ffee66'),(3400,630,120,54,'#ccffff')]),
}
def marker_image(spec):
 width,height,heads=spec;im=Image.new('RGB',(width,height),'#7496ad');d=ImageDraw.Draw(im)
 for x,y,rx,ry,color in heads:
  d.ellipse((x-rx,y-ry,x+rx,y+ry),fill=color);d.rectangle((x-rx-10,y+ry,x+rx+10,y+ry+165),fill='#533456')
 b=io.BytesIO();im.save(b,format='PNG');return b.getvalue()
# Conservative source-pixel head rectangles from the exact reported artwork.
# These are fixed review landmarks, not face detection or live-feed metadata.
photo_regions={
 'dune-part-three':{'size':(1280,720),'heads':[
  ('main',(724,22,819,118)),('secondary',(497,365,552,426))]},
}
photos={name:marker_image(spec) for name,spec in marker_specs.items()}
if opts.art_dir:
 for p in Path(opts.art_dir).glob('*.jpg'):photos[p.stem]=p.read_bytes()
# Production intentionally rejects poster-shaped candidates; do not wait for them as TV backdrops.
tv_photos=[];rejected_photos=[]
for name,data in photos.items():
 with Image.open(io.BytesIO(data)) as im:
  (tv_photos if im.width/im.height>=1.45 else rejected_photos).append(name)
bridge="""
const fixtureData={};window.Niteowl={session:()=>'banner-test',tv:()=>TV_TEST,
 get:(t,k)=>fixtureData[k]||'',set:(t,k,v)=>fixtureData[k]=v,cached:()=>'',cancel:()=>{},
 call:(t,n,op,a)=>{a=JSON.parse(a||'{}');const v=({lineup:{services:[]},networks:[],profileState:{choose:false,rows:[]},
 releaseNotification:null,notificationRoute:null,featuredSnapshot:{items:[],fresh:true},featured:{items:[]},
 addons:[],providers:[],catalog:{items:[]},calendarSources:[],comingSources:[],charts:{items:[]},enrich:{}})[op];
 setTimeout(()=>onReply(n,{ok:true,value:v===undefined?[]:v}),0)}};
"""
def launch_page(browser,flavor,width,height,baseline=False):
 content=assets(flavor,baseline);page=browser.new_page(viewport={'width':width,'height':height},device_scale_factor=1,reduced_motion='reduce')
 errors=[];page.on('pageerror',lambda e:errors.append(str(e)))
 def serve(r):
  u=urlparse(r.request.url);name=u.path.lstrip('/')
  if u.netloc=='fixture.test':
   if name.startswith('photo/'):
    body=photos.get(name.split('/')[-1],photos['markers']);r.fulfill(body=body,content_type='image/jpeg');return
   body=content.get(name,b'');mime={'html':'text/html','css':'text/css','js':'application/javascript','webp':'image/webp','png':'image/png'}.get(name.rsplit('.',1)[-1],'application/octet-stream')
   r.fulfill(body=body,content_type=mime,status=200 if name in content else 404)
  else:r.abort()
 page.route('**/*',serve);page.add_init_script(bridge.replace('TV_TEST','true' if flavor=='tv' else 'false'))
 page.goto('https://fixture.test/index.html');wait_until(page,"typeof route!=='undefined'&&route&&route.name==='Home'")
 return page,errors
scene="""({name,mode,focus})=>{
 if(route.dispose)route.dispose();clear(main);root=el('div','page'+(mode==='details'?' titlePage':''));add(main,root);main.scrollTop=0;
 const i={id:'fixture',type:'movie',name:name==='dune-part-three'?'Dune: Part Three':'A cinematic story',background:'https://fixture.test/photo/'+name,
  releaseInfo:'2026',imdbRating:8.2,genres:['Drama','Adventure'],description:'A journey across a changing world. Two friends face an unexpected challenge.',
  ...(focus?{backdropFocus:focus}:{})};
 const h=el('div',mode==='details'?'detailHero':'');add(root,h);hero(h,i,'Featured',mode==='details');
 if(mode==='details'){
  const text=h.querySelector('.heroText');titleRatings(text,{baseImdb:8.2,tmdbScore:8.1});
  const synopsis=titleSynopsis();synopsis.update(i.description);add(text,synopsis.box);
  const bar=el('div','actions detailActions');add(h,bar);for(const label of ['Watch Now','Choose Source','My List','Favorite','Mark watched','Trailer'])add(bar,btn(label,()=>{}));
 }
 const row=section(root,'Explore more'),strip=el('div','strip');add(row,strip);
 for(let n=0;n<8;n++)add(strip,card({id:'row'+n,type:'movie',name:'A new discovery '+(n+1),poster:'https://fixture.test/photo/markers'}));
 route={name:'Fixture',parent:'Home',node:root};return h.getBoundingClientRect().height;
}"""
# Measure the source pixels surviving both the image box and the overflow-hidden host.
geometry=r"""()=>{
 const h=root.querySelector('.hero'),a=h.querySelector('.heroArt'),r=h.getBoundingClientRect(),s=a.getBoundingClientRect(),
 c=getComputedStyle(a),text=h.querySelector('.heroText').getBoundingClientRect(),row=root.querySelector('.strip').getBoundingClientRect();
 const iw=a.naturalWidth,ih=a.naturalHeight,scale=c.objectFit==='cover'?Math.max(s.width/iw,s.height/ih):Math.min(s.width/iw,s.height/ih);
 const value=(v)=>({left:0,top:0,center:.5,right:1,bottom:1}[v]??parseFloat(v)/100);
 const pos=c.objectPosition.split(/\s+/),px=s.x+(s.width-iw*scale)*value(pos[0]),py=s.y+(s.height-ih*scale)*value(pos[1]);
 const clip=[Math.max(0,(Math.max(r.x,s.x)-px)/scale),Math.max(0,(Math.max(r.y,s.y)-py)/scale),
 Math.min(iw,(Math.min(r.right,s.right)-px)/scale),Math.min(ih,(Math.min(r.bottom,s.bottom)-py)/scale)];
 return {h:r.height,w:r.width,art:[s.x,s.y,s.width,s.height],host:[r.x,r.y,r.width,r.height],fit:c.objectFit,mask:c.maskImage,
 before:getComputedStyle(h,'::before').display,fallback:h.classList.contains('tvFitArtwork'),source:[iw,ih],clip,
 paint:[px,py,scale],y:getComputedStyle(h).getPropertyValue('--tv-art-y').trim(),
 textBottom:text.bottom,heroBottom:r.bottom,rowBottom:row.bottom,rowTop:row.top,images:h.querySelectorAll('.heroArt').length};
}"""
def source_check(rect,name):
 iw,ih=rect['source'];left,top,right,bottom=rect['clip'];host=rect['host'];art=rect['art']
 cover_scale=max(host[2]/iw,host[3]/ih)
 severe=min(host[2]/(iw*cover_scale),host[3]/(ih*cover_scale))<.8
 assert rect['fallback']==severe,rect
 assert rect['images']==1,rect
 if severe:
  assert rect['fit']=='contain' and rect['mask']!='none' and rect['before']=='block',rect
  assert max(abs(a-b) for a,b in zip(rect['clip'],[0,0,iw,ih]))<2,rect
  assert abs(art[2]/art[3]-iw/ih)<.005,rect
  assert abs(art[1]-host[1])<2 and abs(art[0]+art[2]-host[0]-host[2])<2,rect
 else:
  assert rect['fit']=='cover' and rect['mask']=='none' and rect['before']=='none',rect
  assert max(abs(a-b) for a,b in zip(art,host))<2,rect
  assert min((right-left)/iw,(bottom-top)/ih)>=.8-.002,rect
 assert rect['y']=='0%' and abs(top)<2,rect
 if name in marker_specs:
  for x,y,rx,ry,color in marker_specs[name][2]:
   assert x-rx>=left-1 and x+rx<=right+1 and y-ry>=top-1 and y+ry<=bottom+1,(name,rect)
   if severe:assert x-rx>=iw*.06 and x+rx<=iw*.96,(name,'head overlaps mask fade')

 if name in photo_regions:
  regions=photo_regions[name]
  assert (iw,ih)==regions['size'] and severe,(name,rect)
  # The solid portion of the primary image mask is 6% through 96% horizontally.
  mask=''.join(rect['mask'].split())
  black=('rgb(0,0,0)','rgba(0,0,0,1)','#000','#000000')
  assert all(any(color+stop in mask for color in black) for stop in ('6%','96%')),(name,rect['mask'])
  for label,(x0,y0,x1,y1) in regions['heads']:
   assert left-1<=x0<x1<=right+1 and top-1<=y0<y1<=bottom+1,(name,label,'head clipped',rect)
   assert iw*.06<=x0<x1<=iw*.96,(name,label,'head overlaps mask fade')

def marker_pixels(page,rect,name):
 # Isolate primary image paint only for this probe; restore the production overlay immediately.
 # The full-layout screenshots below retain all production text, veil, masks and backgrounds.
 saved=page.evaluate("""()=>{const h=root.querySelector('.hero');return Array.from(h.children).map((n,i)=>{
 const old=n.style.visibility;if(!n.classList.contains('heroArt'))n.style.visibility='hidden';return [i,old]})}""")
 try:shot=Image.open(io.BytesIO(page.locator('.hero').screenshot())).convert('RGB')
 finally:page.evaluate("""saved=>{const h=root.querySelector('.hero');for(const [i,v] of saved)h.children[i].style.visibility=v}""",saved)
 px,py,scale=rect['paint'];hx,hy,hw,hh=rect['host'];sx=shot.width/hw;sy=shot.height/hh
 for x,y,rx,ry,color in marker_specs[name][2]:
  target=tuple(bytes.fromhex(color[1:]));point=(round((px+x*scale-hx)*sx),round((py+y*scale-hy)*sy))
  actual=shot.getpixel(point)
  assert max(abs(a-b) for a,b in zip(actual,target))<=5,(name,point,actual,target)

results=[]
real_photos=[name for name in tv_photos if name not in marker_specs]
results.append('Photographic TV fixtures: '+(', '.join(real_photos) if real_photos else 'NONE; synthetic checks do not establish photographic appearance.'))
if rejected_photos:results.append('Poster-shaped inputs excluded from TV scenes by the production aspect filter: '+', '.join(rejected_photos))
with sync_playwright() as pw:
 browser=pw.chromium.launch(executable_path=os.environ.get('TEST_CHROME'),args=['--no-sandbox','--disable-dev-shm-usage'])
 for width,height in [(960,540),(1280,720),(1920,1080),(3840,2160)]:
  p,errors=launch_page(browser,'tv',width,height)
  for name in tv_photos:
   for mode in ('featured','details'):
    p.evaluate(scene,{'name':name,'mode':mode,'focus':None});wait_until(p,"()=>{const a=root.querySelector('.heroArt');return a&&a.complete&&a.naturalWidth>0}")
    rect=p.evaluate(geometry)
    assert abs(rect['h']/height-.34)<.005 and abs(rect['w']-width)<2,rect
    source_check(rect,name)
    assert rect['textBottom']<=rect['heroBottom']+1,rect
    assert rect['rowBottom']<=height,rect
    if name in marker_specs:marker_pixels(p,rect,name)
    if width in (1280,1920,3840):p.screenshot(path=str(output/f'tv-{width}-{name}-{mode}.png'))
  # A suitably wide source keeps cover; a low focus must move its remaining mild crop.
  p.evaluate(scene,{'name':'markers-wide','mode':'featured','focus':{'x':.9,'y':.9}});wait_until(p,"()=>{const a=root.querySelector('.heroArt');return a&&a.complete&&a.naturalWidth>0}")
  rect=p.evaluate(geometry)
  assert not rect['fallback'] and rect['fit']=='cover' and rect['y']=='100%' and rect['clip'][1]>0,rect
  # Severe-source fitting takes precedence over an optional focal point.
  p.evaluate(scene,{'name':'markers','mode':'featured','focus':{'x':.9,'y':.9}});wait_until(p,"()=>{const a=root.querySelector('.heroArt');return a&&a.complete&&a.naturalWidth>0}")
  rect=p.evaluate(geometry);source_check(rect,'markers');marker_pixels(p,rect,'markers')
  assert not errors,errors
  results.append(f'TV {width}x{height} CSS px, DPR 1: 34% hero; severe sources fit completely; original and varied head landmarks visible outside mask fades; mild cover retains >=80% per axis; top/focal handling; full text/poster row. This is a browser simulation, not a physical TV check.')
  p.close()
 for width,height in [(412,915),(915,412)]:
  shots=[]
  # Both shared renderers reject portrait-shaped backdrops; compare the same accepted image.
  mobile_photo=real_photos[0] if real_photos else 'markers'
  for baseline in (True,False):
   p,errors=launch_page(browser,'mobile',width,height,baseline)
   p.evaluate(scene,{'name':mobile_photo,'mode':'featured','focus':None});wait_until(p,"()=>{const a=root.querySelector('.heroArt');return a&&a.complete&&a.naturalWidth>0}")
   shots.append(Image.open(io.BytesIO(p.locator('.hero').screenshot())).convert('RGB'));assert not errors,errors;p.close()
  assert shots[0].size==shots[1].size
  assert ImageChops.difference(*shots).getbbox() is None,'Mobile banner pixels changed'
  results.append(f'Mobile {width}x{height}: banner pixels exactly match v3.0.19 baseline.')
 browser.close()
output.joinpath('results.json').write_text(json.dumps(results,indent=2)+'\n')
print('\n'.join(results))
