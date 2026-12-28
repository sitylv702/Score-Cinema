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
    private void runRoutes() throws Exception {
        Context c=getTargetContext();String live=c.getPackageName();
        Activity home=startActivitySync(new Intent().setClassName(c,live+".MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        String[] labels={"LIVE TV. Channels, Favorites and TV Guide","SPORTS. Live Games, Game Day and Fight Night","MULTIVIEW PRO. Multiple screens, live sports and custom layouts","ON DEMAND"};
        String[] modes={"live","sports","multi","ondemand"};
        String only=args.getString("only","");
        for(int i=0;i<labels.length;i++) {
            String mode=modes[i],label=labels[i];if(!only.isEmpty()&&!only.equals(mode))continue;
            boolean od=mode.equals("ondemand");
            waitFor("Home ready for "+mode,()->ui(()->{
                View b=button(home.getWindow().getDecorView(),label);return b!=null&&b.isShown()&&b.getWidth()>0&&home.hasWindowFocus();
            }));
            if(i==0 && "true".equals(args.getString("fresh"))) {
                require(!c.getDatabasePath("ondemand-niteowl.db").exists(),"On Demand DB created during Live startup");
                record("On Demand database absent at first Live startup");
            }
            ActivityMonitor target=addMonitor(od?"com.niteowltv.ondemand.MainActivity":live+".PlayerActivity",null,false);
            ui(()->{require(button(home.getWindow().getDecorView(),label).performClick(),label);return null;});
            Activity a=target.waitForActivityWithTimeout(45000);removeMonitor(target);require(a!=null,mode+" activity");
            if(od){
                WebView w=(WebView)get(a,"getWeb");
                waitFor("On Demand shell",()->"true".equals(js(w,"typeof route!=='undefined' && route && route.name==='Home' && typeof Niteowl.session==='function'")));
                String names=js(w,"Array.from(document.querySelectorAll('.navitem')).map(b=>b.dataset.name).join('|')");
                for(String section:new String[]{"Movies","TV Shows","Streaming Services","TV Networks","Release Calendar","Profiles","Settings"})require(names.contains(section),section+" missing from "+names);
                record("On Demand WebView and native bridge rendered "+names);
                js(w,"document.querySelector('[data-name=Settings]').click()");
                waitFor("On Demand own Settings",()->"true".equals(js(w,"route.name==='Settings' && document.body.innerText.includes('Playback Providers')")));
                ui(()->{a.onBackPressed();return null;});
                waitFor("On Demand back to catalog",()->"true".equals(js(w,"route.name==='Home'")));
                ui(()->{a.onBackPressed();return null;});
            } else {
                require(mode.equals(a.getIntent().getStringExtra("mode")),mode+" intent");
                waitFor(mode+" content",()->ui(()->{
                    if(mode.equals("sports")) {
                        if(!"live".equals(get(a,"getMode")) || ((List<?>)get(a,"getSportsResult")).isEmpty())return false;
                    } else if(!mode.equals(get(a,"getMode")))return false;
                    if(mode.equals("multi"))return ((List<?>)get(a,"getTileViews")).size()>=2;
                    try {return ((ListView)get(a,"getChannels")).getCount()>0;}catch(InvocationTargetException e){return false;}
                }));
                record(mode+" opened with fixture content");
                if(mode.equals("multi")&&"true".equals(args.getString("frame"))){
                    waitFor("saved MultiView first frame",()->ui(()->{
                        Object player=((Map<?,?>)get(a,"getTiles")).get(0);if(player==null)return false;
                        Object counters=get(player,"getVideoDecoderCounters");if(counters==null)return false;
                        get(counters,"ensureUpdated");return counters.getClass().getField("renderedOutputBufferCount").getInt(counters)>0;
                    }));
                    record("saved MultiView tile decoded video");
                }
                ui(()->{a.onBackPressed();return null;});
                if(!a.isFinishing())ui(()->{a.finish();return null;});
            }
            waitFor("same Home after "+mode,()->ui(()->home.hasWindowFocus()&&button(home.getWindow().getDecorView(),label).isShown()));
            record(mode+" returned to original Home");
        }
        ui(()->{home.finish();return null;});
    }
    @Override public void onStart(){Bundle b=new Bundle();try{runRoutes();b.putString("outcome","PASS");finish(Activity.RESULT_OK,b);}
        catch(Throwable t){b.putString("failure",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,b);}}
}
