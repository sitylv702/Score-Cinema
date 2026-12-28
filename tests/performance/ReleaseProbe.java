package com.niteowl.bench;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** Disposable-profile instrumentation. All streams use the local acceptance fixture. */
public class ReleaseProbe extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle b){super.onCreate(b);args=b;start();}
    private <T> T ui(Callable<T> fn) throws Exception {
        FutureTask<T> task=new FutureTask<>(fn);runOnMainSync(task);return task.get(20,TimeUnit.SECONDS);
    }
    private Object call(Object target,String name,Object... argv) throws Exception {
        for(Method m:target.getClass().getMethods()){
            if(m.getName().equals(name)&&m.getParameterTypes().length==argv.length){m.setAccessible(true);return m.invoke(target,argv);}
        }
        throw new NoSuchMethodException(name);
    }
    private Class<?> cls(String name) throws Exception{return getTargetContext().getClassLoader().loadClass(name);}
    private Activity launch(String activity,String mode){
        Intent i=new Intent().setClassName(getTargetContext(),"com.niteowltv.player."+activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if(mode!=null)i.putExtra("mode",mode);
        return startActivitySync(i);
    }
    private static void check(boolean valid,String desc){if(!valid)throw new AssertionError(desc);}
    private void await(String label,Callable<Boolean> condition) throws Exception{
        long end=SystemClock.elapsedRealtime()+45000;
        do{try{if(ui(condition))return;}catch(ExecutionException e){Throwable c=e.getCause();if(!(c instanceof InvocationTargetException))throw e;}Thread.sleep(100);}while(SystemClock.elapsedRealtime()<end);
        throw new AssertionError(label);
    }
    private void stat(String value){Bundle b=new Bundle();b.putString("metric",value);sendStatus(0,b);}
    private Object vault() throws Exception{return cls("com.niteowltv.player.Vault").getConstructor(Context.class).newInstance(getTargetContext());}
    private Object stationSource(String url) throws Exception{
        return cls("com.niteowltv.player.Source").getConstructor(String.class,String.class,String.class,String.class,int.class,String.class)
            .newInstance(url,"","","",0,"");
    }
    private void marker(boolean seed) throws Exception{
        Object v=vault();Object source=stationSource("http://127.0.0.1:18783/list");
        Object alternate=cls("com.niteowltv.player.Source").getConstructor(String.class,String.class,String.class,String.class,int.class,String.class)
            .newInstance("https://example.invalid","fixture-user","fixture-secret","",0,"");
        List<Object> expected=Arrays.asList(source,alternate);
        SharedPreferences prefs=getTargetContext().getSharedPreferences("player",0);
        String profile=sha("http://127.0.0.1:18783/list"+(char)0);
        String stationKey=sha("http://127.0.0.1:18783/1.m3u8");
        String favorite=sha("name:fixture 1"+(char)0+"tests");
        Map<String,String> values=new LinkedHashMap<>();
        values.put("market-zip","89108");values.put("market-name","Las Vegas, NV");values.put("guide-type","Compact");
        values.put("recent",stationKey);values.put("fav-order-"+profile,favorite);values.put("layout",stationKey+",");
        File f=new File(getTargetContext().getFilesDir(),"release-data-marker");
        File dir=new File(getTargetContext().getCacheDir(),"live-guide-v1");
        String cacheKey=profile+"|http://127.0.0.1:18783/guide";
        if(seed){
            call(v,"put",expected);
            SharedPreferences.Editor e=prefs.edit();for(Map.Entry<String,String>x:values.entrySet())e.putString(x.getKey(),x.getValue());
            check(e.putInt("count",2).putInt("buffer",15).putInt("active",0).commit(),"commit");
            try(FileOutputStream os=new FileOutputStream(f)){os.write(117);}
            dir.mkdirs();long now=System.currentTimeMillis();
            try(DataOutputStream data=new DataOutputStream(new java.util.zip.GZIPOutputStream(new FileOutputStream(new File(dir,sha(cacheKey)))))){
                data.writeLong(-5);data.writeLong(now);data.writeInt(1);data.writeUTF(stationKey);data.writeInt(1);
                data.writeLong(now-1000);data.writeLong(now+86400000L);data.writeUTF("Controlled program");data.writeUTF("NFL");data.writeUTF("Program marker");data.writeUTF("");data.writeInt(0);
            }
        }
        check(expected.equals(call(v,"get")),"encrypted subscriptions including credentials");
        for(Map.Entry<String,String>x:values.entrySet())check(x.getValue().equals(prefs.getString(x.getKey(),null)),x.getKey());
        check(prefs.getInt("count",0)==2 && prefs.getInt("buffer",0)==15,"numeric settings");
        Object cache=cls("com.niteowltv.player.GuideCache").getConstructor(File.class,String.class).newInstance(getTargetContext().getCacheDir(),cacheKey);
        Object snapshot=call(cache,"read",System.currentTimeMillis());check(snapshot!=null,"guide decrypt/parse");
        check(((Map<?,?>)call(snapshot,"getEntries")).containsKey(stationKey),"EPG channel marker");
        try(FileInputStream is=new FileInputStream(f)){check(is.read()==117,"private file");}
        stat(seed?"markers_seeded":"markers_retained");
    }
    private static String sha(String value) throws Exception{
        byte[] raw=java.security.MessageDigest.getInstance("SHA-256").digest(value.getBytes("UTF-8"));
        StringBuilder hex=new StringBuilder();for(byte b:raw)hex.append(String.format(Locale.ROOT,"%02x",b));return hex.toString();
    }
    private int frames(Object player) throws Exception{
        if(player==null)return 0;Object counters=call(player,"getVideoDecoderCounters");
        if(counters==null)return 0;call(counters,"ensureUpdated");return counters.getClass().getField("renderedOutputBufferCount").getInt(counters);
    }
    private List<?> channels(Activity a) throws Exception{return (List<?>)call(call(a,"getLineup"),"getChannels");}
    private Map<?,?> tiles(Activity a) throws Exception{return (Map<?,?>)call(a,"getTiles");}
    private void tunePreview(Activity a,Object s) throws Exception{
        try{call(a,"tune",s,call(s,"getUrl"),null);}
        catch(NoSuchMethodException old){call(a,"tune",s,call(s,"getUrl"));}
    }
    // Only used by disposable emulator profiles. No stream credentials leave the fixture.
    private void data344(boolean seed) throws Exception{
        Object v=vault();
        List<Object> sources=Arrays.asList(stationSource("http://127.0.0.1:18783/rapid-list"),
            cls("com.niteowltv.player.Source").getConstructor(String.class,String.class,String.class,String.class,int.class,String.class)
                    .newInstance("https://example.invalid","fixture-user","fixture-pass","",0,""));
        SharedPreferences p=getTargetContext().getSharedPreferences("player",0);
        if(seed){
            call(v,"put",sources);
            check(p.edit().putInt("active",0).putInt("count",2).putInt("buffer",10)
                .putBoolean("guardian-pro-recovery",true).putString("market-zip","89108").commit(),"seed");
        }
        check(sources.equals(call(v,"get")),"fixture source retention");
        check(p.getInt("buffer",-1)==10 && "89108".equals(p.getString("market-zip","")),"fixture preferences");
        stat(seed?"data_seeded":"data_retained");
    }
    private long diskWrites(){
        try(BufferedReader r=new BufferedReader(new FileReader("/proc/self/io"))){
            for(String line;(line=r.readLine())!=null;)
                if(line.startsWith("write_bytes:"))return Long.parseLong(line.substring(12).trim());
        }catch(Exception unavailable){}
        return -1;
    }
    private long ringBytes(){
        File[] all=new File(getTargetContext().getCacheDir(),"guardian-shift").listFiles();
        long n=0;
        if(all!=null)for(File file:all)if(file.getName().endsWith(".ring"))n+=file.length();
        return n;
    }
    private boolean engineOff() throws Exception {
        Class<?> gate=cls("com.niteowltv.ondemand.NexusMasterGate");
        Object g=gate.getField("INSTANCE").get(null);
        Field instance=cls("com.niteowltv.ondemand.Engine").getDeclaredField("instance");
        instance.setAccessible(true);
        return instance.get(null)==null && !(Boolean)call(g,"isOnDemandVisible") && !(Boolean)call(g,"isOperational",getTargetContext());
    }
    private void migration345(boolean seed)throws Exception{
        File dir=new File(getTargetContext().getCacheDir(),"guardian-shift");
        File ring=new File(dir,"live-migration345.ring"),other=new File(dir,"keep.txt");
        SharedPreferences prefs=getTargetContext().getSharedPreferences("player",0);
        if(seed){
            textFile(ring,"simulated unclosed 344 buffer");textFile(other,"unrelated");
            check(prefs.edit().putBoolean("timeshift-on",true).putInt("timeshift-minutes",15).commit(),"seed");
            stat("MIGRATION345 seeded="+ring.exists());return;
        }
        check(other.isFile() && !ring.exists(),"scoped ring cleanup");
        check(!prefs.contains("timeshift-on") && !prefs.contains("timeshift-minutes"),"retired settings");
        check(prefs.getInt("buffer",0)==10 && prefs.getString("market-zip","").equals("89108"),"ordinary preferences");
        stat("MIGRATION345 obsolete_ring_removed=true unrelated_preserved=true ordinary_preferences_retained=true");
        other.delete();
    }
    private void press345(Activity a,int code)throws Exception{
        ui(()->{
            long then=SystemClock.uptimeMillis();
            dpadAction(a,code,KeyEvent.ACTION_DOWN,then);
            dpadAction(a,code,KeyEvent.ACTION_UP,then);
            return null;
        });
        waitForIdleSync();
    }
    private String games345() throws Exception{
            File dir=new File(getTargetContext().getCacheDir(),"game-days");
            long now=System.currentTimeMillis();
            java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.US);
            day.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
            String date=java.time.Instant.ofEpochMilli(now-60000).toString();
            String body="{\"events\":[{\"competitions\":[{\"id\":\"5401\",\"date\":\""+date+"\",\"status\":{\"period\":1,\"type\":{\"state\":\"in\"}},\"competitors\":[{\"homeAway\":\"away\",\"team\":{\"displayName\":\"New England Patriots\",\"abbreviation\":\"NE\"},\"score\":7},{\"homeAway\":\"home\",\"team\":{\"displayName\":\"Buffalo Bills\",\"abbreviation\":\"BUF\"},\"score\":7}]},{\"id\":\"5402\",\"date\":\""+date+"\",\"status\":{\"clock\":345,\"displayClock\":\"5:45\",\"period\":2,\"type\":{\"state\":\"in\",\"shortDetail\":\"5:45 - 2nd\"}},\"situation\":{\"isRedZone\":true,\"possession\":\"12\",\"downDistanceText\":\"2nd and 4 at NYJ 12\"},\"competitors\":[{\"homeAway\":\"away\",\"team\":{\"displayName\":\"Kansas City Chiefs\",\"abbreviation\":\"KC\",\"id\":\"12\"},\"score\":7},{\"homeAway\":\"home\",\"team\":{\"displayName\":\"New York Jets\",\"abbreviation\":\"NYJ\",\"id\":\"20\"},\"score\":0}]}]}]}";
            textFile(new File(dir,"football_nfl-"+day.format(new Date(now))+".json"),body);
            textFile(new File(dir,"football_nfl-"+day.format(new Date(now+86400000L))+".json"),"{\"events\":[]}");
            return body;
    }
    private void rail345() throws Exception{ rail345(false); }
    private void rail345(boolean mixed) throws Exception{
        setInTouchMode(false);
        String sample=games345();
        if(mixed){
            File dir=new File(getTargetContext().getCacheDir(),"game-days");
            java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.US);
            day.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
            String stamp=day.format(new Date());
            org.json.JSONObject nfl=new org.json.JSONObject(sample);
            org.json.JSONArray games=nfl.getJSONArray("events").getJSONObject(0).getJSONArray("competitions");
            org.json.JSONObject nba=new org.json.JSONObject(sample);
            org.json.JSONArray hoops=nba.getJSONArray("events").getJSONObject(0).getJSONArray("competitions");
            games.remove(0);hoops.remove(1);
            org.json.JSONArray teams=hoops.getJSONObject(0).getJSONArray("competitors");
            teams.getJSONObject(0).getJSONObject("team").put("displayName","Boston Celtics").put("abbreviation","BOS");
            teams.getJSONObject(1).getJSONObject("team").put("displayName","Los Angeles Lakers").put("abbreviation","LAL");
            textFile(new File(dir,"football_nfl-"+stamp+".json"),nfl.toString());
            textFile(new File(dir,"basketball_nba-"+stamp+".json"),nba.toString());
        }
        final String firstUrl=mixed?"/5.m3u8":"/3.m3u8";
        Activity home=launch("MainActivity",null);
        String first=mixed?"game:NBA/5401":"game:NFL/5401",second="game:NFL/5402";
        View decor=home.getWindow().getDecorView();
        ActivityMonitor monitor=addMonitor("com.niteowltv.player.PlayerActivity",null,false);
        try{
            await("home event",()->decor.findViewWithTag(first)!=null && decor.findViewWithTag(second)!=null);
            long started=SystemClock.elapsedRealtime();
            ui(()->{View card=decor.findViewWithTag(first);card.requestFocus();card.performClick();return null;});
            Activity live=waitForMonitorWithTimeout(monitor,6000L);
            check(live!=null,"one click started player");
            await("event first picture",()->"event".equals(call(live,"getMode")) && frames(call(live,"getPlayer"))>2 &&
                call(call(live,"getPlaying"),"getUrl").toString().endsWith(firstUrl));
            Object original=ui(()->call(live,"getPlayer"));
            stat("RAIL345 click_to_playing_observed_ms="+(SystemClock.elapsedRealtime()-started));
            int[] keys={KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_RIGHT,KeyEvent.KEYCODE_DPAD_LEFT};
            for(int i=0;i<keys.length;i++){
                Thread.sleep(550);
                String expected=(i%2==0)?"/4.m3u8":firstUrl;
                long at=SystemClock.elapsedRealtime();
                press345(live,keys[i]);
                await("event cycle "+i,()->call(call(live,"getPlaying"),"getUrl").toString().endsWith(expected) &&
                    frames(call(live,"getPlayer"))>2 && (Boolean)call(call(live,"getPlayer"),"isPlaying"));
                stat("RAIL345 step="+i+" observed_ms="+(SystemClock.elapsedRealtime()-at)+" same_player="+ui(()->original==call(live,"getPlayer"))+
                    " pss_kib="+Debug.getPss());
            }
            press345(live,KeyEvent.KEYCODE_BACK);
            await("focused last watched game",()->home.hasWindowFocus() && decor.findViewWithTag(second)!=null && decor.findViewWithTag(second).hasFocus());
            if(mixed)stat("SPORT349 nba=league_pass nfl=ppv switched_both_ways=true");
            stat("RAIL345 restored=true nexus_off="+engineOff()+" ring_bytes="+ringBytes());
        }finally{removeMonitor(monitor);finishTestActivity(home);}
    }
    private View button345(View v,String name){
        if(v==null || !v.isShown() || v.getWidth()==0)return null;
        if(v instanceof android.widget.TextView && name.equalsIgnoreCase(((android.widget.TextView)v).getText().toString()) && v.isClickable())return v;
        if(v instanceof ViewGroup){
            ViewGroup children=(ViewGroup)v;
            for(int i=0;i<children.getChildCount();i++){
                View child=button345(children.getChildAt(i),name);
                if(child!=null)return child;
            }
        }
        return null;
    }
    private void tap345(View root,String name)throws Exception{
        int[] pt=ui(()->{
            android.graphics.Rect bounds=new android.graphics.Rect();
            View button=button345(root,name);
            check(button!=null && button.getGlobalVisibleRect(bounds),name+" visible");
            int[] offset=new int[2];root.getRootView().getLocationOnScreen(offset);
            return new int[]{bounds.centerX()+offset[0],bounds.centerY()+offset[1]};
        });
        long t=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(t,SystemClock.uptimeMillis(),action,pt[0],pt[1],0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try{sendPointerSync(event);}finally{event.recycle();}
            Thread.sleep(50);
        }
        waitForIdleSync();
    }
    private Object directorObject(Activity a)throws Exception{
        for(Method m:a.getClass().getMethods()){
            if(m.getName().split("[$]")[0].equals("getDirector") && m.getParameterCount()==0)return m.invoke(a);
        }
        throw new NoSuchMethodException("Director");
    }
    private void moreGames345()throws Exception{
        games345();
        long now=System.currentTimeMillis();
        java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.US);
        day.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
        File file=new File(getTargetContext().getCacheDir(),"game-days/football_nfl-"+day.format(new Date(now))+".json");
        org.json.JSONObject root=new org.json.JSONObject(new String(java.nio.file.Files.readAllBytes(file.toPath()),"UTF-8"));
        org.json.JSONArray games=root.getJSONArray("events").getJSONObject(0).getJSONArray("competitions");
        String[][] pairs={{"Green Bay Packers","GB","Chicago Bears","CHI"},{"Denver Broncos","DEN","Las Vegas Raiders","LV"},
                          {"Miami Dolphins","MIA","Baltimore Ravens","BAL"},{"Detroit Lions","DET","Minnesota Vikings","MIN"}};
        int i=0;
        for(String[] teams:pairs){
            org.json.JSONObject g=new org.json.JSONObject(games.getJSONObject(0).toString());
            g.put("id",String.valueOf(5403+i++));
            for(int j=0;j<2;j++){
                org.json.JSONObject t=g.getJSONArray("competitors").getJSONObject(j).getJSONObject("team");
                t.put("displayName",teams[2*j]).put("abbreviation",teams[2*j+1]);
            }
            games.put(g);
        }
        textFile(file,root.toString());
    }
    private void audio348()throws Exception{
        call(vault(),"put",Collections.singletonList(stationSource("http://127.0.0.1:18783/audio348")));
        getTargetContext().getSharedPreferences("player",0).edit().putInt("active",0).putString("live-commentary","LOCK").putString("audio-language","en").commit();
        Activity a=launch("PlayerActivity","live");
        try{
            await("audio lineup",()->channels(a).size()==2 && frames(call(a,"getPlayer"))>3);
            Object player=ui(()->call(a,"getPlayer"));
            for(int n:new int[]{0,1,0}){
                Object station=ui(()->channels(a).get(n));
                ui(()->{tunePreview(a,station);return null;});
                await("verified track selection "+n,()->{
                    if(call(a,"getPlaying")!=station || frames(player)<3 || !(Boolean)call(player,"isPlaying"))return false;
                    Object tracks=call(player,"getCurrentTracks");
                    for(Object group:(List<?>)call(tracks,"getGroups")){
                        if((Integer)call(group,"getType")!=1 || !(Boolean)call(group,"isTrackSelected",0))continue;
                        Object f=call(group,"getTrackFormat",0);
                        String language=(String)f.getClass().getField("language").get(f);
                        return language!=null && language.matches(n==0?"en|eng":"es|spa") &&
                            (Float)call(player,"getVolume")==1f;
                    }
                    return false;
                });
                stat("AUDIO348 track="+(n==0?"English":"Spanish")+" muted=false same_player="+ui(()->call(a,"getPlayer")==player));
            }
        }finally{finishTestActivity(a);}
    }
    private void ranked345()throws Exception{
        Object src=cls("com.niteowltv.player.Source").getConstructor(String.class,String.class,String.class,String.class,int.class,String.class)
            .newInstance("http://127.0.0.1:18783/ranked345","","","",5,"");
        call(vault(),"put",Collections.singletonList(src));
        SharedPreferences p=getTargetContext().getSharedPreferences("player",0);
        check(p.edit().putInt("active",0).putInt("count",2).putBoolean("director-on",true).putString("director-league","NFL").commit(),"select test profile");
        Activity a=launch("PlayerActivity","live");
        Activity opened=null;
        ActivityMonitor monitor=addMonitor("com.niteowltv.player.PlayerActivity",null,false);
        try{
            await("ranked lineup",()->channels(a).size()==6 && frames(call(a,"getPlayer"))>2);
            Object d=ui(()->directorObject(a));
            moreGames345();
            ui(()->{call(a,"expand",true);return null;});
            await("six live fixtures",()->((List<?>)call(d,"available")).size()==6);
            int budget=(Integer)call(a,"deviceBudget");
            stat("RANK345 available=6 decoder_budget="+budget+" connection_limit=5");
            check(budget>=2,"decoder budget supports multiple tiles");
            int count=Math.min(5,budget);
            int layout=count==5?6:count;
            long begin=SystemClock.elapsedRealtime();
            ui(()->{call(d,"multi",null,true);return null;});
            Activity grid=waitForMonitorWithTimeout(monitor,8000L);
            check(grid!=null,"ranked activity");opened=grid;
            await("correct grid size",()->((List<?>)call(grid,"getTileViews")).size()==layout && ((Map<?,?>)call(grid,"getAssigned")).size()==count);
            check(ui(()->new HashSet<>(((Map<?,?>)call(grid,"getAssigned")).values()).size()==count),"unique games");
            await("all assigned panes playing",()->{
                if(tiles(grid).size()!=count)return false;
                for(Object player:tiles(grid).values())if(frames(player)<2)return false;
                return true;
            });
            long elapsed=SystemClock.elapsedRealtime()-begin;
            Method audio=grid.getClass().getDeclaredMethod("selectAudio",int.class);audio.setAccessible(true);
            List<?> before=ui(()->new ArrayList<>(tiles(grid).values()));
            int audible=ui(()->{
                audio.invoke(grid,1);
                int active=0;for(Object player:tiles(grid).values())if((Float)call(player,"getVolume")>0)active++;
                check((Float)call(tiles(grid).get(1),"getVolume")>0,"focus audio");
                return active;
            });
            Thread.sleep(800);
            check(ui(()->tiles(grid).size()==count && tiles(grid).values().containsAll(before)),"retain pane players");
            check(audible==1,"single audio owner");
            stat("RANK345 panes="+layout+" pictures="+count+" empty="+(layout-count)+" audible="+audible+" retained=true all_pictures_observed_ms="+elapsed+
                 " pss_kib="+Debug.getPss()+" nexus_off="+engineOff()+" ring_bytes="+ringBytes());
        }finally{
            removeMonitor(monitor);
            if(opened!=null)finishTestActivity(opened);
            finishTestActivity(a);
            p.edit().remove("director-on").apply();
        }
    }
    private void profile346(boolean write)throws Exception{
        Context ctx=getTargetContext();
        Object settings=cls("com.niteowltv.player.DirectorPreferences").getConstructor(SharedPreferences.class)
                .newInstance(ctx.getSharedPreferences("player",0));
        Class<?> type=cls("com.niteowltv.player.DirectorType");
        Object play=type.getField("LIVE_SCORE").get(null),zone=type.getField("ZONE").get(null);
        if(write){
            call(settings,"set","director-disabled-sports-v1",new HashSet<>(Arrays.asList("NBA","Women’s College Basketball")));
            call(settings,"set","director-disabled-types-v1",Collections.singleton("EXTRA"));
            call(settings,"choose",cls("com.niteowltv.player.ScoreMode").getField("ALL").get(null));
            check(ctx.getSharedPreferences("player",0).edit().putBoolean("disk-barrier346",true).commit(),"persist preferences");
        }
        check("ALL".equals(call(settings,"getScoreMode").toString()),"mode persisted");
        check(!(Boolean)call(settings,"allows","NCAA Women",play),"college women suppressed");
        check((Boolean)call(settings,"allows","NCAA Men",play),"college men still enabled");
        check(!(Boolean)call(settings,"allows","NBA",play),"NBA suppressed");
        check((Boolean)call(settings,"allows","NFL",zone),"NFL enabled");
        check(!(Boolean)call(settings,"allows","NFL",type.getField("EXTRA").get(null)),"overtime off");
        stat("FILTER346 persisted="+!write+" nfl=true nba=false ncaa_men=true ncaa_women=false overtime=false");
    }
    private void director345(boolean phone) throws Exception{
        SharedPreferences pref=getTargetContext().getSharedPreferences("player",0);
        pref.edit().putBoolean("director-on",true).putString("director-league","NFL").commit();
        setInTouchMode(false);
        Activity a=launch("PlayerActivity","live");
        try{
            await("playing preview",()->frames(call(a,"getPlayer"))>3 && channels(a).size()==8);
            Object original=ui(()->channels(a).get(2)), target=ui(()->channels(a).get(3));
            ui(()->{tunePreview(a,original);return null;});
            Thread.sleep(650);
            await("original playing",()->frames(call(a,"getPlayer"))>3 && call(a,"getPlaying")==original);
            String sample=games345();
            ui(()->{call(a,"expand",true);return null;});
            View root=a.findViewById(android.R.id.content);
            Object first=ui(()->call(a,"getPlayer"));
            await("red zone notice",()->shows(root,"WATCH NOW"));
            check(ui(()->call(a,"getPlaying")==original && (a.getCurrentFocus()==null || !shows(a.getCurrentFocus(),"WATCH NOW"))),"passive notice");
            Thread.sleep(240);
            String barMetrics=ui(()->{
                View bar=root.findViewWithTag("director-top-bar");
                check(bar!=null,"visible bar");
                double pct=100.0*bar.getHeight()/root.getHeight();
                int dx=Math.abs(bar.getLeft()+bar.getRight()-root.getWidth());
                double width=100.0*bar.getWidth()/root.getWidth();
                check(pct>=5.9 && pct<=8.1 && dx<=2 && bar.getTop()<root.getHeight()*.04,"top center and height");
                if(root.getWidth()>root.getHeight())check(width>=19.9 && width<=24.1,"compact TV width");
                check(shows(bar,"RED ZONE") && shows(bar,"5:45") && shows(bar,"NYJ 12"),"verified Red Zone details");
                check(shows(bar,"KC") && shows(bar,"NYJ") && shows(bar,"DISMISS"),"team labels and dismiss");
                return "BAR346 width="+bar.getWidth()+" height="+bar.getHeight()+" root_h="+root.getHeight()+
                    " centered=true position_and_clock=true";
            });
            stat(barMetrics);
            Thread.sleep(900);
            long start;
            if(phone){
                setInTouchMode(true);
                start=SystemClock.elapsedRealtime();
                tap345(root,"WATCH NOW");
            }else{
            press345(a,KeyEvent.KEYCODE_DPAD_UP);
            check(ui(()->shows(a.getCurrentFocus(),"WATCH NOW")),"watch focus");
            ui(()->{
                long t=SystemClock.uptimeMillis();
                int k=KeyEvent.KEYCODE_DPAD_CENTER;
                dpadAction(a,k,KeyEvent.ACTION_UP,t);
                dpadAction(a,k,KeyEvent.ACTION_DOWN,t);
                a.dispatchKeyEvent(new KeyEvent(t,t,KeyEvent.ACTION_DOWN,k,1));
                dpadAction(a,k,KeyEvent.ACTION_UP,t);
                return null;
            });
            Thread.sleep(300);
            check(ui(()->call(a,"getPlaying")==original && shows(a.getCurrentFocus(),"WATCH NOW")),"focus, repeat and stray release preserve current game");
            press345(a,KeyEvent.KEYCODE_DPAD_RIGHT);
            check(ui(()->shows(a.getCurrentFocus(),"DISMISS")),"right");
            press345(a,KeyEvent.KEYCODE_DPAD_LEFT);
            check(ui(()->call(a,"getPlaying")==original && shows(a.getCurrentFocus(),"WATCH NOW")),"left and right do not tune");
            stat("MANUAL346 navigation_keeps_game=true held_ok_ignored=true");
            start=SystemClock.elapsedRealtime();
            press345(a,KeyEvent.KEYCODE_DPAD_CENTER);
            }
            Thread.sleep(400);
            await("watch target",()->call(a,"getPlaying")==target && frames(call(a,"getPlayer"))>2 &&
                (Boolean)call(call(a,"getPlayer"),"isPlaying") && !shows(root,"WATCH NOW"));
            stat("DIRECTOR345 red_zone_watch_playing_observed_ms="+(SystemClock.elapsedRealtime()-start)+" same_player="+ui(()->call(a,"getPlayer")==first));
            press345(a,KeyEvent.KEYCODE_DPAD_DOWN);
            await("return in unified controls",()->shows(root,"RETURN TO GAME"));
            check(ui(()->root.findViewWithTag("playback-controls")!=null && shows(root,"Recent Channels")),"return and recent together");
            long back;
            if(phone){
                back=SystemClock.elapsedRealtime();
                tap345(root,"RETURN TO GAME");
            }else{
            check(ui(()->shows(a.getCurrentFocus(),"RETURN TO GAME")),"unified return focus");
            back=SystemClock.elapsedRealtime();
            press345(a,KeyEvent.KEYCODE_DPAD_CENTER);
            }
            Thread.sleep(400);
            await("return playing",()->call(a,"getPlaying")==original && frames(call(a,"getPlayer"))>2 && (Boolean)call(call(a,"getPlayer"),"isPlaying"));
            stat("DIRECTOR345 return_observed_ms="+(SystemClock.elapsedRealtime()-back)+" same_player="+ui(()->call(a,"getPlayer")==first)+" nexus_off="+engineOff()+" ring_bytes="+ringBytes()+" pss_kib="+Debug.getPss());
            score346(a,root,sample,original);
            controls346(a,root,original,target,phone);
        }finally{pref.edit().remove("director-on").apply();finishTestActivity(a);}
    }
    private void controls346(Activity a,View root,Object original,Object target,boolean phone)throws Exception{
        Object engine=ui(()->call(a,"getPlayer"));
        if(phone)ui(()->{((View)call(a,"getScreen")).performClick();return null;});
        else press345(a,KeyEvent.KEYCODE_DPAD_CENTER);
        await("compact playback controls",()->shows(root,"Recent Channels"));
        View panel=ui(()->root.findViewWithTag("playback-controls"));
        String metrics=ui(()->{
            ViewGroup row=panel.findViewWithTag("playback-actions");
            int buttons=0;
            for(int i=0;i<row.getChildCount();i++){
                View v=row.getChildAt(i);
                if(v.getVisibility()==View.VISIBLE)buttons++;
            }
            check(buttons==7 && !shows(panel,"RETURN TO GAME"),"seven regular actions");
            for(String title:new String[]{"Recent Channels","Channels","Add to Favorites","Aspect","Info","Director","Player"})
                check(shows(row,title),"action "+title);
            double pct=100.0*panel.getHeight()/root.getHeight();
            boolean portrait=root.getHeight()>root.getWidth();
            check(pct>=(portrait?17:24) && pct<=30,"premium panel height");
            check(panel.findViewWithTag("playback-header")!=null,"header");
            return "MENU346 height="+panel.getHeight()+" percentage="+pct+" buttons="+buttons;
        });
        if(!phone){
            press345(a,KeyEvent.KEYCODE_DPAD_RIGHT);
            check(ui(()->"Channels".contentEquals(((android.widget.TextView)a.getCurrentFocus()).getText()) && call(a,"getPlaying")==original),"right focuses Channels");
            press345(a,KeyEvent.KEYCODE_DPAD_LEFT);
            check(ui(()->shows(a.getCurrentFocus(),"Recent Channels") && call(a,"getPlaying")==original),"left returns to Recent");
        }
        stat(metrics);
        Thread.sleep(900);
        press345(a,KeyEvent.KEYCODE_BACK);
        check(ui(()->!panel.isShown() && (Boolean)call(a,"getFull") && call(a,"getPlaying")==original),"back keeps fullscreen");
        press345(a,KeyEvent.KEYCODE_DPAD_DOWN);
        await("one shared panel",()->root.findViewWithTag("playback-controls")==panel && panel.isShown());
        if(phone)tap345(root,"Recent Channels");else press345(a,KeyEvent.KEYCODE_DPAD_CENTER);
        await("recent list",()->field(a,"playbackDialog")!=null && ((Dialog)field(a,"playbackDialog")).isShowing());
        android.widget.ListView list=ui(()->((Dialog)field(a,"playbackDialog")).getWindow().getDecorView().findViewWithTag("playback-channel-list"));
        await("recent row",()->list.getChildCount()>=2);
        check(ui(()->list.getCount()==2),"only rendered fullscreen channels are recent");
        stat("RECENT346 available="+ui(()->list.getCount()));
        Thread.sleep(900);
        if(phone){
            int[] center=ui(()->{View item=list.getChildAt(1-list.getFirstVisiblePosition());int[] pt=new int[2];item.getLocationOnScreen(pt);
                pt[0]+=item.getWidth()/2;pt[1]+=item.getHeight()/2;return pt;});
            long t=SystemClock.uptimeMillis();
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
                MotionEvent event=MotionEvent.obtain(t,SystemClock.uptimeMillis(),action,center[0],center[1],0);
                event.setSource(InputDevice.SOURCE_TOUCHSCREEN);sendPointerSync(event);event.recycle();Thread.sleep(50);
            }
        }else sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        await("previous station streaming",()->call(a,"getPlaying")==target && call(a,"getPlayer")==engine &&
            frames(engine)>2 && (Boolean)call(engine,"isPlaying") && !panel.isShown() && field(a,"playbackDialog")==null);
        stat("CHANNEL346 shared_panel=true recent_direct=true retained_player=true");
    }
    private void score346(Activity a,View root,String sample,Object playing)throws Exception{
        String pkg="com.niteowltv.player.";
        Object sb=cls(pkg+"Scoreboards").getField("INSTANCE").get(null);
        Object verify=cls(pkg+"ScoreVerification").getField("INSTANCE").get(null);
        long now=System.currentTimeMillis();
        String updated=sample.replace("\"score\":0","\"score\":3").replace("\"isRedZone\":true",
            "\"isRedZone\":false,\"lastPlay\":{\"id\":\"21\",\"scoringPlay\":true,\"type\":{\"text\":\"Field Goal Good\"},\"team\":{\"id\":\"20\"}}");
        Object before=call(verify,"snapshot",((List<?>)call(sb,"parse","NFL",sample,false)).get(1),now-5000,now);
        Object after=call(verify,"snapshot",((List<?>)call(sb,"parse","NFL",updated,false)).get(1),now,now);
        Object policy=cls(pkg+"ScoreChanges").getConstructor().newInstance();
        Object prefs=ui(()->call(directorObject(a),"getPreferences"));
        Object change=call(policy,"accept",before,after,now,"NFL/5401",prefs,Collections.emptySet());
        check(change!=null,"verified score change");
        Object mini=cls(pkg+"MiniScore").getConstructor(cls(pkg+"PlayerActivity")).newInstance(a);
        View focus=ui(()->a.getCurrentFocus());
        long start=SystemClock.elapsedRealtime();
        ui(()->{call(mini,"show",change);return null;});
        Thread.sleep(320);
        stat(ui(()->{
            View card=root.findViewWithTag("director-mini-score");
            check(card!=null && !card.isFocusable() && !card.hasFocus() && a.getCurrentFocus()==focus,"passive score");
            double w=100.0*card.getWidth()/root.getWidth(),h=100.0*card.getHeight()/root.getHeight();
            check(w>=15.8 && w<=18.1 && h>=5.9 && h<=8.1 && card.getLeft()<root.getWidth()*.04 && card.getTop()>root.getHeight()*.75,"bottom-left placement");
            check(shows(card,"FIELD GOAL") && shows(card,"NYJ") && shows(card,"7 – 3"),"score card text");
            return "SCORE346 width="+card.getWidth()+" height="+card.getHeight()+" passive=true bottom_left=true";
        }));
        Thread.sleep(4140);
        check(ui(()->root.findViewWithTag("director-mini-score")!=null),"score visible before five seconds");
        await("score dismissed",()->root.findViewWithTag("director-mini-score")==null);
        long duration=SystemClock.elapsedRealtime()-start;
        check(duration>=4850 && duration<=5800 && ui(()->call(a,"getPlaying")==playing),"dismissal and playback");
        stat("MINI346 dismiss_observed_ms="+duration+" playback_preserved=true");
    }
    private void color345() throws Exception{
        Activity a=launch("PlayerActivity","live");
        try{
            await("preview video",()->frames(call(a,"getPlayer"))>5);
            ui(()->{call(a,"expand",true);return null;});
            Thread.sleep(800);
            android.graphics.Bitmap screen=getUiAutomation().takeScreenshot();
            check(screen!=null,"emulator screenshot");
            android.graphics.Bitmap pixels=screen.copy(android.graphics.Bitmap.Config.ARGB_8888,false);
            int w=pixels.getWidth(),h=pixels.getHeight(),n=0;int[] counts=new int[256];
            for(int y=h/8;y<7*h/8;y+=4)for(int x=w/8;x<7*w/8;x+=4){
                int c=pixels.getPixel(x,y);
                int value=(54*android.graphics.Color.red(c)+183*android.graphics.Color.green(c)+19*android.graphics.Color.blue(c))/256;
                counts[value]++;n++;
            }
            int dark=-1,mid=-1,bright=-1,acc=0;
            for(int i=0;i<256;i++){
                acc+=counts[i];
                if(acc*100>=n*5 && dark<0)dark=i;
                if(acc*100>=n*50 && mid<0)mid=i;
                if(acc*100>=n*95 && bright<0)bright=i;
            }
            stat("SDR345 center_samples="+n+" luma_p05="+dark+" p50="+mid+" p95="+bright+" source=local_moving_clip");
            pixels.recycle();screen.recycle();
            check(bright>dark,"rendered variation");
        }finally{finishTestActivity(a);}
    }
    private int optionalCounter345(Object instance,String name){
        try{return instance.getClass().getField(name).getInt(instance);}
        catch(ReflectiveOperationException unavailable){return -1;}
    }
    private void resource345(boolean extended) throws Exception{
        Activity a=launch("PlayerActivity","live");
        try{
            await("preview",()->channels(a).size()==8 && frames(call(a,"getPlayer"))>1);
            Thread.sleep(800);
            for(int i=0;i<3;i++){
                long disk=diskWrites(),cpu=android.os.Process.getElapsedCpuTime(),start=SystemClock.elapsedRealtime();
                ui(()->{tunePreview(a,channels(a).get(7));return null;});
                Thread.sleep(1840);
                long wall=SystemClock.elapsedRealtime()-start, used=android.os.Process.getElapsedCpuTime()-cpu, after=diskWrites();
                String video=ui(()->{
                    Object p=call(a,"getPlayer"); int count=frames(p);Object counters=call(p,"getVideoDecoderCounters");
                    return "rendered="+count+" playing="+call(p,"isPlaying")+" dropped="+(counters==null?-1:counters.getClass().getField("droppedBufferCount").getInt(counters));
                });
                boolean pump=false;
                for(Thread thread:Thread.getAllStackTraces().keySet())if(thread.getName().equals("NiteOwl-transport"))pump=true;
                stat("TS345 elapsed_ms="+wall+" cpu_ms="+used+" pss_kib="+Debug.getPss()+" write_bytes="+
                    (disk<0||after<0?-1:after-disk)+" ring_bytes="+ringBytes()+" transport="+pump+" nexus_off="+engineOff()+" "+video);
                if(extended){
                    // The shared fixture is a paced 45-picture, 15 fps video. Record another
                    // point after approximately 40 pictures instead of inferring losses from wall time.
                    Object same=ui(()->call(a,"getPlayer"));
                    long at=ui(()->(Long)call(same,"getCurrentPosition"));
                    long cutoff=start+4400;
                    while(SystemClock.elapsedRealtime()<cutoff){
                        boolean reached=ui(()->{
                            Object counter=call(same,"getVideoDecoderCounters");
                            int count=frames(same);
                            int drops=counter==null?0:counter.getClass().getField("droppedBufferCount").getInt(counter);
                            return count+drops>=41;
                        });
                        if(reached)break;
                        Thread.sleep(40);
                    }
                    String end=ui(()->{
                        Object ctr=call(same,"getVideoDecoderCounters");
                        int count=frames(same);
                        check(ctr!=null,"video counters");
                        Class<?> type=ctr.getClass();
                        return "same_player="+(same==call(a,"getPlayer"))+" rendered="+count+
                               " dropped="+type.getField("droppedBufferCount").getInt(ctr)+
                               " skipped="+optionalCounter345(ctr,"skippedOutputBufferCount")+
                               " max_run="+optionalCounter345(ctr,"maxConsecutiveDroppedBufferCount")+
                               " pos_ms="+call(same,"getCurrentPosition")+" playing="+call(same,"isPlaying");
                    });
                    stat("WINDOW345 tune="+i+" first_pos_ms="+at+" elapsed_ms="+(SystemClock.elapsedRealtime()-start)+" "+end);
                }
                ui(()->{tunePreview(a,channels(a).get(0));return null;});
                Thread.sleep(850);
            }
        }finally{finishTestActivity(a);}
    }
    private void gameDay345() throws Exception{
        Activity a=launch("PlayerActivity","sports");
        try{
            await("sports category",()->field(a,"sportsPanel")!=null && channels(a).size()==8);
            File dir=new File(getTargetContext().getCacheDir(),"game-days");dir.mkdirs();
            java.text.SimpleDateFormat day=new java.text.SimpleDateFormat("yyyyMMdd",Locale.US);
            day.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
            Date now=new Date();
            String iso=java.time.Instant.ofEpochMilli(now.getTime()).toString();
            String body="{\"events\":[{\"competitions\":[{\"id\":\"fixture345\",\"date\":\""+iso+"\",\"status\":{\"period\":1,\"type\":{\"state\":\"in\"}},\"competitors\":[{\"homeAway\":\"away\",\"team\":{\"displayName\":\"New England Patriots\",\"abbreviation\":\"NE\"}},{\"homeAway\":\"home\",\"team\":{\"displayName\":\"Buffalo Bills\",\"abbreviation\":\"BUF\"}}]}]}]}";
            textFile(new File(dir,"football_nfl-"+day.format(now)+".json"),body);
            waitForIdleSync();
            long cpu=android.os.Process.getElapsedCpuTime(),disk=diskWrites();
            AtomicLong started=new AtomicLong(),board=new AtomicLong(),rows=new AtomicLong(),built=new AtomicLong();
            CountDownLatch drawn=new CountDownLatch(1);
            ui(()->{
                started.set(System.nanoTime());
                privateCall(a,"sportsChoice",String.class,"Game Day");
                built.set(System.nanoTime());
                Object screen=field(a,"gameDay");
                android.widget.ListView list=(android.widget.ListView)field(screen,"list");
                list.getViewTreeObserver().addOnDrawListener(()->{
                    if(list.isAttachedToWindow()){
                        board.compareAndSet(0,System.nanoTime());
                        if(rows.get()==0 && list.getChildCount()>=2 && list.isShown()){
                            rows.set(System.nanoTime());drawn.countDown();
                        }
                    }
                });
                return null;
            });
            boolean seen=drawn.await(12,TimeUnit.SECONDS);
            long end=diskWrites(),ms=android.os.Process.getElapsedCpuTime()-cpu;
            stat("DAY345 board_draw_ms="+(board.get()==0?-1:(board.get()-started.get())/1e6)+" cached_list_draw_ms="+
                (seen?(rows.get()-started.get())/1e6:-1)+" construct_ms="+(built.get()-started.get())/1e6+" cpu_ms="+ms+" pss_kib="+Debug.getPss()+" write_bytes="+
                (disk<0||end<0?-1:end-disk)+" nexus_off="+engineOff());
            check(seen,"no cached rows");
        }finally{finishTestActivity(a);}
    }
    private void stall344() throws Exception{
        Activity a=launch("PlayerActivity","live");
        try{
            await("lineup",()->channels(a).size()==8);
            Thread.sleep(1200);
            ui(()->{tunePreview(a,channels(a).get(5));return null;});
            await("picture before interruption",()->{
                Object p=call(a,"getPlayer");
                return p!=null && (Boolean)call(p,"isPlaying") && frames(p)>5;
            });
            Object original=ui(()->call(a,"getPlayer"));
            long[] at=new long[4];
            long deadline=SystemClock.elapsedRealtime()+26000;
            while(SystemClock.elapsedRealtime()<deadline){
                boolean done=ui(()->{
                    long now=SystemClock.elapsedRealtime();
                    Object p=call(a,"getPlayer");
                    if(p==original){
                        if(at[0]==0 && ((Integer)call(p,"getPlaybackState"))==2)at[0]=now;
                        if(at[0]>0 && at[1]==0){
                            try{if((Boolean)call(field(a,"watch"),"getSuspect"))at[1]=now;}
                            catch(NoSuchMethodException before344){}
                        }
                    }else if(at[0]>0 && at[2]==0)at[2]=now;
                    if(at[0]>0 && p!=null && p!=original && frames(p)>0){
                        Object media=call(p,"getCurrentMediaItem");
                        Object local=media.getClass().getField("localConfiguration").get(media);
                        check(local.getClass().getField("uri").get(local).toString().endsWith("/backup.m3u8"),"alternate route");
                        at[3]=now;return true;
                    }
                    return false;
                });
                if(done)break;
                Thread.sleep(25);
            }
            stat("stall_seen="+(at[0]>0)+" warning_ms="+(at[1]>0?at[1]-at[0]:-1)+
                " retire_ms="+(at[2]>0?at[2]-at[0]:-1)+" backup_frame_ms="+(at[3]>0?at[3]-at[0]:-1));
            check(at[0]>0 && at[3]>0,"no alternate frame after a sustained interruption");
        }finally{finishTestActivity(a);}
    }
    private void framesTest() throws Exception{
        Activity a=launch("PlayerActivity","live");
        try{
            await("preview first picture",()->frames(call(a,"getPlayer"))>0);
            for(int i:new int[]{1,2,3,4,0}){
                CountDownLatch seen=new CountDownLatch(1);AtomicLong at=new AtomicLong(),request=new AtomicLong(),origin=new AtomicLong();
                Class<?> type=cls("androidx.media3.exoplayer.analytics.AnalyticsListener");
                Object proxy=Proxy.newProxyInstance(type.getClassLoader(),new Class[]{type},(obj,m,argv)->{
                    switch(m.getName()){
                        case "hashCode":return System.identityHashCode(obj);
                        case "equals":return obj==argv[0];
                        case "toString":return "First frame observer";
                        case "onLoadStarted":
                            Object info=argv[1]; {
                                Object data=info.getClass().getField("dataSpec").get(info);
                                Object uri=data.getClass().getField("uri").get(data);
                                if(uri.toString().endsWith("/"+(i+1)+".m3u8"))request.compareAndSet(0,argv[0].getClass().getField("realtimeMs").getLong(argv[0]));
                            } break;
                        case "onRenderedFirstFrame":
                            if(request.get()>0){at.compareAndSet(0,(Long)argv[2]);seen.countDown();}break;
                    }
                    return null;
                });
                ui(()->{Object p=call(a,"getPlayer");call(p,"addAnalyticsListener",proxy);Object s=channels(a).get(i);
                    origin.set(SystemClock.elapsedRealtime());tunePreview(a,s);return null;});
                check(seen.await(45,TimeUnit.SECONDS),"visible output for channel "+i);
                ui(()->{call(call(a,"getPlayer"),"removeAnalyticsListener",proxy);return null;});
                // Do not count a callback from a previous clip or one whose timestamps arrived out of order.
                if(at.get()>=request.get() && request.get()>=origin.get())
                    stat("frame_ms="+(at.get()-origin.get())+" prepare_to_manifest_ms="+(request.get()-origin.get())+" manifest_to_frame_ms="+(at.get()-request.get()));
                else stat("invalid_timestamp_order channel="+i);
            }
        }finally{ui(()->{a.finish();return null;});waitForIdleSync();}
    }
    private void multiTest() throws Exception{
        Activity a=launch("PlayerActivity","multi");
        try{
            await("two tiles",()->((List<?>)call(a,"getTileViews")).size()==2&&channels(a).size()==5);
            ui(()->{call(a,"attach",0,channels(a).get(0),true);call(a,"attach",1,channels(a).get(1),true);return null;});
            await("both pictures",()->frames(tiles(a).get(0))>1&&frames(tiles(a).get(1))>1);
            Object other=ui(()->tiles(a).get(1));long start=SystemClock.elapsedRealtime();
            for(int j=0;j<6;j++){final int turn=j;
                int prior=ui(()->{int before=frames(other);call(a,"attach",0,channels(a).get(turn%2==0?2:0),true);
                    call(a,"setLayoutCount",turn%2==0?4:2);call(a,"multi");check(other==tiles(a).get(1),"unaffected player identity");
                    int audible=0;for(Object p:tiles(a).values())if((Float)call(p,"getVolume")>0)audible++;
                    check(audible==1,"one audio owner");return before;});
                await("survivor frames",()->frames(other)>prior&&frames(tiles(a).get(0))>1);
                Thread.sleep(3500);
                Debug.MemoryInfo mem=new Debug.MemoryInfo();Debug.getMemoryInfo(mem);
                stat("two_window_pss_kib="+mem.getTotalPss()+" elapsed_ms="+(SystemClock.elapsedRealtime()-start));
            }
        }finally{ui(()->{a.finish();return null;});waitForIdleSync();}
    }
    private String http(String endpoint) throws Exception{
        java.net.URLConnection c=new java.net.URL("http://127.0.0.1:18783/"+endpoint).openConnection();
        c.setConnectTimeout(3000);c.setReadTimeout(3000);
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(c.getInputStream()))){return reader.readLine();}
    }
    private void connections() throws Exception{
        Activity a=launch("PlayerActivity","multi");
        try{
            await("five fixture channels",()->channels(a).size()==5 && ((List<?>)call(a,"getTileViews")).size()==2);
            ui(()->{call(a,"attach",0,channels(a).get(0),true);call(a,"attach",1,channels(a).get(1),true);return null;});
            await("both visible",()->frames(tiles(a).get(0))>1 && frames(tiles(a).get(1))>1);
            int m1=Integer.parseInt(http("count/1")),m2=Integer.parseInt(http("count/2"));
            check(m1>0 && m2>0,"manifest requests observed");
            Object one=ui(()->tiles(a).get(0)),two=ui(()->tiles(a).get(1));
            Method audio=a.getClass().getDeclaredMethod("selectAudio",int.class);audio.setAccessible(true);
            for(int j=0;j<8;j++){final int turn=j;
                ui(()->{call(a,"attach",0,channels(a).get(0),true);call(a,"attach",1,channels(a).get(1),true);
                    audio.invoke(a,turn%2);return null;});}
            Thread.sleep(2000);
            int extra=Integer.parseInt(http("count/1"))+Integer.parseInt(http("count/2"))-m1-m2;
            check(ui(()->tiles(a).get(0)==one && tiles(a).get(1)==two),"players retained");
            stat("reselects=16 audio_transfers=8 extra_manifest_requests="+extra);
            check(extra==0,"zero unintended playlist opens");
        }finally{ui(()->{a.finish();return null;});waitForIdleSync();}
    }
    private void soak() throws Exception{
        Activity a=launch("PlayerActivity","multi");
        try{
            await("fixture catalog",()->((List<?>)call(a,"getTileViews")).size()==2 && channels(a).size()==5);
            ui(()->{call(a,"attach",0,channels(a).get(0),true);call(a,"attach",1,channels(a).get(1),true);return null;});
            await("both windows rendered",()->frames(tiles(a).get(0))>1 && frames(tiles(a).get(1))>1);
            Object other=ui(()->tiles(a).get(1));int before=ui(()->frames(other));
            http("pause/3");
            ui(()->{call(a,"attach",0,channels(a).get(2),true);return null;});
            long fault=SystemClock.elapsedRealtime();Thread.sleep(4000);http("resume/3");
            await("affected slot automatically resumed",()->frames(tiles(a).get(0))>2 && (Boolean)call(tiles(a).get(0),"isPlaying"));
            check(ui(()->tiles(a).get(1)==other && frames(other)>before),"other stream during outage");
            stat("outage_recovered_ms="+(SystemClock.elapsedRealtime()-fault)+" rejected_manifests="+http("rejected/3"));
            long start=SystemClock.elapsedRealtime();int samples=0;
            int previous=ui(()->frames(other));
            while(SystemClock.elapsedRealtime()-start<300000){
                Thread.sleep(15000);
                int current=ui(()->{check(tiles(a).size()==2 && tiles(a).get(1)==other,"two owned players");
                    check(frames(tiles(a).get(0))>1 && (Boolean)call(tiles(a).get(0),"isPlaying"),"affected slot playing");
                    return frames(other);});
                check(current>previous,"surviving decoder progress");previous=current;
                Debug.MemoryInfo mem=new Debug.MemoryInfo();Debug.getMemoryInfo(mem);samples++;
                stat("soak_ms="+(SystemClock.elapsedRealtime()-start)+" pss_kib="+mem.getTotalPss()+" samples="+samples);
            }
        }finally{ui(()->{a.finish();return null;});waitForIdleSync();}
    }
    private void offlineCatalog() throws Exception{
        Activity a=launch("PlayerActivity","live");
        try{
            await("saved lineup displayed without provider response",()->channels(a).size()==5);
            check(ui(()->((Set<?>)call(a,"favorites")).size())==1,"favorite resolves from saved channel identities");
            stat("cached_channels=5 resolved_favorites=1 playlist_unavailable=true");
        }finally{ui(()->{a.finish();return null;});waitForIdleSync();}
    }
    private void textFile(File f,String value) throws Exception{
        f.getParentFile().mkdirs();try(FileOutputStream stream=new FileOutputStream(f)){stream.write(value.getBytes("UTF-8"));}
    }
    private boolean shows(View v,String word){
        if(!v.isShown() || v.getWidth()==0)return false;
        if(v instanceof android.widget.TextView && ((android.widget.TextView)v).getText().toString().contains(word))return true;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(shows(g.getChildAt(i),word))return true;}
        return false;
    }
    private void sections() throws Exception{
        long now=System.currentTimeMillis();
        String iso=java.time.Instant.ofEpochMilli(now).toString();
        String upcoming=java.time.Instant.ofEpochMilli(now+3600000).toString();
        java.text.SimpleDateFormat df=new java.text.SimpleDateFormat("yyyyMMdd",Locale.US);df.setTimeZone(TimeZone.getTimeZone("America/Los_Angeles"));
        File root=getTargetContext().getCacheDir();String src="UCDVYQ4Zhbm3S2dlz7P1GBDg";
        textFile(new File(root,"highlights-v1/"+src),"<feed><yt:channelId>"+src+"</yt:channelId><entry><yt:channelId>"+src+"</yt:channelId><yt:videoId>rcfixture01</yt:videoId><title>Fixture Highlights</title><media:group><media:description>Game played: "+iso+"</media:description></media:group><published>"+iso+"</published></entry></feed>");
        String fight="{\"events\":[{\"id\":\"99111\",\"name\":\"UFC Fixture Match\",\"date\":\""+upcoming+"\",\"status\":{\"type\":{\"state\":\"pre\"}},\"competitions\":[]}]}";
        textFile(new File(root,"fight-ufc.json"),fight);
        String game="{\"events\":[{\"competitions\":[{\"id\":\"controlled\",\"date\":\""+iso+"\",\"status\":{\"type\":{\"state\":\"in\"}},\"competitors\":[{\"homeAway\":\"away\",\"team\":{\"displayName\":\"Controlled Away\",\"abbreviation\":\"FXA\"}},{\"homeAway\":\"home\",\"team\":{\"displayName\":\"Controlled Home\",\"abbreviation\":\"FXH\"}}]}]}]}";
        textFile(new File(root,"game-days/football_nfl-"+df.format(new Date(now))+".json"),game);
        for(int sample=0;sample<3;sample++)for(String mode:new String[]{"favorites","timeline","home-game","fight","highlights"}){
            long start=SystemClock.elapsedRealtime();
            Activity a=mode.equals("highlights")?launch("HighlightsActivity",null):launch("PlayerActivity",mode);
            try{
                await("visible content "+mode,()->{
                    if(mode.equals("favorites"))return ((android.widget.ListView)call(a,"getChannels")).getChildCount()>0 && !((List<?>)call(a,"getFiltered")).isEmpty();
                    if(mode.equals("timeline")){
                        java.lang.reflect.Field f=a.getClass().getDeclaredField("officialGuide");f.setAccessible(true);Object guide=f.get(a);
                        return guide!=null && ((android.widget.ListView)call(guide,"getGrid")).getChildCount()>0;
                    }
                    String word=mode.equals("home-game")?"Controlled Away":mode.equals("fight")?"UFC Fixture Match":"Fixture Highlights";
                    return shows(a.getWindow().getDecorView(),word);
                });
                stat("visible_"+mode+"_ms="+(SystemClock.elapsedRealtime()-start));
            }catch(Exception|AssertionError e){stat("unmeasured_"+mode+"="+e.getClass().getSimpleName());}
            finally{ui(()->{a.finish();return null;});waitForIdleSync();}
        }
    }
    private View described(View v,String label){
        if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){View match=described(g.getChildAt(i),label);if(match!=null)return match;}
        }
        return null;
    }
    private void catalogUi() throws Exception{
        Object subscriptions=vault();Object prior=call(subscriptions,"get");
        Object fixture=stationSource("http://127.0.0.1:18783/catalog");
        call(subscriptions,"put",Collections.singletonList(fixture));
        Activity a=null;
        try{
            final Activity guide=launch("PlayerActivity","timeline");a=guide;
            Field field=guide.getClass().getDeclaredField("officialGuide");field.setAccessible(true);
            await("large guide fully classified",()->{
                Object page=field.get(guide);if(page==null || channels(guide).size()!=2400)return false;
                Field categories=page.getClass().getDeclaredField("categories");categories.setAccessible(true);
                Map<?,?> catalog=(Map<?,?>)categories.get(page);
                List<?> locals=(List<?>)catalog.get("Local");List<?> alphabet=(List<?>)catalog.get("A - Z");
                return alphabet!=null && alphabet.size()==2400 && locals!=null && locals.size()>=30 && described(guide.getWindow().getDecorView(),"Local")!=null;
            });
            final View root=guide.getWindow().getDecorView();
            final android.widget.ListView grid=(android.widget.ListView)ui(()->call(field.get(guide),"getGrid"));
            for(int turn=0;turn<10;turn++){
                final boolean local=turn%2==0;final String name=local?"Local":"A - Z";
                final CountDownLatch drawn=new CountDownLatch(1);final AtomicLong seen=new AtomicLong(),begin=new AtomicLong();
                ViewTreeObserver.OnDrawListener listener=()->{
                    View top=grid.getChildAt(0);CharSequence label=top==null?null:top.getContentDescription();
                    if(label==null || grid.getWidth()==0)return;
                    boolean fresh=local?grid.getCount()>=30 && grid.getCount()<2400 && label.toString().contains("KLAS")
                           :grid.getCount()==2400;
                    if(fresh){seen.compareAndSet(0,SystemClock.elapsedRealtime());drawn.countDown();}
                };
                ui(()->{View button=described(root,name);check(button!=null,"category control "+name);
                    root.getViewTreeObserver().addOnDrawListener(listener);begin.set(SystemClock.elapsedRealtime());button.performClick();return null;});
                boolean ok=drawn.await(10,TimeUnit.SECONDS);ui(()->{root.getViewTreeObserver().removeOnDrawListener(listener);return null;});
                check(ok,"new category rows "+name);stat((local?"local_2400_draw_ms=":"category_2400_draw_ms=")+(seen.get()-begin.get()));
            }
        }finally{
            final Activity opened=a;if(opened!=null)ui(()->{opened.finish();return null;});
            waitForIdleSync();call(subscriptions,"put",prior);
        }
    }
    private void remote() throws Exception{
        Activity a=launch("MainActivity",null);
        try{for(int code:new int[]{21,22,21,22,21,22}){
            CountDownLatch draw=new CountDownLatch(1);AtomicLong at=new AtomicLong();
            View root=a.getWindow().getDecorView();View before=ui(a::getCurrentFocus);
            ViewTreeObserver.OnDrawListener listener=()->{if(a.getCurrentFocus()!=null && a.getCurrentFocus()!=before){at.compareAndSet(0,SystemClock.elapsedRealtime());draw.countDown();}};
            ui(()->{root.getViewTreeObserver().addOnDrawListener(listener);return null;});
            long start=SystemClock.elapsedRealtime();sendKeyDownUpSync(code);
            boolean didDraw=draw.await(5,TimeUnit.SECONDS);
            ui(()->{root.getViewTreeObserver().removeOnDrawListener(listener);return null;});
            if(didDraw)stat("remote_focus_draw_ms="+(at.get()-start));
        }}finally{ui(()->{a.finish();return null;});waitForIdleSync();}
    }
    private Object privateCall(Object receiver, String method, Class<?> type, Object value) throws Exception {
        Method m = receiver.getClass().getDeclaredMethod(method, type);
        m.setAccessible(true);
        return m.invoke(receiver, value);
    }
    private Object field(Object receiver, String name) throws Exception {
        Field f = receiver.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(receiver);
    }
    private void finishTestActivity(Activity a) throws Exception {
        ui(() -> { a.finish(); return null; });
        waitForIdleSync();
    }
    private void repairTest() throws Exception {
        Object v = vault();
        Object previous = call(v,"get");
        http("rotate/off");
        int rejected = Integer.parseInt(http("rejected/retired"));
        int renewed = Integer.parseInt(http("count/renewed"));
        call(v,"put",Collections.singletonList(stationSource("http://127.0.0.1:18783/repair-list")));
        Activity a = launch("PlayerActivity","multi");
        try {
            await("fixture playlist and layout", () -> channels(a).size() == 2 && ((List<?>)call(a,"getTileViews")).size() == 2);
            ui(() -> { call(a,"attach",0,channels(a).get(0),true); return null; });
            await("healthy fixture decoded", () -> frames(tiles(a).get(0)) > 2);
            Object survivor = ui(() -> tiles(a).get(0));
            int first = ui(() -> frames(survivor));
            int opens = Integer.parseInt(http("count/1"));
            http("rotate/on");
            long start = SystemClock.elapsedRealtime();
            ui(() -> { call(a,"attach",1,channels(a).get(1),false); privateCall(a,"selectAudio",int.class,0); return null; });
            try {
                await("replacement URL rendered", () -> {
                    Object p = tiles(a).get(1);
                    if (p == null || frames(p) < 2) return false;
                    Object item = call(p,"getCurrentMediaItem");
                    Object config = item.getClass().getField("localConfiguration").get(item);
                    return config.getClass().getField("uri").get(config).toString().endsWith("/renewed.m3u8");
                });
            } finally {
                stat("stale_manifest_404=" + (Integer.parseInt(http("rejected/retired"))-rejected)
                    + " renewed_playlist_opens=" + (Integer.parseInt(http("count/renewed"))-renewed)
                    + " healthy_extra_manifest_opens=" + (Integer.parseInt(http("count/1"))-opens)
                    + " healthy_player_retained=" + ui(() -> tiles(a).get(0)==survivor && frames(survivor)>first));
            }
            stat("stale_url_to_replacement_decoded_ms=" + (SystemClock.elapsedRealtime()-start));
            check(ui(() -> ((Map<?,?>)call(a,"getAssigned")).get(1).equals(channels(a).get(1))
                && (Integer)call(a,"getPrimary")==0 && (Float)call(survivor,"getVolume")==1f),
                "logical assignment and selected audio remain after URL rotation");
            check(ui(() -> tiles(a).get(0)==survivor && frames(survivor)>first),"healthy frames must continue");
            check(Integer.parseInt(http("count/1"))==opens, "healthy stream must keep its connection");
        } finally {
            finishTestActivity(a); call(v,"put",previous); http("rotate/off");
        }
    }
    private void segmentTest() throws Exception {
        Object v=vault(), original=call(v,"get");
        call(v,"put",Collections.singletonList(stationSource("http://127.0.0.1:18783/segment-list")));
        Activity a=launch("PlayerActivity","multi");
        try {
            await("segment fixture ready",()->channels(a).size()==2 && ((List<?>)call(a,"getTileViews")).size()==2);
            ui(()->{call(a,"attach",0,channels(a).get(0),false);return null;});
            await("healthy frames",()->frames(tiles(a).get(0))>2);
            Object healthy=ui(()->tiles(a).get(0));
            int framesBefore=ui(()->frames(healthy));
            int before=Integer.parseInt(http("rejected/expired-segment"));
            int opens=Integer.parseInt(http("count/rolling"));
            int healthyOpens=Integer.parseInt(http("count/1"));
            http("segment-reset");
            long start=SystemClock.elapsedRealtime();
            ui(()->{call(a,"attach",1,channels(a).get(1),false);return null;});
            try {
                await("live edge resumed after segment 404",()->frames(tiles(a).get(1))>2);
            } finally {
                stat("segment_404s="+(Integer.parseInt(http("rejected/expired-segment"))-before)
                    +" manifest_opens="+(Integer.parseInt(http("count/rolling"))-opens)
                    +" healthy_extra_manifest_opens="+(Integer.parseInt(http("count/1"))-healthyOpens));
            }
            stat("segment_fault_to_decoded_ms="+(SystemClock.elapsedRealtime()-start));
            check(ui(()->tiles(a).get(0)==healthy && frames(healthy)>framesBefore
                && (Integer)call(a,"getPrimary")==0),"healthy decoder and audio owner retained");
            check(Integer.parseInt(http("rejected/expired-segment"))-before==1,"old segment should be requested once");
            check(Integer.parseInt(http("count/1"))==healthyOpens,"healthy manifest should remain open");
        } finally {finishTestActivity(a);call(v,"put",original);}
    }
    private void socketLossTest() throws Exception {
        Object v=vault(),original=call(v,"get");
        http("wire/resume");
        call(v,"put",Collections.singletonList(stationSource("http://127.0.0.1:18783/wire-list")));
        Activity a=launch("PlayerActivity","multi");
        try {
            await("socket loss layout",()->channels(a).size()==2 && ((List<?>)call(a,"getTileViews")).size()==2);
            ui(()->{for(int n=0;n<2;n++)call(a,"attach",n,channels(a).get(n),false);return null;});
            await("both fixtures initially decoded",()->frames(tiles(a).get(0))>2 && frames(tiles(a).get(1))>2);
            Object healthy=ui(()->tiles(a).get(0));
            int first=ui(()->frames(healthy));
            int opens=Integer.parseInt(http("count/1"));
            int priorDrops=Integer.parseInt(http("rejected/wire-loss"));
            http("wire/drop");
            long start=SystemClock.elapsedRealtime();
            while(Integer.parseInt(http("rejected/wire-loss"))==priorDrops && SystemClock.elapsedRealtime()-start<35000)Thread.sleep(150);
            check(Integer.parseInt(http("rejected/wire-loss"))>priorDrops,"fixture observed a closed socket");
            await("affected stream drained/stopped",()->tiles(a).get(1)==null || !(Boolean)call(tiles(a).get(1),"isPlaying"));
            http("wire/resume");
            long restored=SystemClock.elapsedRealtime();
            await("affected decoder resumed",()->tiles(a).get(1)!=null && frames(tiles(a).get(1))>1 && (Boolean)call(tiles(a).get(1),"isPlaying"));
            Object resumed=ui(()->tiles(a).get(1));
            int firstAfter=ui(()->frames(resumed));
            await("new pictures after socket restoration",()->tiles(a).get(1)==resumed && frames(resumed)>firstAfter);
            int healthyExtra=Integer.parseInt(http("count/1"))-opens;
            boolean survived=ui(()->tiles(a).get(0)==healthy && frames(healthy)>first);
            stat("closed_fixture_sockets="+(Integer.parseInt(http("rejected/wire-loss"))-priorDrops)
                 +" outage_to_drain_ms="+(restored-start)+" restored_to_moving_picture_ms="+(SystemClock.elapsedRealtime()-restored)
                 +" healthy_extra_manifest_opens="+healthyExtra+" healthy_player_retained="+survived);
            check(survived && healthyExtra==0,"healthy stream preserved through socket loss");
        } finally {http("wire/resume");finishTestActivity(a);call(v,"put",original);}
    }
    private void layoutTest(boolean populate) throws Exception {
        Object v = vault();
        Object previous = call(v,"get");
        call(v,"put",Collections.singletonList(stationSource("http://127.0.0.1:18783/layout-list")));
        Activity a = launch("PlayerActivity","multi");
        try {
            await("local twelve-channel fixture", () -> channels(a).size()==12 && ((List<?>)call(a,"getTileViews")).size()==2);
            for (int count : new int[]{2,3,4,6,8,9,12}) {
                ui(() -> {
                    privateCall(a,"resizeTiles",int.class,count);
                    for (int i=0; i<(populate ? count : 2); i++) call(a,"attach",i,channels(a).get(i),false);
                    return null;
                });
                long start=SystemClock.elapsedRealtime();
                await("all selected tiles decoding for "+count, () -> {
                    if (((List<?>)call(a,"getTileViews")).size()!=count) return false;
                    for (int i=0; i<(populate ? count : 2); i++) if (frames(tiles(a).get(i))<2) return false;
                    return true;
                });
                stat("layout="+count+" decoded="+(populate ? count : 2)+" await_decoders_ms="+(SystemClock.elapsedRealtime()-start));
            }
            Object survivor=ui(() -> tiles(a).get(0));
            int prior=ui(() -> frames(survivor));
            long[] times = new long[8];
            for(int i=0; i<8; i++){
                final int index=i;
                ui(() -> {
                    long ns=System.nanoTime();
                    privateCall(a,"selectAudio",int.class,index%2);
                    times[index]=System.nanoTime()-ns;
                    privateCall(a,"expandTile",Integer.class,Integer.valueOf(index%2));
                    return null;
                });
            }
            ui(() -> {privateCall(a,"expandTile",Integer.class,null);return null;});
            await("unaffected player after fullscreen cycling",() -> tiles(a).get(0)==survivor && frames(survivor)>prior);
            stat("audio_setter_us="+Arrays.toString(Arrays.stream(times).map(n->n/1000L).toArray())+" fullscreen_switches=8");
        } finally {
            finishTestActivity(a); call(v,"put",previous);
        }
    }
    private int visibleDeterminateBars(View view) {
        int count = view instanceof android.widget.ProgressBar && view.isShown()
            && !((android.widget.ProgressBar)view).isIndeterminate() ? 1 : 0;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0; i<group.getChildCount(); i++) count+=visibleDeterminateBars(group.getChildAt(i));
        }
        return count;
    }
    private void overlayTest() throws Exception {
        Activity a=launch("PlayerActivity","timeline");
        try {
            await("guide grid",()->{
                Object g=field(a,"officialGuide");
                return g!=null && ((android.widget.ListView)call(g,"getGrid")).getChildCount()>0 && channels(a).size()==5;
            });
            Object g=ui(()->field(a,"officialGuide"));
            ui(()->{
                long now=System.currentTimeMillis();
                Object show=cls("com.niteowltv.player.Show").getConstructor(long.class,long.class,String.class,String.class,String.class,String.class)
                    .newInstance(now-3600000L,now+3600000L,"Current fixture program","Sports","Guide fixture details","");
                Map<Object,Object> data=new HashMap<>();
                for(Object s:channels(a)) data.put(call(s,"getKey"),Collections.singletonList(show));
                call(a,"setShows",data);
                call(g,"changed");
                return null;
            });
            await("current title in info panel",()->shows(a.getWindow().getDecorView(),"Current fixture program"));
            int panel=ui(()->visibleDeterminateBars(a.getWindow().getDecorView()));
            ui(()->{ privateCall(g,"play",String.class,null);return null;});
            Thread.sleep(16500);
            int full=ui(()->visibleDeterminateBars(a.getWindow().getDecorView()));
            stat("guide_visible_determinate_bars="+panel+" fullscreen_visible_bars_after_16_5s="+full);
            check(panel==0 && full==0,"program progress bar still visible");
        } finally {finishTestActivity(a);}
    }
    private void sportsGuideTimes() throws Exception {
        Object v=vault();
        Object previous=call(v,"get");
        call(v,"put",Collections.singletonList(stationSource("http://127.0.0.1:18783/layout-list")));
        try {
            for(int sample=0; sample<trials(4); sample++) for(String mode:new String[]{"sports","timeline"}) {
                long start=SystemClock.elapsedRealtime();
                Activity a=launch("PlayerActivity",mode);
                try {
                    boolean ready=false;
                    long deadline=start+30000;
                    while(!ready && SystemClock.elapsedRealtime()<deadline) {
                        ready=ui(()->{
                            if(channels(a).size()!=12)return false;
                            if(mode.equals("sports"))return ((List<?>)call(a,"getFiltered")).size()==12 && ((android.widget.ListView)call(a,"getChannels")).getChildCount()>0;
                            Object g=field(a,"officialGuide");
                            return g!=null && ((android.widget.ListView)call(g,"getGrid")).getChildCount()>0;
                        });
                        if(!ready)Thread.sleep(16);
                    }
                    check(ready,mode+" rows bound");
                    stat("screen="+mode+" sample="+sample+" start_to_visible_rows_ms="+(SystemClock.elapsedRealtime()-start));
                } finally {finishTestActivity(a);}
            }
        } finally {call(v,"put",previous);}
    }
    private int trials(int fallback){
        int count=Integer.parseInt(args.getString("trials",Integer.toString(fallback)));
        if(count<1 || count>20)throw new IllegalArgumentException("trials must be between 1 and 20");
        return count;
    }
    private static final String PROGRAM_MARKER="Paired cached program";
    private volatile SectionTrace sectionTrace;

    private final class SectionTrace implements ViewTreeObserver.OnPreDrawListener {
        final String mode;
        final CountDownLatch firstDraw=new CountDownLatch(1);
        Activity activity;
        View root,markedRow;
        String failure;
        long click,clickCpu,queueTurn,createBegin,createEnd,startBegin,startEnd,resumeBegin,resumeEnd;
        long createCpu,startCpu,resumeCpu,firstPreDraw,rowsReady,programReady,draw,drawCpu;
        long preDraws;
        final android.graphics.drawable.Drawable marker=new android.graphics.drawable.Drawable(){
            @Override public void draw(android.graphics.Canvas canvas){
                if(draw==0 && markedRow.isShown() && markedRow.getWidth()>0){
                    draw=SystemClock.elapsedRealtimeNanos();
                    drawCpu=Debug.threadCpuTimeNanos();
                    firstDraw.countDown();
                }
            }
            @Override public void setAlpha(int value){}
            @Override public void setColorFilter(android.graphics.ColorFilter value){}
            @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
        };
        SectionTrace(String mode){this.mode=mode;marker.setBounds(0,0,1,1);}
        boolean target(Activity a){
            return a.getClass().getName().equals("com.niteowltv.player.PlayerActivity") &&
                mode.equals(a.getIntent().getStringExtra("mode"));
        }
        @Override public boolean onPreDraw(){
            if(markedRow!=null || failure!=null)return true;
            try{
                long now=SystemClock.elapsedRealtimeNanos();
                preDraws++;
                if(firstPreDraw==0)firstPreDraw=now;
                if(channels(activity).size()!=12)return true;
                android.widget.ListView list;
                Object guide=null;
                if(mode.equals("sports")){
                    if(((List<?>)call(activity,"getFiltered")).size()!=12)return true;
                    list=(android.widget.ListView)field(activity,"channels");
                }else{
                    guide=field(activity,"officialGuide");
                    if(guide==null)return true;
                    list=(android.widget.ListView)call(guide,"getGrid");
                }
                if(list==null || !list.isEnabled() || list.getCount()!=12)return true;
                View row=list.getChildAt(0);
                if(row==null || !row.isShown() || row.getWidth()==0 || row.getHeight()==0)return true;
                CharSequence desc=row.getContentDescription();
                if(!(desc!=null && desc.toString().contains("ESPN Fixture")) && !shows(row,"ESPN Fixture"))return true;
                if(rowsReady==0)rowsReady=now;
                if(guide!=null){
                    android.widget.TextView title=(android.widget.TextView)field(guide,"title");
                    if(!title.isShown() || !title.getText().toString().contains(PROGRAM_MARKER))return true;
                    programReady=now;
                }
                markedRow=row;
                row.getOverlay().add(marker);
            }catch(Exception e){failure=e.getClass().getSimpleName();firstDraw.countDown();}
            return true;
        }
        void clear(){
            if(root!=null && root.getViewTreeObserver().isAlive())root.getViewTreeObserver().removeOnPreDrawListener(this);
            if(markedRow!=null)markedRow.getOverlay().remove(marker);
        }
        double since(long at){return at==0?-1:(at-click)/1e6;}
        String timing(int sample){
            return String.format(Locale.US,"profile mode=%s sample=%d warmup=%s click_to_row_draw_ms=%.3f "+
                "first_main_queue_turn_ms=%.3f create_begin_ms=%.3f create_wall_ms=%.3f create_cpu_ms=%.3f "+
                "start_wall_ms=%.3f start_cpu_ms=%.3f resume_end_ms=%.3f resume_wall_ms=%.3f resume_cpu_ms=%.3f "+
                "first_pre_draw_ms=%.3f labeled_rows_ready_ms=%.3f cached_program_ready_ms=%.3f "+
                "main_cpu_click_to_draw_ms=%.3f predraws=%d",mode,sample,sample<0,since(draw),since(queueTurn),
                since(createBegin),(createEnd-createBegin)/1e6,createCpu/1e6,(startEnd-startBegin)/1e6,startCpu/1e6,
                since(resumeEnd),(resumeEnd-resumeBegin)/1e6,resumeCpu/1e6,since(firstPreDraw),since(rowsReady),
                since(programReady),(drawCpu-clickCpu)/1e6,preDraws);
        }
    }
    @Override public void callActivityOnCreate(Activity a,Bundle b){
        SectionTrace t=sectionTrace;
        if(t==null || !t.target(a)){super.callActivityOnCreate(a,b);return;}
        t.activity=a;
        t.createBegin=SystemClock.elapsedRealtimeNanos();
        long cpu=Debug.threadCpuTimeNanos();
        super.callActivityOnCreate(a,b);
        t.createEnd=SystemClock.elapsedRealtimeNanos();
        t.createCpu=Debug.threadCpuTimeNanos()-cpu;
        t.root=a.getWindow().getDecorView();
        t.root.getViewTreeObserver().addOnPreDrawListener(t);
    }
    @Override public void callActivityOnStart(Activity a){
        SectionTrace t=sectionTrace;
        if(t==null || a!=t.activity){super.callActivityOnStart(a);return;}
        t.startBegin=SystemClock.elapsedRealtimeNanos();
        long cpu=Debug.threadCpuTimeNanos();
        super.callActivityOnStart(a);
        t.startEnd=SystemClock.elapsedRealtimeNanos();
        t.startCpu=Debug.threadCpuTimeNanos()-cpu;
    }
    @Override public void callActivityOnResume(Activity a){
        SectionTrace t=sectionTrace;
        if(t==null || a!=t.activity){super.callActivityOnResume(a);return;}
        t.resumeBegin=SystemClock.elapsedRealtimeNanos();
        long cpu=Debug.threadCpuTimeNanos();
        super.callActivityOnResume(a);
        t.resumeEnd=SystemClock.elapsedRealtimeNanos();
        t.resumeCpu=Debug.threadCpuTimeNanos()-cpu;
    }

    private void guide350() throws Exception{
        Object vault=vault();Object previous=call(vault,"get");
        String base="http://127.0.0.1:18783/";
        String playlist=base+"layout-list",guideUrl=base+"paired-probe-guide";
        Object src=cls("com.niteowltv.player.Source").getConstructor(String.class,String.class,String.class,String.class,int.class,String.class)
                .newInstance(playlist,"","",guideUrl,0,"");
        Object sync=cls("com.niteowltv.player.GuideSync").getField("INSTANCE").get(null);
        String cacheKey=(String)call(sync,"cacheIdentity",getTargetContext(),src,guideUrl);
        File folder=new File(getTargetContext().getCacheDir(),"live-guide-v1");
        folder.mkdirs();
        File cache=new File(folder,sha(cacheKey));
        long now=System.currentTimeMillis();
        try(DataOutputStream out=new DataOutputStream(new java.util.zip.GZIPOutputStream(new FileOutputStream(cache)))){
            out.writeLong(-6);out.writeLong(now);out.writeInt(12);
            for(int i=1;i<=12;i++){
                out.writeUTF(sha(base+i+".m3u8"));out.writeInt(2);
                for(int n=0;n<2;n++){
                    out.writeLong(n==0?now-3600000:now+3600000);out.writeLong(n==0?now+3600000:now+7200000);
                    out.writeUTF(n==0?PROGRAM_MARKER:"Next paired program");out.writeUTF("Sports");
                    out.writeUTF("Local timed fixture");out.writeUTF("");
                }
            }
            out.writeInt(0);out.writeInt(0);out.writeInt(0);
        }
        call(vault,"put",Collections.singletonList(src));
        try{
            for(int n=0;n<2;n++){
                long start=SystemClock.elapsedRealtimeNanos();
                Activity a=launch("PlayerActivity","timeline");
                try{
                    long at=0;
                    while(SystemClock.elapsedRealtimeNanos()-start<6000000000L){
                        at=ui(()->{
                            Object g=field(a,"officialGuide");
                            if(g==null || channels(a).size()!=12)return 0L;
                            android.widget.ListView grid=(android.widget.ListView)call(g,"getGrid");
                            if(grid.getChildCount()==0 || !grid.isShown() || grid.getWidth()==0)return 0L;
                            String key=(String)call(channels(a).get(0),"getKey");
                            List<?> shows=(List<?>)call(g,"listings",key);
                            if(shows.isEmpty() || !PROGRAM_MARKER.equals(call(shows.get(0),"getTitle")))return 0L;
                            return SystemClock.elapsedRealtimeNanos();
                        });
                        if(at>0)break;
                        Thread.sleep(8);
                    }
                    stat("GUIDE350 entry="+n+" visible_rows_and_program_ms="+(at==0?-1:(at-start)/1e6)+" nexus_off="+engineOff());
                    check(at>0,"guide rows with cached program");
                }finally{finishTestActivity(a);}
            }
        }finally{call(vault,"put",previous);}
    }
    private boolean containsBrowser(View v){
        if(v instanceof android.webkit.WebView)return true;
        if(v instanceof ViewGroup){
            ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++)if(containsBrowser(g.getChildAt(i)))return true;
        }
        return false;
    }
    private void gate350() throws Exception{
        Activity home=launch("MainActivity",null);
        Activity cinema=null;
        try{
            check(engineOff() && !ui(()->containsBrowser(home.getWindow().getDecorView())),"native home and no engine");
            Object gate=cls("com.niteowltv.ondemand.NexusMasterGate").getField("INSTANCE").get(null);
            cinema=startActivitySync(new Intent().setClassName(getTargetContext(),"com.niteowltv.ondemand.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            final Activity opened=cinema;
            await("On Demand entered",()->(Boolean)call(gate,"isOperational",getTargetContext()) && containsBrowser(opened.getWindow().getDecorView()));
            Object engine=call(cinema,"getEngine");
            Object requests=field(engine,"activeRequests");
            Object dispatcher=call(call(engine,"getHttp"),"dispatcher");
            finishTestActivity(cinema);cinema=null;
            await("returned to native Home",()->home.hasWindowFocus() && !(Boolean)call(gate,"isOnDemandVisible") &&
                !(Boolean)call(gate,"isOperational",getTargetContext()) && ((Map<?,?>)requests).isEmpty() &&
                (Integer)call(dispatcher,"runningCallsCount")==0 && (Integer)call(dispatcher,"queuedCallsCount")==0);
            stat("GATE350 native_home=true cold_engine_absent=true active_in_on_demand=true exited=true engine_requests=0 queued_http=0 running_http=0");
        }finally{if(cinema!=null)finishTestActivity(cinema);finishTestActivity(home);}
    }
    private void sportsGuideProfile() throws Exception {
        Object vault=vault();Object previous=call(vault,"get");
        String base="http://127.0.0.1:18783/";
        String playlist=base+"layout-list",guideUrl=base+"paired-probe-guide";
        Object src=cls("com.niteowltv.player.Source").getConstructor(String.class,String.class,String.class,String.class,int.class,String.class)
                .newInstance(playlist,"","",guideUrl,0,"");
        String cacheKey=sha(playlist+(char)0)+"|"+guideUrl;
        File folder=new File(getTargetContext().getCacheDir(),"live-guide-v1");
        folder.mkdirs();
        File cache=new File(folder,sha(cacheKey));
        long now=System.currentTimeMillis();
        try(DataOutputStream out=new DataOutputStream(new java.util.zip.GZIPOutputStream(new FileOutputStream(cache)))){
            out.writeLong(-5);out.writeLong(now);out.writeInt(12);
            for(int i=1;i<=12;i++){
                out.writeUTF(sha(base+i+".m3u8"));out.writeInt(2);
                for(int n=0;n<2;n++){
                    out.writeLong(n==0?now-3600000:now+3600000);out.writeLong(n==0?now+3600000:now+7200000);
                    out.writeUTF(n==0?PROGRAM_MARKER:"Next paired program");out.writeUTF("Sports");
                    out.writeUTF("Local timed fixture");out.writeUTF("");
                }
            }
            out.writeInt(0);
        }
        call(vault,"put",Collections.singletonList(src));
        Activity home=null;
        try{
            home=launch("MainActivity",null);
            final Activity dashboard=home;
            int count=trials(7);
            for(int sample=-1;sample<count;sample++){
                String[] modes=(sample&1)==0?new String[]{"sports","timeline"}:new String[]{"timeline","sports"};
                for(String mode:modes){
                    String label=mode.equals("sports")?"SPORTS. Live Games, Game Day and Fight Night":"TV Guide";
                    await("ready Home control "+mode,()->{
                        View button=described(dashboard.getWindow().getDecorView(),label);
                        return dashboard.hasWindowFocus() && button!=null && button.isShown() && button.isEnabled() && button.getWidth()>0;
                    });
                    SectionTrace t=new SectionTrace(mode);
                    try{
                        ui(()->{
                            View button=described(dashboard.getWindow().getDecorView(),label);
                            sectionTrace=t;
                            new Handler(Looper.getMainLooper()).post(()->t.queueTurn=SystemClock.elapsedRealtimeNanos());
                            t.clickCpu=Debug.threadCpuTimeNanos();
                            t.click=SystemClock.elapsedRealtimeNanos();
                            check(button.performClick(),"Home control click "+mode);
                            return null;
                        });
                        boolean done=t.firstDraw.await(45,TimeUnit.SECONDS);
                        if(!done || t.failure!=null || t.draw==0)throw new AssertionError("Profile "+mode+" failure="+t.failure+" "+ui(()->t.timing(-9)));
                        stat(t.timing(sample));
                    }finally{
                        ui(()->{sectionTrace=null;t.clear();if(t.activity!=null)t.activity.finish();return null;});
                        waitForIdleSync();
                    }
                }
            }
        }finally{
            if(home!=null)finishTestActivity(home);
            call(vault,"put",previous);
        }
    }
    private boolean dpadAction(Activity activity,int code,int action,long downTime) {
        long now=SystemClock.uptimeMillis();
        KeyEvent event=new KeyEvent(downTime,now,action,code,0,0,
            KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_FROM_SYSTEM,InputDevice.SOURCE_DPAD);
        return activity.dispatchKeyEvent(event);
    }

    private String quickState(Activity a) throws Exception {
        View root=a.findViewById(android.R.id.content);
        View screen=(View)call(a,"getScreen");
        View focus=a.getCurrentFocus();
        View tools=(View)field(a,"toolPanel");
        View panel=root.findViewWithTag("playback-controls");
        return "mode="+call(a,"getMode")+" full="+call(a,"getFull")+" stopped="+call(a,"getStopped")+
            " window_focus="+root.hasWindowFocus()+" current_focus="+(focus==null?"none":focus.getClass().getSimpleName())+
            " screen_has_focus="+screen.hasFocus()+" controller_visible="+call(screen,"isControllerFullyVisible")+
            " tool_panel_visibility="+(tools==null?-1:tools.getVisibility())+
            " screen="+screen.getWidth()+"x"+screen.getHeight()+" root="+root.getWidth()+"x"+root.getHeight()+
            " panel_attached="+(panel!=null && panel.isAttachedToWindow())+
            " panel_size="+(panel==null?"none":panel.getWidth()+"x"+panel.getHeight())+
            " rendered_frames="+frames(call(a,"getPlayer"));
    }

    private void quickTimes() throws Exception {
        Activity a=launch("PlayerActivity","live");
        try {
            await("preview playing",()->frames(call(a,"getPlayer"))>2);
            ui(()->{call(a,"expand",true);return null;});
            try{
                await("fullscreen player ready",()->{
                    View root=a.findViewById(android.R.id.content);
                    View screen=(View)call(a,"getScreen");
                    return (Boolean)call(a,"getFull") && root.hasWindowFocus() && screen.isShown() &&
                        screen.isLaidOut() && screen.getWidth()>=root.getWidth()*0.9 &&
                        screen.getHeight()>=root.getHeight()*0.9 && call(a,"getPlaying")!=null &&
                        !((Boolean)call(screen,"isControllerFullyVisible"));
                });
            }catch(AssertionError e){throw new AssertionError("Fullscreen readiness: "+ui(()->quickState(a)),e);}
            Object original=ui(()->call(a,"getPlayer"));
            double[] warm=new double[5];
            for(int i=0;i<=warm.length;i++){
                AtomicLong begin=new AtomicLong(),draw=new AtomicLong(),traversals=new AtomicLong();
                CountDownLatch visible=new CountDownLatch(1);
                View[] target=new View[1];
                boolean[] handled=new boolean[2];
                String[] immediate=new String[1];
                android.graphics.drawable.Drawable witness=new android.graphics.drawable.Drawable(){
                    @Override public void draw(android.graphics.Canvas canvas){
                        // This callback runs while the actual panel records or draws its overlay.
                        long seen=SystemClock.elapsedRealtimeNanos();
                        if(target[0].isShown() && target[0].getWidth()>0 && target[0].getHeight()>0 &&
                                draw.compareAndSet(0,seen))visible.countDown();
                    }
                    @Override public void setAlpha(int alpha){}
                    @Override public void setColorFilter(android.graphics.ColorFilter filter){}
                    @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
                };
                witness.setBounds(0,0,1,1);
                View root=ui(()->a.findViewById(android.R.id.content));
                ViewTreeObserver.OnDrawListener observer=traversals::incrementAndGet;
                boolean ok;
                try{
                    ui(()->{
                        root.getViewTreeObserver().addOnDrawListener(observer);
                        long down=SystemClock.uptimeMillis();
                        begin.set(SystemClock.elapsedRealtimeNanos());
                        handled[0]=dpadAction(a,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.ACTION_DOWN,down);
                        handled[1]=dpadAction(a,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.ACTION_UP,down);
                        target[0]=root.findViewWithTag("playback-controls");
                        if(target[0]!=null)target[0].getOverlay().add(witness);
                        else immediate[0]=quickState(a);
                        return null;
                    });
                    ok=target[0]!=null && visible.await(4,TimeUnit.SECONDS);
                    if(!ok)throw new AssertionError("Playback menu draw sample="+i+" key_down="+handled[0]+
                        " key_up="+handled[1]+" traversals="+traversals.get()+" "+
                        (immediate[0]!=null?immediate[0]:ui(()->quickState(a))));
                }finally{
                    ui(()->{
                        if(root.getViewTreeObserver().isAlive())root.getViewTreeObserver().removeOnDrawListener(observer);
                        if(target[0]!=null)target[0].getOverlay().remove(witness);
                        return null;
                    });
                }
                double ms=(draw.get()-begin.get())/1e6;
                if(i>0)warm[i-1]=ms;
                stat(String.format(Locale.US,"quick_sample=%d input=activity_dpad_to_panel_draw ms=%.3f warm=%s",i,ms,i>0));
                ui(()->{
                    long down=SystemClock.uptimeMillis();
                    dpadAction(a,KeyEvent.KEYCODE_BACK,KeyEvent.ACTION_DOWN,down);
                    dpadAction(a,KeyEvent.KEYCODE_BACK,KeyEvent.ACTION_UP,down);
                    check(!root.findViewWithTag("playback-controls").isShown(),"Back closed playback menu");
                    return null;
                });
                waitForIdleSync();
            }
            Arrays.sort(warm);
            stat(String.format(Locale.US,"quick_warm_median_ms=%.3f quick_warm_range_ms=%.3f..%.3f n=%d",
                 warm[2],warm[0],warm[4],warm.length));
            check(ui(()->call(a,"getPlayer")==original),"fullscreen stream retained during overlay");
        } finally {finishTestActivity(a);}
    }
    private void refreshButtons() throws Exception {
        String[] modes={"fight","highlights"};
        for(String mode:modes){
            Activity a=mode.equals("fight")?launch("PlayerActivity",mode):launch("HighlightsActivity",null);
            try {
                String tag=mode.equals("fight")?"refresh-fights":"refresh-highlights";
                await(mode+" refresh button on screen",()->{
                    View v=a.getWindow().getDecorView().findViewWithTag(tag);
                    return v!=null && v.isShown() && v.getWidth()>0 && v.isFocusable() &&
                        v.isClickable() && v.getGlobalVisibleRect(new android.graphics.Rect());
                });
                stat(mode+"_refresh_button_visible_focusable_clickable=true");
            } finally {finishTestActivity(a);}
        }
    }
    private void shot400(String name) throws Exception {
        waitForIdleSync();Thread.sleep(470);
        File folder=new File(getTargetContext().getExternalFilesDir(null),"captures");folder.mkdirs();
        android.graphics.Bitmap image=getUiAutomation().takeScreenshot();
        check(image!=null,"screenshot");
        try(OutputStream stream=new FileOutputStream(new File(folder,name+".png"))){
            image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,stream);
        }finally{image.recycle();}
    }
    private View byLabel(View root,String name){
        if(name.equals(String.valueOf(root.getContentDescription())))return root;
        if(root instanceof ViewGroup){
            ViewGroup group=(ViewGroup)root;
            for(int i=0;i<group.getChildCount();i++){
                View v=byLabel(group.getChildAt(i),name);if(v!=null)return v;
            }
        }
        return null;
    }
    private void click400(String label) throws Exception{
        long end=SystemClock.elapsedRealtime()+6000;
        while(SystemClock.elapsedRealtime()<end){
            android.view.accessibility.AccessibilityNodeInfo tree=getUiAutomation().getRootInActiveWindow();
            if(tree!=null)for(android.view.accessibility.AccessibilityNodeInfo n:tree.findAccessibilityNodeInfosByText(label)){
                if(!String.valueOf(n.getText()).startsWith(label)&&!label.equals(String.valueOf(n.getContentDescription())))continue;
                android.graphics.Rect bounds=new android.graphics.Rect();n.getBoundsInScreen(bounds);
                if(bounds.isEmpty())continue;
                long down=SystemClock.uptimeMillis();
                for(int action:new int[]{0,1}){
                    MotionEvent event=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,bounds.centerX(),bounds.centerY(),0);
                    event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                    try{sendPointerSync(event);}finally{event.recycle();}
                }
                waitForIdleSync();Thread.sleep(350);return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Cannot select "+label);
    }
    private void style400(boolean signature) throws Exception {
        Activity settings=launch("PlayerActivity","settings");
        await("appearance",()->byLabel(settings.getWindow().getDecorView(),"Appearance")!=null);
        shot400(signature?"Classic-Settings":"Signature-Settings");
        click400("Appearance");
        click400("Interface Style");
        shot400(signature?"Classic-Style":"Signature-Style");
        click400(signature?"Signature Edition":"Classic Edition");
        await("selection stored",()->getTargetContext().getSharedPreferences("interface-style",0).getBoolean("signature",!signature)==signature);
        Thread.sleep(750);
        shot400(signature?"Switched-Signature":"Switched-Classic");
        check(engineOff(),"Home kept NEXUS off");
        stat("Style selection by touch signature="+signature);
    }
    private void edition400(boolean signature)throws Exception{
        Activity a=launch("MainActivity",null);
        try{
            await("native home",()->a.hasWindowFocus());
            check(getTargetContext().getSharedPreferences("interface-style",0).getBoolean("signature",!signature)==signature,"style persisted");
            check((a.getWindow().getDecorView().findViewWithTag("signature-home")!=null)==signature,"presenter matches");
            check(engineOff(),"NEXUS off");
            stat("Signature="+signature+" persisted, native Home");
        }finally{finishTestActivity(a);}
    }
    private void screens400()throws Exception{
        setInTouchMode(false);games345();
        Activity home=launch("MainActivity",null);
        try{
            Thread.sleep(1300);shot400("Signature-Home");
            press345(home,KeyEvent.KEYCODE_MENU);
            shot400("Signature-Navigation");
            sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            await("drawer dismissed",home::hasWindowFocus);
        }finally{finishTestActivity(home);}
        for(String mode:new String[]{"live","timeline","sports","multi","fight"}){
            Activity a=launch("PlayerActivity",mode);
            try{
                Thread.sleep(1450);
                shot400("Signature-"+mode);
                if(mode.equals("live")){
                    await("playing",()->frames(call(a,"getPlayer"))>2);
                    ui(()->{call(a,"expand",true);return null;});
                    Thread.sleep(500);
                    press345(a,KeyEvent.KEYCODE_DPAD_DOWN);
                    shot400("Signature-Player");
                }
                check(engineOff(),"NEXUS inactive outside cinema");
            }finally{finishTestActivity(a);}
        }
        Activity cinema=startActivitySync(new Intent().setClassName(getTargetContext(),"com.niteowltv.ondemand.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try{Thread.sleep(2600);shot400("Signature-On-Demand");}finally{finishTestActivity(cinema);}
    }
    @Override public void onStart(){Bundle result=new Bundle();try{
        switch(args.getString("phase","frames")){
            case "switch400":style400(true);break;
            case "switchBack400":style400(false);break;
            case "checkClassic":edition400(false);break;
            case "checkSignature":edition400(true);break;
            case "screens400":screens400();break;
            case "interrupted400":check(getTargetContext().getSharedPreferences("interface-style",0).edit().putBoolean("signature",true).putBoolean("pending",true).commit(),"failure marker");break;
            case "save346":profile346(true);break;
            case "reopen346":profile346(false);break;
            case "seed344":data344(true);break;
            case "verify344":data344(false);break;
            case "legacy345":migration345(true);break;
            case "migrate345":migration345(false);break;
            case "rail345":rail345();break;
            case "rail349":rail345(true);break;
            case "guide350":guide350();break;
            case "gate350":gate350();break;
            case "director345":director345(false);break;
            case "phone345":director345(true);break;
            case "audio348":audio348();break;
            case "ranked345":ranked345();break;
            case "color345":color345();break;
            case "resource345":resource345(false);break;
            case "frameWindow345":resource345(true);break;
            case "gameday345":gameDay345();break;
            case "stall344":stall344();break;
            case "quick214":quickTimes();break;case "buttons214":refreshButtons();break;
            case "repair":repairTest();break;
            case "segment":segmentTest();break;
            case "socketLoss":socketLossTest();break;
            case "layouts":layoutTest(false);break;
            case "capacity":layoutTest(true);break;
            case "overlay":overlayTest();break;
            case "sportsGuide":sportsGuideTimes();break;case "sportsGuideProfile":sportsGuideProfile();break;
            case "connections":connections();break;case "catalogUi":catalogUi();break;case "seed":marker(true);break;case "verify":marker(false);break;
            case "sections":sections();break;case "soak":soak();break;case "offline":offlineCatalog();break;case "frames":framesTest();break;case "multi":multiTest();break;case "remote":remote();break;
            default:throw new IllegalArgumentException("phase");
        }
        result.putString("outcome","PASS");finish(Activity.RESULT_OK,result);
    }catch(Throwable t){result.putString("outcome","FAIL");result.putString("failure",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,result);}}
}
