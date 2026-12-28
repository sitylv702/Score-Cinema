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
    private void check(String expression,String title) throws Exception {
        waitFor(title,()->"true".equals(js(web,expression)));record(title);
    }
    private void press(int key) throws Exception { sendKeyDownUpSync(key); Thread.sleep(110); }
    private void openModule() throws Exception {
        ActivityMonitor monitor=addMonitor("com.niteowltv.ondemand.MainActivity",null,false);
        ui(()->{button(home.getWindow().getDecorView(),"ON DEMAND").performClick();return null;});
        Activity module=monitor.waitForActivityWithTimeout(40000); removeMonitor(monitor);
        require(module!=null,"On Demand activity");web=(WebView)get(module,"getWeb");
        ui(()->{web.requestFocus();return null;});
        check("typeof route!=='undefined' && route && route.name==='Home'","Integrated On Demand Home opened");
    }
    private void tap(String selector) throws Exception {
        String el = "document.querySelector("+org.json.JSONObject.quote(selector)+")";
        js(web,el+".scrollIntoView({block:'nearest',inline:'nearest'})");
        Thread.sleep(180);
        String coords=js(web,"(()=>{const b="+el+".getBoundingClientRect();return [(b.left+b.right)/2,(b.top+b.bottom)/2,window.innerWidth]})()");
        org.json.JSONArray xy=new org.json.JSONArray(coords);
        int[] bounds=ui(()->{int[] pos=new int[2];web.getLocationOnScreen(pos);return new int[]{pos[0],pos[1],web.getWidth()};});
        double scale=bounds[2]/xy.getDouble(2);
        float x=(float)(bounds[0]+scale*xy.getDouble(0)),y=(float)(bounds[1]+scale*xy.getDouble(1));
        long start=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,x,y,0);
            e.setSource(InputDevice.SOURCE_TOUCHSCREEN);sendPointerSync(e);e.recycle();Thread.sleep(80);
        }
    }
    private void runRoutes() throws Exception {
        Context ctx=getTargetContext();
        home=startActivitySync(new Intent().setClassName(ctx,ctx.getPackageName()+".MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitFor("original Home",()->ui(()->home.hasWindowFocus() && button(home.getWindow().getDecorView(),"ON DEMAND")!=null));
        openModule();
        check("!Owl.tv() && document.body.classList.contains('odPhone') && !rail.offsetWidth","Mobile flavor and closed phone navigation");
        tap("#menu");check("rail.offsetWidth>0","Touch opens the menu");
        tap("[data-name=Settings]");check("route.name==='Settings' && !navigationOpen()","Touch opens Settings");
        tap("[aria-label='Poster size']");check("document.querySelectorAll('.tvOption').length===6","Six size options on mobile");
        tap(".tvOption:last-child");check("Owl.get('tvPosterSize')==='Large' && tvRemote.posterWidth()===140 && !document.querySelector('.tvPicker')","Touch selects Large and saves to active profile");
        press(4);check("route.name==='Home'","Android Back returns to On Demand Home");
        press(4);waitFor("native Home return",()->ui(()->home.hasWindowFocus()));record("Android Back returns to integrated native Home");
        openModule();check("tvRemote.posterWidth()===140","Phone poster size persisted across module restart");
    }
    @Override public void onStart(){Bundle result=new Bundle();try{runRoutes();result.putString("outcome","PASS");finish(Activity.RESULT_OK,result);}
        catch(Throwable t){try{if(web!=null)record("At failure "+js(web,"[document.activeElement.outerHTML.slice(0,180),typeof route==='undefined'?'':route&&route.name]"));}catch(Exception ignored){}
        result.putString("failure",android.util.Log.getStackTraceString(t));finish(Activity.RESULT_CANCELED,result);}}
}
