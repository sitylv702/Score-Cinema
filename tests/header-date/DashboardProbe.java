package com.niteowl.headerdate.qa;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.lang.reflect.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** Runs solely against an isolated QA profile. Every PNG comes from the installed app's window surface. */
public class DashboardProbe extends Instrumentation {
    private final TimeZone zone=TimeZone.getTimeZone("America/Los_Angeles");
    private Bundle args;
    private File output;
    private final String pkg="com.niteowltv.player";
    @Override public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
    private <T>T ui(Callable<T> fn)throws Exception{FutureTask<T> task=new FutureTask<>(fn);runOnMainSync(task);return task.get(15,TimeUnit.SECONDS);}
    private static void ok(boolean yes,String name){if(!yes)throw new AssertionError(name);}
    private void metric(String val){Bundle b=new Bundle();b.putString("result",val);sendStatus(0,b);}
    private String fmt(long t,String pattern){SimpleDateFormat f=new SimpleDateFormat(pattern,Locale.US);f.setTimeZone(zone);return f.format(new Date(t));}
    private long date(int offset,int hour){Calendar c=Calendar.getInstance(zone);c.set(Calendar.HOUR_OF_DAY,hour);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);c.add(Calendar.DATE,offset);return c.getTimeInMillis();}
    private String iso(long t){return java.time.Instant.ofEpochMilli(t).toString();}
    private static void write(File f,String text)throws Exception{try(FileOutputStream o=new FileOutputStream(f)){o.write(text.getBytes("UTF-8"));}}
    private static Object value(Object owner,String name)throws Exception{Field f=owner.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private Class<?> type(String name)throws Exception{return getTargetContext().getClassLoader().loadClass(pkg+"."+name);}
    private Object call(Object target,String name,Object... a)throws Exception{for(Method m:target.getClass().getMethods())if(m.getName().equals(name)&&m.getParameterCount()==a.length)return m.invoke(target,a);throw new NoSuchMethodException(name);}
    private String asset(String name)throws Exception{try(InputStream in=getContext().getAssets().open(name);Scanner s=new Scanner(in,"UTF-8").useDelimiter("\\A")){return s.next();}}
    private static Bitmap teamLogo(InputStream stream){
        BitmapFactory.Options size=new BitmapFactory.Options();size.inSampleSize=2;
        return BitmapFactory.decodeStream(stream,null,size);
    }
    private JSONArray sides(String a,String b){
        JSONArray xs=new JSONArray();
        try{for(String n:Arrays.asList(a,b)){xs.put(new JSONObject().put("homeAway",n.equals(a)?"away":"home").put("team",new JSONObject().put("displayName",n).put("abbreviation",n)).put("score","0"));}}catch(JSONException e){throw new AssertionError(e);}
        return xs;
    }
    private JSONObject game(String id,String a,String b,long start)throws Exception{
        JSONObject comp=new JSONObject().put("id",id).put("date",iso(start)).put("competitors",sides(a,b)).put("status",new JSONObject().put("type",new JSONObject().put("state","pre")));
        return new JSONObject().put("competitions",new JSONArray().put(comp));
    }
    @SuppressWarnings("unchecked")
    private void seed()throws Exception{
        Field feedField=type("Scoreboards").getDeclaredField("feeds");feedField.setAccessible(true);
        Map<String,String> feeds=(Map<String,String>)feedField.get(null);
        File dir=new File(getTargetContext().getCacheDir(),"game-days");dir.mkdirs();
        for(int d=-2;d<=5;d++)for(String path:feeds.values())write(new File(dir,path.replace('/','_')+"-"+fmt(date(d,12),"yyyyMMdd")+".json"),"{\"events\":[]}");
        JSONArray events=new JSONArray();
        for(int i=0;i<16;i++)events.put(game("accept-"+i,"Home test "+(i+1),"Away test "+(i+1),date(1,8)+i*1800000L));
        write(new File(dir,"football_nfl-"+fmt(date(1,12),"yyyyMMdd")+".json"),new JSONObject().put("events",events).toString());
        JSONObject record=new JSONObject(asset("soccer_mex.1.json"));
        // Rebase the recorded fixture to the controlled Pacific day; real club logo identities stay intact.
        JSONObject e=record.getJSONArray("events").getJSONObject(0);
        JSONObject comp=e.getJSONArray("competitions").getJSONObject(0);comp.put("date",iso(date(0,19)));e.put("date",iso(date(0,19)));
        write(new File(dir,"soccer_mex.1-"+fmt(date(0,12),"yyyyMMdd")+".json"),record.toString());
        Field images=type("LogoLoader").getDeclaredField("cache");images.setAccessible(true);
        LruCache<String,Bitmap> cache=(LruCache<String,Bitmap>)images.get(null);
        for(String number:Arrays.asList("219","220")){
            try(InputStream in=getContext().getAssets().open(number+".png")){cache.put("https://a.espncdn.com/i/teamlogos/soccer/500/"+number+".png",teamLogo(in));}
        }
        // Controlled test-only schedule. Logo keys match the recorded team identities.
        String[][] pairs={{"football_nfl","nfl","Chiefs","Buffalo Bills","kc","buf","CBS","in","Q3  6:42","21","17"},
            {"basketball_nba","nba","Los Angeles Lakers","Boston Celtics","lal","bos","TNT","pre","","0","0"},
            {"hockey_nhl","nhl","Edmonton Oilers","Vegas Golden Knights","edm","vgk","ESPN+","pre","","0","0"},
            {"baseball_mlb","mlb","New York Yankees","Los Angeles Dodgers","nyy","lad","FOX","post","Final","4","3"}};
        String[][] shortNames={{"Chiefs","Bills"},{"Lakers","Celtics"},{"Oilers","Golden Knights"},{"Yankees","Dodgers"}};
        int groupIndex=0;
        for(String[] pair:pairs){
            JSONObject event=game("showcase",pair[2],pair[3],date(0,18));
            JSONObject c=event.getJSONArray("competitions").getJSONObject(0);
            c.put("broadcasts",new JSONArray().put(new JSONObject().put("names",new JSONArray().put(pair[6]))));
            c.put("status",new JSONObject().put("type",new JSONObject().put("state",pair[7]).put("shortDetail",pair[8])));
            for(int side=0;side<2;side++){
                String code=pair[4+side],url="https://a.espncdn.com/i/teamlogos/"+pair[1]+"/500/"+code+".png";
                JSONObject competitor=c.getJSONArray("competitors").getJSONObject(side);
                competitor.getJSONObject("team").put("shortDisplayName",shortNames[groupIndex][side]).put("logo",url).put("abbreviation",code.toUpperCase(Locale.US));
                competitor.put("score",pair[9+side]);
                try(InputStream in=getContext().getAssets().open(code+".png")){cache.put(url,teamLogo(in));}
            }
            groupIndex++;
            write(new File(dir,pair[0]+"-"+fmt(date(0,12),"yyyyMMdd")+".json"),new JSONObject().put("events",new JSONArray().put(event)).toString());
        }
        JSONObject fight=new JSONObject().put("id","home-qa").put("name","QA Fight Night").put("date",iso(date(1,21))).put("status",new JSONObject().put("type",new JSONObject().put("state","pre"))).put("competitions",new JSONArray());
        write(new File(getTargetContext().getCacheDir(),"fight-pfl.json"),new JSONObject().put("leagues",new JSONArray()).put("events",new JSONArray().put(fight)).toString());
        for(File file:dir.listFiles())file.setLastModified(System.currentTimeMillis()+3600000);
    }
    private Activity launch(String activity,String mode){
        Intent i=new Intent().setClassName(getTargetContext(),pkg+"."+activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if(mode!=null)i.putExtra("mode",mode);
        return startActivitySync(i);
    }
    private void await(String what,Callable<Boolean> test)throws Exception{
        long end=SystemClock.uptimeMillis()+22000;
        while(SystemClock.uptimeMillis()<end){if(ui(test))return;Thread.sleep(80);}
        throw new AssertionError(what);
    }
    private View find(View v,String key,boolean starts,boolean tag){
        Object val=tag?v.getTag():v.getContentDescription();
        if(val!=null&&(starts?val.toString().startsWith(key):val.toString().equals(key)))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int n=0;n<g.getChildCount();n++){View hit=find(g.getChildAt(n),key,starts,tag);if(hit!=null)return hit;}}
        return null;
    }
    private View root(Activity a){return a.getWindow().getDecorView();}
    private View button(Activity a,String label){return find(root(a),label,true,false);}
    private View card(Activity a,String key){return find(root(a),key,false,true);}
    private boolean text(View v,String label){
        if(v instanceof TextView && ((TextView)v).getText().toString().contains(label))return true;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int n=0;n<g.getChildCount();n++)if(text(g.getChildAt(n),label))return true;}
        return false;
    }
    private void focus(View v)throws Exception{ok(v!=null,"control exists");ui(()->{v.requestFocusFromTouch();return null;});await("remote focus",v::hasFocus);}
    private void click(View v)throws Exception{focus(v);sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);waitForIdleSync();}
    private void finishActivity(Activity a)throws Exception{ui(()->{a.finish();return null;});waitForIdleSync();}
    private void shot(Activity a,String name)throws Exception{
        await("visible "+name,()->root(a).isShown()&&root(a).getWidth()>0&&a.hasWindowFocus());waitForIdleSync();Thread.sleep(160);
        int w=ui(()->root(a).getWidth()),h=ui(()->root(a).getHeight());
        Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
        CountDownLatch copied=new CountDownLatch(1);int[] result={-1};
        ui(()->{PixelCopy.request(a.getWindow(),image,r->{result[0]=r;copied.countDown();},new Handler(Looper.getMainLooper()));return null;});
        ok(copied.await(12,TimeUnit.SECONDS)&&result[0]==PixelCopy.SUCCESS,"window surface "+name+" result="+result[0]);
        try(FileOutputStream f=new FileOutputStream(new File(output,name+".png"))){ok(image.compress(Bitmap.CompressFormat.PNG,100,f),"PNG");}
        image.recycle();metric("capture "+name+" "+w+"x"+h);
    }
    private void chooseSport(Activity a,String name)throws Exception{
        click(ui(()->button(a,"Filter events by sport")));
        await("sport selector",()->value(a,"sportDialog")!=null);
        AlertDialog dialog=ui(()->(AlertDialog)value(a,"sportDialog"));
        ListView list=ui(dialog::getListView);
        ui(()->{
            for(int i=0;i<list.getCount();i++)if(name.equals(list.getItemAtPosition(i))){
                list.performItemClick(null,i,list.getItemIdAtPosition(i));return null;
            }
            throw new AssertionError("missing sport "+name);
        });
        await("selected "+name,()->a.hasWindowFocus()&&button(a,"Filter events by sport: "+name)!=null);
    }
    private int loadedLogos(View v){
        if(v instanceof ImageView)return ((ImageView)v).getDrawable()==null?0:1;
        int count=0;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++)count+=loadedLogos(group.getChildAt(i));
        }
        return count;
    }
    private boolean readable(View v){
        if(v instanceof TextView){
            TextView t=(TextView)v;
            if(t.getVisibility()!=View.VISIBLE||t.getText().length()==0)return true;
            android.text.Layout l=t.getLayout();if(l==null||l.getLineCount()==0)return false;
            int last=l.getLineCount()-1;
            return l.getLineEnd(last)>=t.getText().length()&&l.getEllipsisCount(last)==0&&l.getLineBottom(last)<=t.getHeight()-t.getPaddingTop()-t.getPaddingBottom()+1;
        }
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(!readable(g.getChildAt(i)))return false;}
        return true;
    }
    private void home(String mode)throws Exception{
        seed();
        final Activity a=launch("MainActivity",null);View dashboard=ui(()->a.findViewById(android.R.id.content) instanceof ViewGroup?((ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0):null);
        await("today's recorded club schedule",()->card(a,"game:NFL/showcase")!=null && text(root(a),"TODAY’S EVENTS"));
        await("weather fallback text fits",()->readable((View)value(dashboard,"weather")));
        await("both club crests for each prioritized league",()->{
            for(String league:new String[]{"NFL","NBA","NHL","MLB"}){
                View event=card(a,"game:"+league+"/showcase");if(event==null || loadedLogos(event)!=2)return false;
            }
            return true;
        });
        if(mode.equals("mobile")){ok(ui(()->root(a).getHeight())>ui(()->root(a).getWidth()),"portrait window");shot(a,"Mobile-Home");finishActivity(a);return;}
        focus(ui(()->button(a,"Search")));
        if(mode.equals("4k")){ok(ui(()->root(a).getWidth())==3840 && ui(()->root(a).getHeight())==2160,"native 3840x2160 window");shot(a,"TV-Home-4K");finishActivity(a);return;}
        shot(a,"TV-Home-Today");
        await("audit populated rail",()->card(a,"game:MLB/showcase")!=null);
        ViewGroup rail=(ViewGroup)value(dashboard,"rail");
        String[] expected={"NFL","NBA","NHL","MLB"};
        for(int index=0;index<expected.length;index++){
            final int n=index;View v=ui(()->rail.getChildAt(n));
            ok(("game:"+expected[index]+"/showcase").equals(ui(v::getTag)),"league priority "+expected[index]);
            ok(ui(()->readable(v)),"all card text fits for "+expected[index]);
        }
        chooseSport(a,"NBA");
        await("only NBA showing",()->rail.getChildCount()==1 && card(a,"game:NBA/showcase")!=null);
        shot(a,"TV-Home-Filtered");
        click(ui(()->button(a,"Next date")));
        await("NBA stays selected on date change",()->text(root(a),"No NBA events scheduled for"));
        chooseSport(a,"NFL");await("tomorrow NFL",()->card(a,"game:NFL/accept-0")!=null);
        click(ui(()->button(a,"Today")));chooseSport(a,"All Sports");
        await("priority restored",()->card(a,"game:MLB/showcase")!=null);
        metric("sport filter, date retention, priority and complete visible glyph layouts passed");
        focus(ui(()->button(a,"Search")));
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);await("focus moved to Settings",()->button(a,"Settings").hasFocus());
        shot(a,"TV-Header-Settings-Focus");
        click(ui(()->button(a,"Next date")));
        final String tomorrow=fmt(date(1,12),"EEE, MMM d").toUpperCase(Locale.US)+" EVENTS";
        await("next date and schedule",()->text(root(a),tomorrow)&&card(a,"game:NFL/accept-0")!=null);
        ok(ui(()->((ViewGroup)a.findViewById(android.R.id.content)).getChildAt(0)==dashboard),"Home instance retained");
        shot(a,"TV-Home-Selected-Date");
        for(int i=0;i<4;i++){click(ui(()->button(a,"Next date")));click(ui(()->button(a,"Previous date")));}
        await("last date wins",()->text(root(a),tomorrow)&&card(a,"game:NFL/accept-0")!=null);
        View first=ui(()->card(a,"game:NFL/accept-0"));focus(first);
        for(int i=0;i<8;i++)sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        await("scrolled event focus",()->a.getCurrentFocus()!=null && String.valueOf(a.getCurrentFocus().getTag()).startsWith("game:"));
        final String selected=ui(()->(String)a.getCurrentFocus().getTag());
        final HorizontalScrollView wall=(HorizontalScrollView)value(dashboard,"wall");
        Thread.sleep(600);final int offset=ui(wall::getScrollX);ok(offset>0,"event rail scrolled");
        Instrumentation.ActivityMonitor monitor=addMonitor(pkg+".PlayerActivity",null,false);
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        Activity details=waitForMonitorWithTimeout(monitor,10000);removeMonitor(monitor);ok(details!=null,"matchup launched");
        ok(selected.equals("game:"+details.getIntent().getStringExtra("home-event-id")),"exact event ID");
        ok(fmt(details.getIntent().getLongExtra("home-schedule-day",0),"yyyyMMdd").equals(fmt(date(1,12),"yyyyMMdd")),"deep link Pacific day");
        await("matchup loaded on the selected day",()->text(root(details),"Home test"));
        shot(details,"TV-Game-Day");
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        await("same date, card and scroll restored",()->a.hasWindowFocus()&&text(root(a),tomorrow)&&selected.equals(String.valueOf(a.getCurrentFocus()==null?null:a.getCurrentFocus().getTag()))&&Math.abs(wall.getScrollX()-offset)<4);
        metric("restored event "+selected+" at offset "+offset);
        for(int i=0;i<18 && ui(()->card(a,"fight:PFL/home-qa")==null);i++)sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        if(ui(()->card(a,"fight:PFL/home-qa")==null)){
            Object currentRows=ui(()->value(dashboard,"rendered"));metric("date rows after remote progression: "+String.valueOf(currentRows));
        }
        await("Fight Night card",()->card(a,"fight:PFL/home-qa")!=null);
        monitor=addMonitor(pkg+".PlayerActivity",null,false);
        click(ui(()->card(a,"fight:PFL/home-qa")));Activity fight=waitForMonitorWithTimeout(monitor,10000);removeMonitor(monitor);
        ok(fight!=null&&"PFL/home-qa".equals(fight.getIntent().getStringExtra("fight-id")),"exact Fight Night ID");
        await("Fight Night matchup",()->text(root(fight),"QA Fight Night"));shot(fight,"TV-Fight-Night");sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        await("Home after fight",a::hasWindowFocus);
        click(ui(()->button(a,"Next date")));
        await("verified empty day",()->text(root(a),"No events scheduled for"));shot(a,"TV-Home-Empty-Date");
        click(ui(()->button(a,"Today")));await("quick return to today",()->text(root(a),"TODAY’S EVENTS") && card(a,"game:NFL/showcase")!=null);
        click(ui(()->button(a,"Choose date on calendar")));await("system date picker opens",()->!a.hasWindowFocus());
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);await("calendar cancelled",a::hasWindowFocus);
        metric("three-card Home, D-pad, rapid dates, calendar, empty state and both detail routes passed");
        finishActivity(a);
    }
    private void displayShot(String name)throws Exception{
        Thread.sleep(320);
        Bitmap pixels=getUiAutomation().takeScreenshot();
        ok(pixels!=null,"Android display capture");
        try(FileOutputStream file=new FileOutputStream(new File(output,name+".png"))){ok(pixels.compress(Bitmap.CompressFormat.PNG,100,file),"PNG");}
        metric("capture "+name+" "+pixels.getWidth()+"x"+pixels.getHeight());pixels.recycle();
    }
    private void overlays()throws Exception{
        seed();Activity a=launch("MainActivity",null);
        await("interactive Home",()->card(a,"game:NBA/showcase")!=null);
        click(ui(()->button(a,"Filter events by sport")));
        await("sport list visible",()->value(a,"sportDialog")!=null && !a.hasWindowFocus());
        displayShot("TV-Sport-Selector");sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        await("returned from sports",a::hasWindowFocus);finishActivity(a);
        Activity search=launch("PlayerActivity","search");
        await("search field over Live TV",()->button(search,"Search")!=null && !search.hasWindowFocus());
        displayShot("TV-Search");sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        finishActivity(search);
        Activity multi=launch("PlayerActivity","multi");
        await("immersive two-window workspace",()->((List<?>)call(multi,"getTileViews")).size()==2);
        ok(ui(()->button(multi,"Search")==null),"no standard header on MultiView");
        shot(multi,"TV-MultiView-Workspace");finishActivity(multi);
    }
    private void tabs()throws Exception{
        Activity a=launch("PlayerActivity","live");
        await("live navigation ready",()->button(a,"Live TV")!=null && button(a,"Sports")!=null);
        focus(ui(()->button(a,"Live TV")));shot(a,"TV-Live-Tab");
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        await("focus moved from Live TV to Sports",()->button(a,"Sports").hasFocus() && !button(a,"Live TV").hasFocus());
        shot(a,"TV-Sports-Tab");finishActivity(a);
    }
    private void drawTime(Activity a,String name,Callable<Void> action,Callable<Boolean> ready)throws Exception{
        View root=root(a); CountDownLatch latch=new CountDownLatch(1);
        long[] times=new long[2];
        ViewTreeObserver.OnDrawListener listener=()->{try{if(times[1]==0&&ready.call()){times[1]=SystemClock.elapsedRealtimeNanos();latch.countDown();}}catch(Exception ex){throw new RuntimeException(ex);}};
        ui(()->{root.getViewTreeObserver().addOnDrawListener(listener);times[0]=SystemClock.elapsedRealtimeNanos();action.call();return null;});
        boolean done=latch.await(12,TimeUnit.SECONDS);
        ui(()->{root.getViewTreeObserver().removeOnDrawListener(listener);return null;});
        ok(done,name);metric(name+"="+((times[1]-times[0])/1000000.0));
    }
    private String clipEntry(String id,String title,String channel,long upload,Long event){
        String evidence=event==null?"":"<media:group><media:description>Game played: "+iso(event)+"</media:description></media:group>";
        return "<entry><yt:videoId>"+id+"</yt:videoId><yt:channelId>"+channel+"</yt:channelId><title>"+title+
            "</title><published>"+iso(upload)+"</published>"+evidence+"</entry>";
    }
    private void freshness()throws Exception{
        long now=System.currentTimeMillis(),yesterday=date(0,0)-60000,window=72L*3600000;
        String today="verified001",recent="verified002",archive="archived001",unknown="unknown0001",combat="oldfight001";
        Object catalog=type("HighlightCatalog").getField("INSTANCE").get(null);
        List<?> sources=(List<?>)call(catalog,"getSources");
        File folder=new File(getTargetContext().getCacheDir(),"highlights-v1");folder.mkdirs();
        SharedPreferences.Editor prefs=getTargetContext().getSharedPreferences("highlights-http-v1",0).edit();
        String first=null;
        for(Object source:sources){
            String ch=(String)call(source,"getChannel"),league=(String)call(source,"getLeague");
            String clips="";
            if(ch.equals("UCDVYQ4Zhbm3S2dlz7P1GBDg")){
                first=ch;
                String entry=clipEntry(today,"Today's fixture highlights",ch,now,now);
                clips=entry+entry+clipEntry(recent,"Previous game highlights",ch,now,yesterday)+
                    clipEntry(archive,"Old game highlights",ch,now,now-window-1)+
                    clipEntry(unknown,"Unverified game highlights",ch,now,null);
            }
            if(league.equals("UFC")||league.equals("Boxing"))clips+=clipEntry(combat,"From the vault: Fight highlights",ch,now,now);
            write(new File(folder,ch),"<feed><yt:channelId>"+ch+"</yt:channelId>"+clips+"</feed>");
            prefs.putLong(ch,now+1800000);
        }
        ok(prefs.commit(),"fixture cache prepared");
        Activity a=launch("HighlightsActivity",null);
        await("both event-date shelves",()->card(a,today)!=null&&card(a,recent)!=null);
        ok(ui(()->card(a,archive)==null&&card(a,unknown)==null&&card(a,combat)==null),"rejected expired, undated and archival clips");
        click(ui(()->card(a,"view-all:0")));
        await("today grid has one verified clip",()->((GridView)value(a,"grid")).getCount()==1);
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);waitForIdleSync();
        click(ui(()->card(a,"view-all:1")));
        await("recent grid has one verified clip",()->((GridView)value(a,"grid")).getCount()==1);
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);waitForIdleSync();
        click(ui(()->card(a,"filter:UFC")));
        await("verified-empty shelf",()->card(a,today)==null && text(root(a),"No recent highlights available"));
        click(ui(()->card(a,"view-all:1")));
        await("verified-empty grid",()->((GridView)value(a,"grid")).getCount()==0 && ((View)value(a,"gridEmpty")).isShown());
        shot(a,"Highlights-Empty");
        try(Scanner entries=new Scanner(new File(folder,first),"UTF-8").useDelimiter("\\A")){
            String raw=entries.next();ok(!raw.contains(unknown)&&!raw.contains(archive)&&raw.indexOf(today)==raw.lastIndexOf(today),"purged cached expired, duplicate and unknown entries");
        }
        metric("verified current/recent shelves, deduplication, cache eviction, filtered empty View All and archival combat exclusion");
        finishActivity(a);
    }
    private void guideCapture()throws Exception{
        Activity a=launch("PlayerActivity","timeline");
        await("Guide grid drawn",()->value(a,"officialGuide")!=null && ((ListView)call(value(a,"officialGuide"),"getGrid")).getChildCount()>0);
        Thread.sleep(1200);
        displayShot("Guide-alignment");
        finishActivity(a);
    }
    private void performance()throws Exception{
        seed();long begin=SystemClock.elapsedRealtimeNanos(); Activity a=launch("MainActivity",null);
        await("Home controls ready",()->a.hasWindowFocus()&&button(a,"Search").isLaidOut()&&button(a,"Search").isFocusable());
        metric("home_controls_ready_ms="+((SystemClock.elapsedRealtimeNanos()-begin)/1000000.0));
        await("cached rail",()->card(a,"game:NBA/showcase")!=null);
        for(int turn=0;turn<6;turn++){
            final String target=turn%2==0?"NBA":"All Sports";
            click(ui(()->button(a,"Filter events by sport")));
            AlertDialog dialog=ui(()->(AlertDialog)value(a,"sportDialog"));ListView list=ui(dialog::getListView);
            drawTime(a,"home_filter_draw_ms",()->{
                for(int i=0;i<list.getCount();i++)if(target.equals(list.getItemAtPosition(i))){list.performItemClick(null,i,list.getItemIdAtPosition(i));break;}return null;
            },()->a.hasWindowFocus()&&button(a,"Filter events by sport: "+target)!=null && (card(a,"game:NFL/showcase")==null)==target.equals("NBA"));
        }
        focus(ui(()->button(a,"Search")));
        List<Long> frameTimes=Collections.synchronizedList(new ArrayList<>());
        Window.OnFrameMetricsAvailableListener listener=(w,m,d)->frameTimes.add(m.getMetric(FrameMetrics.TOTAL_DURATION));
        ui(()->{a.getWindow().addOnFrameMetricsAvailableListener(listener,new Handler(Looper.getMainLooper()));return null;});
        for(int i=0;i<36;i++)sendKeyDownUpSync(i%2==0?KeyEvent.KEYCODE_DPAD_RIGHT:KeyEvent.KEYCODE_DPAD_LEFT);
        waitForIdleSync();ui(()->{a.getWindow().removeOnFrameMetricsAvailableListener(listener);return null;});
        synchronized(frameTimes){for(long n:frameTimes)if(n>0)metric("nav_frame_ms="+(n/1000000.0));}
        finishActivity(a);
        Activity live=launch("PlayerActivity","live");await("live fixture",()->((List<?>)call(live,"getFiltered")).size()==5&&call(live,"getPlaying")!=null);
        for(int i=0;i<5;i++){
            drawTime(live,"search_five_draw_ms",()->{call(live,"setQuery","Fixture 3");call(live,"renderLists");return null;},()->((List<?>)call(live,"getFiltered")).size()==1);
            ui(()->{call(live,"setQuery","");call(live,"renderLists");return null;});waitForIdleSync();
        }
        Method open=null;for(Method m:live.getClass().getDeclaredMethods())if(m.getName().equals("openQuick"))open=m;
        final Method quick=open;quick.setAccessible(true);
        for(int i=0;i<5;i++){
            drawTime(live,"quick_draw_ms",()->{quick.invoke(live,call(live,"getPlaying"));return null;},()->text(root(live),"Recent Channels")&&value(live,"quick")!=null);
            ui(()->{call(value(live,"quick"),"dismiss");return null;});waitForIdleSync();
        }
        finishActivity(live);
    }
    private void sections()throws Exception{
        seed();
        for(String mode:new String[]{"live","sports","favorites","timeline","settings","recent","highlights"}){
            Activity a=launch(mode.equals("highlights")?"HighlightsActivity":"PlayerActivity",mode);
            if(mode.equals("timeline"))await("guide surface",()->value(a,"officialGuide")!=null);
            else if(mode.equals("live")||mode.equals("sports")||mode.equals("favorites"))await("board "+mode,()->button(a,"Search")!=null);
            String name=mode.substring(0,1).toUpperCase(Locale.US)+mode.substring(1);
            shot(a,"TV-"+name);finishActivity(a);
        }
    }
    @Override public void onStart(){Bundle result=new Bundle();int code=0;
        try{output=new File(getTargetContext().getExternalFilesDir(null),"dashboard-shots");ok(output.isDirectory()||output.mkdirs(),"capture directory");
            String mode=args.getString("run","home");
            if(mode.equals("freshness"))freshness();else if(mode.equals("guideCapture"))guideCapture();else if(mode.equals("performance"))performance();else if(mode.equals("tabs"))tabs();else if(mode.equals("sections"))sections();else if(mode.equals("overlays"))overlays();else home(mode);
            code=-1;result.putString("status","PASS");
        }catch(Throwable e){StringWriter w=new StringWriter();e.printStackTrace(new PrintWriter(w));result.putString("failure",w.toString());}
        finish(code,result);
    }
}
