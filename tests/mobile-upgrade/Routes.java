package com.niteowl.integration;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

public class Routes extends Instrumentation {
    private String step;
    @Override public void onCreate(Bundle args) { super.onCreate(args); step=args.getString("step"); start(); }
    @Override public void onStart() {
        Bundle result=new Bundle();
        try {
            Context app=getTargetContext();
            int code=app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionCode;
            SharedPreferences marker=app.getSharedPreferences("upgrade_test_only",Context.MODE_PRIVATE);
            if("seed".equals(step)){
                if(code!=301 || !marker.edit().putString("marker","mobile-301").commit())throw new AssertionError("seeding version "+code);
            }else{
                if(code!=306 || !"mobile-301".equals(marker.getString("marker","")))throw new AssertionError("missing retained value or wrong build "+code);
            }
            result.putString("outcome","PASS "+step+" versionCode="+code);
            finish(Activity.RESULT_OK,result);
        }catch(Throwable e){result.putString("outcome","FAIL "+e.toString());finish(Activity.RESULT_CANCELED,result);}
    }
}
