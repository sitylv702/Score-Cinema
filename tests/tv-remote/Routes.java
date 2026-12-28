package com.niteowl.integration;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.webkit.WebView;
import android.widget.ListView;
import java.util.*;
import java.lang.reflect.*;
import java.util.concurrent.*;

public class Routes extends Instrumentation {
    private Bundle args;
    @Override public void onCreate(Bundle b) { super.onCreate(b); args=b; start(); }
    private <T> T ui(Callable<T> action) throws Exception {
        FutureTask<T> task=new FutureTask<>(action); runOnMainSync(task); return task.get(20,TimeUnit.SECONDS);
    }
    private static void require(boolean ok,String detail) { if(!ok) throw new AssertionError(detail); }
    private void record(String detail) { Bundle b=new Bundle(); b.putString("verified",detail); sendStatus(0,b); }
    private View button(View root,String name) {
        if(name.contentEquals(root.getContentDescription()==null?"":root.getContentDescription()))return root;
        if(root instanceof ViewGroup) {
            ViewGroup g=(ViewGroup)root;
            for(int i=0;i<g.getChildCount();i++){View v=button(g.getChildAt(i),name);if(v!=null)return v;}
        }
        return null;
    }
    private void waitFor(String detail,Callable<Boolean> check) throws Exception {
        long until=SystemClock.elapsedRealtime()+60000;
        do {if(check.call())return;Thread.sleep(200);}while(SystemClock.elapsedRealtime()<until);
        throw new AssertionError(detail);
    }
    private Object get(Object o,String method) throws Exception {return o.getClass().getMethod(method).invoke(o);}
    private String js(WebView web,String expression) throws Exception {
        CompletableFuture<String> answer=new CompletableFuture<>();
        ui(()->{web.evaluateJavascript(expression,answer::complete);return null;});
        return answer.get(20,TimeUnit.SECONDS);
    }
    private WebView web;
    private Activity home;
    private Activity onDemand;
    private void check(String expression,String title) throws Exception {
        waitFor(title,()->"true".equals(js(web,expression)));record(title);
    }
    private void press(int key) throws Exception { sendKeyDownUpSync(key); Thread.sleep(110); }
    private void openModule() throws Exception {
        ActivityMonitor monitor=addMonitor("com.niteowltv.ondemand.MainActivity",null,false);
        ui(()->{button(home.getWindow().getDecorView(),"ON DEMAND").performClick();return null;});
        Activity module=monitor.waitForActivityWithTimeout(40000); removeMonitor(monitor);
        require(module!=null,"On Demand activity");onDemand=module;web=(WebView)get(module,"getWeb");
        ui(()->{web.requestFocus();return null;});
        check("typeof route!=='undefined' && route && route.name==='Home'","Integrated On Demand Home opened");
    }
    private void expectFocus(Activity activity, String label) throws Exception {
        String actual = ui(() -> {
            View v = activity.getCurrentFocus();
            return v == null ? "no focus" : String.valueOf(v.getContentDescription());
        });
        require(label.equals(actual), "Expected " + label + ", focused " + actual);
    }

    private void checkCinemaRemote(Activity activity, Object player, Class<?> api) throws Exception {
        View decor = activity.getWindow().getDecorView();
        View play = ui(() -> button(decor, "Play or pause"));
        require(play != null, "Native play button");
        if (ui(() -> play.isShown())) press(KeyEvent.KEYCODE_BACK);
        require(ui(() -> !play.isShown()), "Controls hidden");
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        expectFocus(activity, "Play or pause");
        record("Down reveals the controls and focuses Play while the episode is playing");
        press(KeyEvent.KEYCODE_DPAD_RIGHT); expectFocus(activity, "Rewind ten seconds");
        press(KeyEvent.KEYCODE_DPAD_RIGHT); expectFocus(activity, "Forward ten seconds");
        press(KeyEvent.KEYCODE_DPAD_RIGHT); expectFocus(activity, "Audio");
        press(KeyEvent.KEYCODE_DPAD_UP); expectFocus(activity, "Playback position");
        press(KeyEvent.KEYCODE_DPAD_DOWN); expectFocus(activity, "Audio");
        record("Right traverses playback actions; Up and Down round-trip through the seek bar");
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        expectFocus(activity, "Automatic");
        press(KeyEvent.KEYCODE_BACK);
        expectFocus(activity, "Play or pause");
        for (String label : new String[]{"Rewind ten seconds", "Forward ten seconds", "Audio",
                "Subtitles", "Episodes", "Sources", "More"}) {
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            expectFocus(activity, label);
        }
        press(KeyEvent.KEYCODE_DPAD_RIGHT); expectFocus(activity, "More");
        press(KeyEvent.KEYCODE_DPAD_LEFT); expectFocus(activity, "Sources");
        record("All bottom buttons reachable, Audio opens, and focus stops at the row end");
        press(KeyEvent.KEYCODE_BACK);
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        expectFocus(activity, "Sources");
        require(ui(() -> (Boolean)api.getMethod("getPlayWhenReady").invoke(player)), "Reveal keeps playing");
        record("OK restores the selected button without activating it or pausing playback");
    }

    private void episodePlayback() throws Exception {
        Field engineField=onDemand.getClass().getDeclaredField("engine"); engineField.setAccessible(true);
        Object engine=engineField.get(onDemand);
        ClassLoader loader=onDemand.getClassLoader();
        Object fixture=loader.loadClass("com.niteowltv.ondemand.Source")
            .getConstructor(String.class,boolean.class,Map.class,List.class,String.class)
            .newInstance("http://127.0.0.1:8807/list.m3u8",false,Collections.emptyMap(),Collections.emptyList(),"test");
        ((Map)get(engine,"getSources")).put("local-test",fixture);
        js(web,"window.show303={id:'test303',type:'series',name:'Test series',episodeId:'ep1'};window.fixtureEpisodes=[{id:'ep1',title:'First',season:1,episode:1},{id:'ep2',title:'Second',season:1,episode:2}];const orig=call;call=(op,a)=>{if(op==='meta'&&a.id==='test303')return Promise.resolve(Object.assign({videos:fixtureEpisodes},show303));if(op==='matchedSources')return Promise.resolve({items:[{name:'Local test',token:'local-test',instance:'test',full:true}]});return orig(op,a)};write('progress:series|test303|ep1',{position:32000,duration:75000});write('progress:series|test303|ep2',{position:23000,duration:75000});openPage('Details',{item:show303,autoplay:true});");
        check("!shade.hidden && dialog.textContent.includes('Return · 0:32')","Returning episode offers its saved time and a fresh start");
        for(int pass=0;pass<2;pass++){
            if(pass==1){
                js(web,"openPage('Details',{item:show303,autoplay:true})");
                check("!shade.hidden && dialog.textContent.includes('Start from beginning')","Reopening the episode offers both choices again");
            }
            ActivityMonitor monitor=addMonitor("com.niteowltv.ondemand.CinemaPlayer",null,false);
            js(web,pass==0?"dialog.querySelector('button').click()":"Array.from(dialog.querySelectorAll('button')).find(b=>b.textContent==='Start from beginning').click()");
            Activity activity=monitor.waitForActivityWithTimeout(40000);removeMonitor(monitor);
            require(activity!=null,"CinemaPlayer opened"); final Class<?> cinema=activity.getClass();
            long expected=pass==0?32000:0;
            require(activity.getIntent().getLongExtra("position",-1)==expected,"native start position");
            Field playerField=cinema.getDeclaredField("player");playerField.setAccessible(true);
            Object player=playerField.get(activity);Class<?> api=loader.loadClass("androidx.media3.common.Player");
            waitFor("local media ready",()->ui(()->((Integer)api.getMethod("getPlaybackState").invoke(player))==3));
            long pos=ui(()->(Long)api.getMethod("getCurrentPosition").invoke(player));
            require(pos>=expected && pos<expected+10000,"actual player position "+pos);record("Local media playing at "+pos+" ms after "+(pass==0?"Return":"Start from beginning"));
            if ("focus307".equals(args.getString("phase"))) {checkCinemaRemote(activity,player,api);return;}
            if(pass==0){
                Method pick=cinema.getDeclaredMethod("episode",org.json.JSONObject.class);pick.setAccessible(true);
                org.json.JSONObject e=new org.json.JSONObject().put("id","ep2").put("episode",2).put("season",1).put("title","Second");
                ui(()->{pick.invoke(activity,e);return null;});
                waitFor("native episode choice",()->ui(()->button(activity.getWindow().getDecorView(),"Return · 0:23")!=null && button(activity.getWindow().getDecorView(),"Start from beginning")!=null));
                record("Native cinema episode switch offers Return at 0:23 and Start from beginning");
                press(KeyEvent.KEYCODE_BACK);
            }else{
                ui(()->{long duration=(Long)api.getMethod("getDuration").invoke(player);api.getMethod("seekTo",long.class).invoke(player,duration-1200);return null;});
                waitFor("end of episode",()->ui(()->((Integer)api.getMethod("getPlaybackState").invoke(player))==4));
            }
            ui(()->{activity.finish();return null;});
            waitFor("On Demand regained focus",()->ui(()->onDemand.hasWindowFocus()));
        }
        check("read('progress:series|test303|ep1',{}).finished && document.querySelector('.episodes').textContent.includes('✓ Watched')","Completing the local episode saves and displays the watched checkmark");
    }
    private void categoryBack() throws Exception {
        js(web,"window.normalBack=window.goBack;window.goBack=undefined;");
        press(KeyEvent.KEYCODE_BACK);
        require(ui(() -> onDemand.hasWindowFocus()), "Early Back closed On Demand");
        js(web,"window.goBack=window.normalBack;const nativeCall=call;" +
            "call=(op,a={})=>{if(op==='calendarSources')return Promise.resolve(['maze']);" +
            "if(op==='calendarRead')return Promise.resolve({items:[],fresh:true});" +
            "if(op==='service')return Promise.resolve({items:[{id:'movie-1',name:'Fixture title',type:a.type,releaseDate:pacificDay(),genres:['Comedy']}],more:false});" +
            "if(op==='ranks')return Promise.resolve({items:[],label:'Fixture ranking'});" +
            "if(op==='meta'||op==='enrich')return Promise.resolve({});" +
            "if(op==='addons'||op==='providers')return Promise.resolve([]);return nativeCall(op,a)};" +
            "openPage('Hub',{service:{id:'disney-plus',label:'Disney+'},parent:'Streaming Services'})");
        for (String label : new String[]{"All Movies","New releases","All TV Shows","New episodes","Season premieres","Service search"}) {
            js(web,"window.launchControl=Array.from(main.querySelectorAll('button')).find(b=>b.textContent==='"+label+"');" +
                "launchControl.scrollIntoView({block:'center'});launchControl.focus();window.parentPage=root;window.savedScroll=main.scrollTop");
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            boolean calendar = label.equals("New episodes") || label.equals("Season premieres");
            check(calendar ? "route.name==='Release Calendar' && route.serviceId==='disney-plus'" :
                "route.name==='Browse' && route.service.id==='disney-plus'", "Opened Disney+ "+label);
            if (label.equals("All Movies")) {
                check("main.querySelector('.tile')!==null","Movie grid loaded");
                js(web,"main.querySelector('.tile').focus();window.movieGrid=root");
                press(KeyEvent.KEYCODE_DPAD_CENTER);
                check("route.name==='Details'","Opened title from Disney+ movie grid");
                press(KeyEvent.KEYCODE_BACK);
                check("root===movieGrid && document.activeElement.matches('.tile') && !navigationOpen()",
                    "Back from title restores the movie grid and poster focus");
            }
            sendKeySync(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK));
            sendKeySync(new KeyEvent(0,SystemClock.uptimeMillis(),KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_BACK,2));
            check("root!==parentPage && !navigationOpen()", "Held Back stays on the child until release");
            sendKeySync(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_BACK));
            check("root===parentPage && route.name==='Hub' && !navigationOpen() && document.activeElement===launchControl && Math.abs(main.scrollTop-savedScroll)<=1",
                "Back from "+label+" restores Disney+, scroll and original button");
            press(KeyEvent.KEYCODE_BACK);
            check("navigationOpen() && document.activeElement.dataset.name==='Streaming Services'",
                "Next Back opens the sidebar on Streaming Services");
            press(KeyEvent.KEYCODE_DPAD_RIGHT);
            check("!navigationOpen() && document.activeElement===launchControl","Closing the sidebar restores the category button");
        }
        js(web,"window.drawerOrigin=document.activeElement");
        press(KeyEvent.KEYCODE_BACK);
        press(KeyEvent.KEYCODE_BACK);
        check("!navigationOpen() && document.activeElement===drawerOrigin", "Back closes the category sidebar and restores its content control");
        // Explicit test cleanup: drawer Back no longer exits the module.
        ui(()->{onDemand.finish();return null;});
        waitFor("native Home",()->ui(()->home.hasWindowFocus() && button(home.getWindow().getDecorView(),"ON DEMAND")!=null));
    }

    private void traktPosters() throws Exception {
        js(web,"window.fixtureConnected=true;window.syncCount=0;window.queried=[];const beforeTrakt=call;" +
            "call=(op,a={})=>{if(op==='traktStatus')return Promise.resolve({connected:fixtureConnected,last:syncCount,mode:'Fixture'});" +
            "if(op==='traktSync'){syncCount++;return Promise.resolve({failed:[]})}" +
            "if(op==='traktRows'){queried.push(a.kind);return Promise.resolve(!syncCount?[]:a.kind==='Lists'?[{name:'Weekend',listId:11}]:" +
            "[{id:'tt0000001',type:'movie',name:'Fixture '+a.kind,owner:'trakt',poster:'art/mark.webp'}])}" +
            "if(op==='meta'||op==='enrich')return Promise.resolve({});return beforeTrakt(op,a)};" +
            "setDrawer(true);nav.querySelector('[data-name=Trakt]').focus()");
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        check("route.name==='Trakt' && syncCount===1 && main.querySelector('.tile img') && main.querySelector('.tile img').naturalWidth>0",
            "Sidebar Trakt loads Watchlist poster art after first sync with an existing connection");
        js(web,"main.querySelector('.tile').focus()");
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        check("route.name==='Details' && route.item.name==='Fixture Watchlist'","Watchlist poster opens the title");
        press(KeyEvent.KEYCODE_BACK);
        check("route.name==='Trakt' && document.activeElement.matches('.tile') && !navigationOpen()","Back restores the selected Trakt poster");
        for (String kind : new String[]{"Progress","History","Watched movies","Watched shows","Lists"}) {
            js(web,"main.querySelector('[aria-label=\"Trakt section\"]').focus()");
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            js(web,"Array.from(document.querySelectorAll('.tvOption')).find(b=>b.textContent==='"+kind+"').focus()");
            press(KeyEvent.KEYCODE_DPAD_CENTER);
            if (!kind.equals("Lists")) check("main.querySelector('.tile').getAttribute('aria-label')==='Fixture "+kind+"'","Poster grid for "+kind);
        }
        js(web,"Array.from(main.querySelectorAll('button')).find(b=>b.textContent==='Weekend').focus()");
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        check("route.name==='Trakt list' && document.activeElement.getAttribute('aria-label')==='Fixture list:11'","Personal list opens to its focused poster");
        press(KeyEvent.KEYCODE_BACK);
        check("route.name==='Trakt' && document.activeElement.textContent==='Weekend' && syncCount===1","Back restores the list without syncing again");
        press(KeyEvent.KEYCODE_BACK);
        check("navigationOpen() && document.activeElement.dataset.name==='Trakt'","Back on Trakt opens its sidebar tab");
        js(web,"window.fixtureConnected=false;navTo('Home');navTo('Trakt')");
        check("main.textContent.includes('Connect your Trakt account') && !main.querySelector('.tile')","Disconnected profile shows account connection instead of another viewer's posters");
    }

    private void details309() throws Exception {
        Object engine=get(onDemand,"getEngine"),db=get(engine,"getDb");
        String base="https://api.tvmaze.com/shows/9309";
        String digest=(String) Class.forName("com.niteowltv.ondemand.EngineKt").getMethod("digest",String.class).invoke(null,base);
        org.json.JSONObject episode=new org.json.JSONObject().put("id",91309).put("season",1).put("number",1)
            .put("name","First episode").put("runtime",43).put("airdate","2026-01-17")
            .put("summary","<p>An episode-specific fixture summary.</p>")
            .put("image",new org.json.JSONObject().put("medium","https://fixture.invalid/episode.jpg"));
        org.json.JSONObject show=new org.json.JSONObject().put("id",9309).put("name","Runtime fixture")
            .put("premiered","2025-01-17").put("averageRuntime",45).put("summary","Series overview fixture.")
            .put("genres",new org.json.JSONArray().put("Drama")).put("rating",new org.json.JSONObject().put("average",8.3))
            .put("_embedded",new org.json.JSONObject().put("episodeswithspecials",new org.json.JSONArray().put(episode)));
        db.getClass().getMethod("write",String.class,String.class,String.class).invoke(db,"cache:maze",digest,show.toString());
        String open="openPage('Details',{item:{id:'maze:9309',type:'series',name:'Runtime fixture'}},true)";
        String masked="!!main.querySelector('.spoilersHidden .episodeSummary[aria-hidden=true]')";
        String plain="!!main.querySelector('.episodeSummary')&&!main.querySelector('.episodeSummary[aria-hidden=true]')";
        String button="main.querySelector('.episodeRow .itemline')";
        js(web,open);
        check(masked+" && main.querySelector('.episodeSummary').textContent==='An episode-specific fixture summary.' && main.querySelector('.itemline').textContent.includes('43 min')","Native TVmaze mapping retains episode runtime, summary and protected state");
        check("main.querySelector('.detailFacts').textContent.includes('45 min')&&main.querySelector('.titleSynopsis').innerText.includes('Series overview fixture.')","Separate title runtime, facts and synopsis rendered through signed Android WebView");
        js(web,button+".focus()");
        press(KeyEvent.KEYCODE_DPAD_RIGHT);
        check("document.activeElement.textContent==='Reveal Spoilers'","D-pad Right from the episode focuses Reveal Spoilers");
        press(KeyEvent.KEYCODE_DPAD_CENTER);
        check(plain+" && document.activeElement.textContent==='Hide Spoilers'","Remote OK reveals only the episode preview");
        js(web,"window.otherProfile='';call('profileAdd',{name:'Spoiler test',avatar:'moon'}).then(id=>{window.otherProfile=id;call('profileSwitch',{id})})");
        check("route&&route.name==='Home' && !main.querySelector('.episodeRow')","Second native profile opened");
        js(web,open);
        check(masked,"Second profile sees the same episode protected");
        js(web,"navTo('Settings')");
        js(web,"main.querySelector('[aria-label=\"Spoiler protection\"]').click()");
        js(web,"Array.from(document.querySelectorAll('.tvOption')).find(b=>b.textContent==='Disabled').click()");
        check("pref('episode:spoilers:enabled','on')==='off'","Settings saved Disabled in the second native profile");
        js(web,open);check(plain+" && !main.querySelector('.spoilerToggle')","Disabling protection reveals the episode in that profile");
        js(web,"call('profileSwitch',{id:'primary'})");
        check("route&&route.name==='Home'","Primary native profile reopened");js(web,open);
        check(plain+" && pref('episode:spoilers:enabled','on')==='on' && main.querySelector('.spoilerToggle').textContent==='Hide Spoilers'","Primary profile retained its own setting and explicit episode reveal");
        js(web,"main.querySelector('.spoilerToggle').click();Array.from(main.querySelectorAll('.act')).find(b=>b.textContent==='Mark watched').click()");
        check(plain+" && main.querySelector('.episodeStatus').textContent.includes('Watched') && !main.querySelector('.spoilerToggle')","Mark watched automatically reveals the episode");
        js(web,"Array.from(main.querySelectorAll('.act')).find(b=>b.textContent==='Mark unwatched').click()");
        check(masked,"Mark unwatched reapplies spoiler protection");
    }

    private void banner310() throws Exception {
        Object db=get(get(onDemand,"getEngine"),"getDb");
        Method write=db.getClass().getMethod("write",String.class,String.class,String.class);
        Method digest=Class.forName("com.niteowltv.ondemand.EngineKt").getMethod("digest",String.class);
        write.invoke(db,"provider","mdb","{\"enabled\":true,\"key\":\"fixture-rating-key\"}");
        write.invoke(db,"provider","maze","{\"enabled\":false}");
        String ref="tt9000310", path="imdb/show/"+ref+"/";
        org.json.JSONArray scores=new org.json.JSONArray();
        for (Object[] pair:new Object[][]{{"imdb",8},{"tmdb",7.6},{"tomatoes",91},{"metacritic",77}})
            scores.put(new org.json.JSONObject().put("source",pair[0]).put("value",pair[1]));
        write.invoke(db,"cache:mdb-enrich-"+digest.invoke(null,"fixture-rating-key"),digest.invoke(null,path),
            new org.json.JSONObject().put("imdb_id",ref).put("ratings",scores).toString());
        js(web,"(()=>{const base=call;call=(op,a)=>op==='meta'?Promise.resolve({id:'tt9000310',owner:'cinema',type:'series',name:'Reference layout',description:'Provider overview. '.repeat(180),cast:['Fixture actor'],videos:Array.from({length:12},(_,k)=>({id:'e'+k,title:'Test '+k,season:1,episode:k+1,overview:'Episode fixture summary'})),moreLikeThis:[{name:'Related title',id:'other',type:'series'}]}):base(op,a);openPage('Details',{item:{id:'tt9000310',type:'series',name:'Reference layout'}},true)})()");
        check("main.querySelectorAll('.ratingScore').length===4 && main.querySelector('.ratingRow').innerText.includes('91%')","Four attributed source ratings reached the title through the real provider adapter and cached fixture");
        check("!main.querySelector('.detailPoster,.titleCast')&&main.querySelector('.episodeSummary[aria-hidden=true]')!==null && main.querySelector('.detailHero .titleSynopsis button').getAttribute('aria-label')==='Read More' && root.lastElementChild.textContent.includes('More Like This')","Episodes, protected summaries, compact title synopsis and bottom recommendations present");
        js(web,"main.querySelector('.episodeRail .itemline').focus()");
        for(int i=0;i<6;i++)press(KeyEvent.KEYCODE_DPAD_RIGHT);
        check("document.activeElement===main.querySelectorAll('.episodeRow .itemline')[6]&&main.querySelector('.episodeRail').scrollLeft>0","Six D-pad Right presses moved six episodes horizontally");
        press(KeyEvent.KEYCODE_DPAD_LEFT);
        check("document.activeElement===main.querySelectorAll('.episodeRow .itemline')[5]","D-pad Left returned to the previous episode");
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        check("document.activeElement.matches('.spoilerToggle')","Protected card exposes its spoiler control");
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        check("!!document.activeElement.closest('.titleRelated')","Down exits the episode row to recommendations");
        js(web,"main.querySelectorAll('.episodeRow .itemline')[5].focus()");
        boolean season=false,actions=false,banner=false;
        for(int i=0;i<18;i++){
            press(KeyEvent.KEYCODE_DPAD_UP);
            String node=js(web,"(()=>{const n=document.activeElement;if(n===menu)return 'menu';if(n.matches('.hero'))return 'banner';if(n.getAttribute('aria-label')==='Season')return 'season';if(n.closest('.actions')&&!n.closest('.episodeRow'))return 'actions';return 'other'})()");
            if(node.equals("\"season\""))season=true;
            if(node.equals("\"actions\""))actions=true;
            if(node.equals("\"menu\""))break;
            if(node.equals("\"banner\"")){banner=true;break;}
        }
        require(season && actions && banner,"Up from an episode must visit season selection, playback actions and the banner");
        record("Real D-pad Up traversed the episode rows, season selector and playback controls before focusing the banner");
        check("(()=>{const a=document.activeElement.getBoundingClientRect(),b=main.getBoundingClientRect();return a.top>=b.top-1 && a.bottom<=b.bottom+1})()","Entire focused banner visible in the Android TV scroll viewport");
        press(KeyEvent.KEYCODE_DPAD_UP);
        check("document.activeElement===menu","Next Up reaches the top-left menu");
        press(KeyEvent.KEYCODE_DPAD_DOWN);
        check("document.activeElement.matches('.hero')","Down from the menu returns to the banner");
    }
    private void shot(String name) throws Exception {
        CompletableFuture<Boolean> presented=new CompletableFuture<>();
        ui(()->{web.postVisualStateCallback(311L,new WebView.VisualStateCallback(){public void onComplete(long id){presented.complete(true);}});return null;});
        presented.get(10,TimeUnit.SECONDS);
        Thread.sleep(1400);
        android.graphics.Bitmap frame=getUiAutomation().takeScreenshot();
        require(frame!=null,"System compositor returned a screenshot");
        java.io.File dir=new java.io.File(getTargetContext().getExternalFilesDir(null),"layout311");
        dir.mkdirs();
        try(java.io.FileOutputStream out=new java.io.FileOutputStream(new java.io.File(dir,name+".png"))) {
            require(frame.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out),"PNG capture");
        }
        frame.recycle();
        record(name+" "+js(web,"JSON.stringify({width:innerWidth,height:innerHeight,banner:main.querySelector('.hero').getBoundingClientRect().toJSON(),title:main.querySelector('.hero').innerText.slice(0,90)})"));
    }
    private void layout311() throws Exception {
        boolean phone="phone".equals(args.getString("form"));
        if(phone){
            ui(()->{onDemand.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);return null;});
            check("innerHeight>innerWidth && document.body.classList.contains('odPhone')","Phone touch viewport portrait");
        }
        Object db=get(get(onDemand,"getEngine"),"getDb");
        Method write=db.getClass().getMethod("write",String.class,String.class,String.class);
        Method digest=Class.forName("com.niteowltv.ondemand.EngineKt").getMethod("digest",String.class);
        write.invoke(db,"provider","mdb","{\"enabled\":true,\"key\":\"layout-fixture\"}");
        write.invoke(db,"provider","maze","{\"enabled\":false}");
        org.json.JSONArray scores=new org.json.JSONArray();
        for(Object[] r:new Object[][]{{"imdb",8},{"tmdb",7.6},{"tomatoes",91},{"metacritic",77}})
            scores.put(new org.json.JSONObject().put("source",r[0]).put("value",r[1]));
        for(String[] t:new String[][]{{"show","tt9000311"},{"movie","tt9000312"}})
            write.invoke(db,"cache:mdb-enrich-"+digest.invoke(null,"layout-fixture"),digest.invoke(null,"imdb/"+t[0]+"/"+t[1]+"/"),
                new org.json.JSONObject().put("imdb_id",t[1]).put("ratings",scores).toString());
        String art="https://niteowl.invalid/fight-poster-seed/7577cb240e8ae8c2116d1b38a79f90b2.webp";
        js(web,"window.image311='"+art+"';window.sample311={id:'tt9000311',owner:'cinema',type:'series',name:'Night Shift',background:image311,releaseInfo:'2025',ageRating:'TV-14',runtime:'48 min',genres:['Drama','Mystery'],description:'A late-night call brings two neighbors back to the city where they grew up. As they retrace the route home, they uncover a connection neither remembers. '.repeat(4),videos:Array.from({length:12},(_,k)=>({id:'e'+k,title:['The Arrival','After Midnight','On the Strip'][k%3],season:1,episode:k+1,thumbnail:image311,released:'2025-02-20',runtime:'48 min',overview:'A late arrival changes the course of the investigation.'})),moreLikeThis:[{name:'Desert Roads',id:'other',type:'series',background:image311,poster:image311}]};const origin311=call;call=(op,a)=>{if(op==='meta')return Promise.resolve(Object.assign({},sample311,{type:a.type,id:a.id,videos:a.type==='series'?sample311.videos:[]}));if(op==='featuredSnapshot')return Promise.resolve({items:[{item:sample311,eventId:'night',day:pacificDay(1),source:'Fixture',kinds:[]}],fresh:true});if(op==='networkCatalog'||op==='service')return Promise.resolve({items:[sample311],more:false});return origin311(op,a)};openPage('Home',{},true)");
        check("main.querySelector('.featuredCarousel img.heroArt') && main.querySelector('.heroArt').naturalWidth>0","Featured backdrop decoded in the installed APK");
        shot("Home");
        js(web,"openPage('Network',{network:{id:4,label:'Test Network',categories:[],url:''},parent:'TV Networks'})");
        check("root.firstElementChild.matches('.hero')&&root.firstElementChild.querySelector('.heroArt')&&!!root.firstElementChild.nextElementSibling.querySelector('button')","Network artwork precedes search and browse actions");
        record("Network layers "+js(web,"Array.from(root.firstElementChild.children).map(n=>[n.className,n.currentSrc||'',n.naturalWidth||0,getComputedStyle(n).zIndex,n.getBoundingClientRect().width,n.getBoundingClientRect().height])"));
        shot("Network");
        js(web,"openPage('Hub',{service:{id:'disney-plus',label:'Disney+',accent:'#203050'},parent:'Streaming Services'})");
        check("root.firstElementChild.matches('.hero')&&Array.from(root.querySelectorAll('button')).some(b=>/service search/i.test(b.textContent)&&b.getBoundingClientRect().top>=root.firstElementChild.getBoundingClientRect().bottom-1)","Service Search sits below the service banner");
        check("!!root.firstElementChild.querySelector('.heroArt')&&Array.from(root.querySelectorAll('button')).some(b=>/Refresh/.test(b.textContent)&&b.getBoundingClientRect().top>=root.firstElementChild.getBoundingClientRect().bottom-1)","Service Refresh remains below decoded feature artwork");
        shot("Service");
        js(web,"openPage('Search',{})");
        check("root.firstElementChild.matches('.hero')&&root.querySelector('input').getBoundingClientRect().top>=root.firstElementChild.getBoundingClientRect().bottom-1","Search input sits below the section banner");
        shot("Search");
        js(web,"openPage('Details',{item:Object.assign({},sample311,{id:'tt9000312',type:'movie',videos:[]})})");
        check("main.querySelector('.detailHero .heroArt')&&main.querySelector('.detailActions button')&&!main.querySelector('.detailPoster,.titleCast')","Movie uses shared artwork and playback controls");
        check("main.querySelectorAll('.ratingScore').length===4","Movie ratings bound to the seeded movie ID");
        shot("Movie");
        js(web,"openPage('Details',{item:sample311})");
        check("main.querySelector('.detailHero .heroArt')&&main.querySelectorAll('.episodeRow').length===12 && !!main.querySelector('.episodeSummary[aria-hidden=true]')","Series episode summaries and spoiler masking");
        check("(()=>{const h=main.querySelector('.detailHero'),a=h.querySelector('.heroArt'),r=h.getBoundingClientRect();return h.querySelectorAll('.heroArt').length===1 && !h.querySelector('.detailPoster') && r.width>=innerWidth-2 && Math.abs(a.getBoundingClientRect().width-r.width)<2 && getComputedStyle(a).objectFit==='cover' && +getComputedStyle(a).opacity===1 && root.lastElementChild.matches('.titleRelated')})()","One full-width photographic plane, original aspect and bottom recommendations");
        js(web,"main.scrollTop=0");
        check("main.querySelectorAll('.ratingScore').length===4 && Array.from(main.querySelectorAll('.ratingScore img')).every(i=>i.complete&&i.naturalWidth>0)","Four attributed rating marks rendered from the native adapter with seeded records");
        shot("Series");
        js(web,"main.querySelector('.episodeRow .itemline').focus()");
        if(!phone){
            for(int i=0;i<6;i++)press(KeyEvent.KEYCODE_DPAD_RIGHT);
            check("document.activeElement===main.querySelectorAll('.episodeRow .itemline')[6]&&main.querySelector('.episodeRail').scrollLeft>0","TV remote Right moved six episodes sideways");
            boolean banner=false,actions=false,season=false;
            for(int i=0;i<16;i++){press(KeyEvent.KEYCODE_DPAD_UP);String v=js(web,"(()=>{const n=document.activeElement;return n===menu?'menu':n.matches('.hero')?'banner':n.getAttribute('aria-label')==='Season'?'season':n.closest('.detailActions')?'actions':'other'})()");
              if(v.equals("\"actions\""))actions=true;if(v.equals("\"season\""))season=true;if(v.equals("\"banner\"")){banner=true;break;}if(v.equals("\"menu\""))break;}
            require(banner&&actions&&season,"Up traversed season, actions and banner");
            check("(()=>{const h=document.activeElement.getBoundingClientRect(),m=main.getBoundingClientRect();return h.top>=m.top-1&&h.bottom<=m.bottom+1})()","TV remote restored full banner visibility");
            press(KeyEvent.KEYCODE_DPAD_UP);check("document.activeElement===menu","Menu follows the banner on Up");
        }else{
            js(web,"main.querySelector('.episodeRail').scrollLeft=400;main.querySelector('.spoilerToggle').click();main.scrollTop=main.scrollHeight;");
            check("main.querySelector('.episodeRail').scrollLeft>0 && !main.querySelector('.episodeRow').classList.contains('spoilersHidden')","Phone horizontal episode rail and individual spoiler reveal");
            js(web,"main.scrollTop=0");
            check("main.querySelector('.hero').getBoundingClientRect().top<=main.getBoundingClientRect().top+12","Phone return to top restores artwork");
        }
    }
    private void gridCalendar312() throws Exception {
        final boolean phone="phone".equals(args.getString("form"));
        if(phone) {
            ui(()->{onDemand.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);return null;});
            check("innerHeight>innerWidth","Portrait Phone viewport");
        }
        check("!sections.some(s=>s[0]==='Top 10') && !nav.querySelector('[data-name=\"Top 10\"]') && optionalRows.includes('Top 10 Movies Today') && optionalRows.includes('Top 10 TV Shows Today')","Top 10 absent from sidebar, both Home ranks retained");
        Object engine=get(onDemand,"getEngine"),db=get(engine,"getDb"),calendar=get(engine,"getCalendar");
        Method write=db.getClass().getMethod("write",String.class,String.class,String.class);
        Method digest=Class.forName("com.niteowltv.ondemand.EngineKt").getMethod("digest",String.class);
        Method page=calendar.getClass().getMethod("page",org.json.JSONObject.class);
        String day="2027-02-18";
        org.json.JSONObject show=new org.json.JSONObject("{\"id\":33120,\"name\":\"Regional Pilot\",\"language\":\"English\",\"webChannel\":{\"id\":8888,\"name\":\"Regional Arts TV\"}}");
        org.json.JSONObject ep=new org.json.JSONObject("{\"id\":999981,\"name\":\"Pilot\",\"airdate\":\"2027-02-18\",\"airtime\":\"\",\"season\":1,\"number\":1}").put("_embedded",new org.json.JSONObject().put("show",show));
        org.json.JSONObject finale=new org.json.JSONObject(ep.toString()).put("id",999982).put("name","Finale").put("number",9).put("type","series_finale");
        for(String d:new String[]{"2027-02-17",day,"2027-02-19"})for(String path:new String[]{"schedule?country=US&date="+d,"schedule/web?date="+d}){
            String rows=path.equals("schedule/web?date="+day)?new org.json.JSONArray().put(ep).put(finale).toString():"[]";
            write.invoke(db,"cache:schedule-raw",digest.invoke(null,path),rows);
        }
        String base="https://v3-cinemeta.strem.io/catalog/";
        for(String type:new String[]{"movie","series"}){
            org.json.JSONArray titles=new org.json.JSONArray();
            for(int i=0;i<3;i++)titles.put(new org.json.JSONObject().put("type",type).put("id","tt"+(9900300+i)).put("name",i==0?"Independent Test Title":"Unscheduled Title").put("released",i==0?day:i==1?"2027":"2027-02-19"));
            write.invoke(db,"cache:cinema",digest.invoke(null,base+type+"/year/genre=2027.json"),new org.json.JSONObject().put("metas",titles).toString());
        }
        String sources=get(calendar,"sources").toString();
        require(sources.contains("cinema-series")&&sources.contains("maze")&&!sources.contains("trakt-"),"Default sources do not require Trakt");
        record("Default calendar works with Trakt disconnected");
        for(String id:new String[]{"cinema","cinema-series","maze"}){
            org.json.JSONObject query=new org.json.JSONObject().put("day",day).put("source",id).put("page",1);
            org.json.JSONObject data=(org.json.JSONObject)page.invoke(calendar,query);
            org.json.JSONArray rows=data.getJSONArray("items");
            if(id.equals("maze")){
                require(rows.length()==2&&rows.getJSONObject(0).getString("channel").equals("Regional Arts TV")&&rows.toString().contains("Series finale"),"Independent channel, premiere and finale");
            }else require(rows.length()==1&&rows.toString().contains("Independent Test Title")&&!rows.toString().contains("Unscheduled Title"),"Exact date gate on "+id);
            require(((org.json.JSONObject)calendar.getClass().getMethod("read",org.json.JSONObject.class).invoke(calendar,query)).getBoolean("fresh"),"Cache round trip");
        }
        record("On-device calendar adapter included a movie, a new series, a non-directory web channel and a series finale. Missing or nonmatching dates were excluded.");
        js(web,"window.nativeCall312=call;window.rows312=Array.from({length:60},(_,i)=>({id:'tt'+(98100+i),owner:'cinema',name:'Test title '+(i+1),releaseDate:pacificDay(),releaseInfo:pacificDay().slice(0,4),type:'movie'}));call=(op,a)=>op==='catalog'?Promise.resolve({rawCount:60,items:rows312.map(x=>Object.assign({},x,{type:a.type}))}):op==='addons'?Promise.resolve([{id:'cinema',label:'Cinemeta',enabled:true,system:true}]):op==='manifest'?Promise.resolve({catalogs:['movie','series'].flatMap?['movie','series'].flatMap(t=>['year','top'].map(id=>({type:t,id,extra:[]}))):[{type:'movie',id:'year',extra:[]},{type:'movie',id:'top',extra:[]},{type:'series',id:'year',extra:[]},{type:'series',id:'top',extra:[]}]}):nativeCall312(op,a)");
        String fullGrid="(()=>{const g=root.querySelector('.virtualGrid');if(!g||g.children.length<3)return false;const v=g.getBoundingClientRect(),rects=Array.from(g.children).map(x=>x.getBoundingClientRect()),row=rects.filter(x=>Math.abs(x.top-rects[0].top)<1);return row.length>=2&&Math.abs(row[0].left-v.left)<1.5&&Math.abs(row[row.length-1].right-v.right)<1.5})()";
        for(String section:new String[]{"Movies","TV Shows","New Release Movies","New Release TV Shows"}){
            js(web,"openPage('"+section+"',{},true)");
            check(fullGrid,section+" fills the usable width on a complete poster row");
        }
        js(web,"(function(){const v=el('div','grid');add(root,v);for(const i of rows312)add(v,card(i));})()");
        check("(()=>{const g=root.querySelector('.grid'),cs=getComputedStyle(g),r=g.getBoundingClientRect(),first=g.firstChild.getBoundingClientRect(),row=Array.from(g.children).map(x=>x.getBoundingClientRect()).filter(x=>Math.abs(x.top-first.top)<1);return Math.abs(row[row.length-1].right+parseFloat(cs.paddingRight)-r.right)<=1.5})()","Standard poster grid fills the row");
        js(web,"call=(op,a)=>op==='calendarSources'?Promise.resolve(['maze','cinema','cinema-series']):nativeCall312(op,a);openPage('Release Calendar',{day:'2027-02-18'},true)");
        check("root.textContent.includes('Regional Pilot')&&root.textContent.includes('Independent Test Title')","All Releases renders dated titles from outside the service and network lists");
        check("calendarKinds.includes('All Releases')&&calendarKinds.includes('New Movies')&&calendarKinds.includes('New Series')&&!!root.querySelector('.releaseCard .releaseStatus') && !Array.from(root.querySelectorAll('.releaseCard button')).some(b=>b.textContent==='Watch Now')","Three release filters present, future events labeled Upcoming without a playback claim");
        for(String kind:new String[]{"New Series","New Movies"}){
            js(web,"openPage('Release Calendar',{day:'2027-02-18',kind:'"+kind+"'},true)");
            check("root.querySelectorAll('.releaseKind').length>0 && Array.from(root.querySelectorAll('.releaseKind')).every(x=>x.dataset.type==='"+(kind.equals("New Movies")?"movie":"series")+"')",kind+" filters actual calendar rows");
        }
    }
    private void runRoutes() throws Exception {
        Context ctx=getTargetContext();
        home=startActivitySync(new Intent().setClassName(ctx,ctx.getPackageName()+".MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor("original Home",()->ui(()->home.hasWindowFocus() && button(home.getWindow().getDecorView(),"ON DEMAND")!=null));
        openModule();
        if ("grid312".equals(args.getString("phase"))) {gridCalendar312();return;}
        if ("layout311".equals(args.getString("phase"))) {layout311();return;}
        if ("banner310".equals(args.getString("phase"))) {banner310();return;}
        if ("details309".equals(args.getString("phase"))) {details309();return;}
        if ("trakt308".equals(args.getString("phase"))) {traktPosters();return;}
        if ("back308".equals(args.getString("phase")) || "back304".equals(args.getString("phase"))) {
            categoryBack();
            return;
        }
        if("episode".equals(args.getString("phase")) || "focus307".equals(args.getString("phase"))){episodePlayback();return;}
        if("service".equals(args.getString("phase"))){
            js(web,"window.serviceCalls=[];const realCall=call;call=(op,a)=>{if(op==='calendarSources'){serviceCalls.push(op);return Promise.resolve(['maze'])}if(op==='calendarRead'){serviceCalls.push(op);return Promise.resolve({items:[],fresh:true})}return realCall(op,a)}");
            String[] labels={"New episodes","Season premieres"};
            String[] kinds={"New episodes","Season premiere"};
            for(int i=0;i<labels.length;i++){
                js(web,"serviceCalls.length=0;openPage('Hub',{service:{id:'netflix',label:'Netflix'},parent:'Streaming Services'});");
                js(web,"Array.from(main.querySelectorAll('button')).find(b=>b.textContent==='"+labels[i]+"').focus()");
                Thread.sleep(350);
                check("route.name==='Hub' && serviceCalls.length===0 && document.activeElement.textContent==='"+labels[i]+"'","Focusing "+labels[i]+" leaves schedules closed");
                press(KeyEvent.KEYCODE_DPAD_CENTER);
                check("route.name==='Release Calendar' && route.serviceId==='netflix' && route.kind==='"+kinds[i]+"' && serviceCalls.includes('calendarRead')","OK opens "+labels[i]+" for the selected service");
            }
            return;
        }
        if(!"paging".equals(args.getString("phase"))){
        // Local release and catalog fixtures exercise the packaged UI without provider accounts.
        js(web,"window.fixtureItems=Array.from({length:12},(_,n)=>({item:{name:'Fixture '+n,id:'test'+n,type:'movie',trailerId:'abcdEFGhijk',releaseInfo:'2026'},eventId:'film:'+n,day:pacificDay(1),source:'Fixture',kinds:[]}));"+
            "const originalCall=call;call=(op,args)=>{if(op==='featuredSnapshot')return Promise.resolve({items:fixtureItems,fresh:true});if(op==='calendarSources')return Promise.resolve(['maze']);if(op==='calendarRead')return Promise.resolve({items:fixtureItems.map(x=>Object.assign({},x,{day:args.day})),fresh:true});return originalCall(op,args)};openPage('Home',{},true);");
        check("document.activeElement.matches('.featuredCarousel') && rail.offsetWidth===0 && document.querySelector('.featureActions').offsetWidth>0","Banner initially focused, sidebar hidden");
        press(22);check("document.activeElement.getAttribute('aria-label')==='Featured · Fixture 1'","DPAD Right advances the title and holds banner focus");
        press(21);check("document.activeElement.getAttribute('aria-label')==='Featured · Fixture 0'","DPAD Left returns to previous title");
        press(20);check("document.activeElement.textContent==='More Info'","Down opens the banner action row");
        press(22);check("document.activeElement.textContent==='Watch Trailer'","Right reaches Trailer");
        press(22);check("document.activeElement.textContent.includes('My List')","Right reaches My List");
        press(22);press(22);check("document.activeElement.textContent==='Remind Me'","Right stops at the last banner action");
        press(19);press(19);check("document.activeElement.id==='menu'","Top-left menu reachable with Up");
        press(23);check("document.body.classList.contains('drawer') && nav.contains(document.activeElement)","OK opens the menu");
        press(22);check("document.activeElement.matches('.featuredCarousel') && !navigationOpen()","Right restores content focus after menu closes");
        js(web,"navTo('Settings')");
        check("document.activeElement.getAttribute('aria-label')==='Poster size'","Poster size is available in On Demand Settings");
        press(23);check("Array.from(document.querySelectorAll('.tvOption')).map(n=>n.textContent).join('|')==='Compact|Dense|Standard|Balanced|Comfort|Large'","Dark picker lists all six poster widths");
        js(web,"document.querySelector('.tvOption').focus()");press(20);press(20);press(20);press(23);
        check("Owl.get('tvPosterSize')==='Balanced' && tvRemote.posterWidth()===126 && document.activeElement.getAttribute('aria-label')==='Poster size'","Balanced saved to active profile and focus returned to the setting");
        js(web,"navTo('Release Calendar')");
        check("document.querySelectorAll('.releaseCard').length>=8","Calendar loaded fixture release cards");
        js(web,"tvRemote.first(document.querySelector('.releaseList'))");
        press(22);check("document.activeElement.matches('.releaseCard[aria-expanded=false]')","Right moves between whole calendar cards");
        press(20);check("document.activeElement.matches('.releaseCard[aria-expanded=false]')","Down moves between whole cards");
        press(23);check("document.activeElement.matches('.releaseOpen')","OK enters a release card");
        press(20);check("document.activeElement.closest('.releaseCommands')!==null","Card commands reachable after OK");
        press(4);check("document.activeElement.matches('.releaseCard[aria-expanded=false]')","Back leaves card commands");
        press(4);check("document.body.classList.contains('drawer') && document.activeElement.dataset.name==='Release Calendar'","Back from the scrolled calendar opens its hidden tab");
        press(4);check("!navigationOpen() && document.activeElement.matches('.releaseCard[aria-expanded=false]')","Second Back closes the drawer and restores the calendar card");
        ui(()->{onDemand.finish();return null;});waitFor("native Home return",()->ui(()->home.hasWindowFocus()));
        openModule();
        }
        press(4);check("document.body.classList.contains('drawer') && document.activeElement.dataset.name==='Home'","First Back on catalog Home focuses its hidden Home tab");
        js(web,"nav.querySelector('[data-name=Movies]').focus()");press(23);check("route.name==='Movies' && !navigationOpen()","Selecting Movies by its label opens its section");
        js(web,"const beforeCatalog=call;window.skips=[];call=(op,a={})=>{if(op==='addons')return Promise.resolve([{id:'cinema',enabled:true,system:true}]);if(op==='manifest')return Promise.resolve({catalogs:[{id:'top',type:'movie',extra:[{name:'skip'}]}]});if(op==='catalog' && a.id==='top'){const skip=+(a.extra.skip||0);skips.push(skip);let items=Array.from({length:skip<80?40:0},(_,n)=>({id:'fixture-'+(skip+n),name:'Fixture '+(skip+n),type:'movie'}));return new Promise(ok=>setTimeout(()=>ok({items,rawCount:items.length}),400))}return beforeCatalog(op,a)};openPage('Movies',{},true)");
        check("document.querySelector('.virtualGrid .tile')!==null && skips.join()==='0'","Movies has first page of fixture posters");
        js(web,"main.scrollTop=main.scrollHeight");
        check("skips.includes(40) && document.querySelector('.empty').textContent.includes('80 titles')","Scrolling loads a second page without pressing OK");
        js(web,"main.scrollTop=main.scrollHeight");
        check("skips.join()==='0,40,80' && !document.querySelector('.pageContinuation')","Pagination stops at the end of the catalog");
        js(web,"window.drawerOrigin=document.activeElement");
        press(4);check("document.activeElement.dataset.name==='Movies' && navigationOpen()","Back from Movies focuses its tab");
        press(4);check("!navigationOpen() && document.activeElement===drawerOrigin","Second Back restores Movies content focus");
        ui(()->{onDemand.finish();return null;});waitFor("native Home from Movies",()->ui(()->home.hasWindowFocus()));
        for(String label:new String[]{"LIVE TV. Channels, Favorites and TV Guide","SPORTS. Live Games, Game Day and Fight Night","MULTIVIEW PRO. Multiple screens, live sports and custom layouts","ON DEMAND"}){
            require(ui(()->button(home.getWindow().getDecorView(),label).isShown()),label);
        }
        record("All four approved Home cards visible on return");
        if("paging".equals(args.getString("phase")))return;
        openModule();check("tvRemote.posterWidth()===126","Poster width persisted across module restart");
    }
    @Override public void onStart(){Bundle result=new Bundle();try{runRoutes();result.putString("outcome","PASS");finish(Activity.RESULT_OK,result);}
        catch(Throwable t){try{if(web!=null)record("At failure "+js(web,"[document.activeElement.outerHTML.slice(0,180),typeof route==='undefined'?'':route&&route.name]"));}catch(Exception ignored){}
        result.putString("failure",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,result);}}
}
