package com.niteowltv.player;

import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import com.android.apksig.ApkVerifier;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.*;

/**
 * Host-side check of the signed APK pair. Reads AndroidManifest.xml through each
 * archive's own AssetManager, renders the referenced artwork and calls the app's
 * update validator. It does not install an APK or exercise the OEM launcher cache.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SuppressWarnings("deprecation")
public class UpgradeGate {
    private static final String NS="http://schemas.android.com/apk/res/android";
    private final Map<String,Bitmap> previous=new HashMap<>();
    private PackageInfo read(File apk, String name, boolean old)throws Exception {
        assertTrue(apk.isFile());
        ApkVerifier.Result proof=new ApkVerifier.Builder(apk).build().verify();
        assertTrue(proof.isVerified() && proof.isVerifiedUsingV2Scheme() && proof.isVerifiedUsingV3Scheme());
        assertEquals(1,proof.getSignerCertificates().size());
        PackageInfo pkg=new PackageInfo();
        pkg.signatures=new Signature[]{new Signature(proof.getSignerCertificates().get(0).getEncoded())};
        AssetManager assets=AssetManager.class.getDeclaredConstructor().newInstance();
        Method add=AssetManager.class.getMethod("addAssetPath",String.class);
        int cookie=(Integer)add.invoke(assets,apk.getAbsolutePath());
        assertTrue(cookie>0);
        Resources base=RuntimeEnvironment.getApplication().getResources();
        Resources resources=new Resources(assets,base.getDisplayMetrics(),base.getConfiguration());
        int draws=0;
        try(XmlResourceParser xml=assets.openXmlResourceParser(cookie,"AndroidManifest.xml")){
            while(xml.next()!=XmlResourceParser.END_DOCUMENT){
                if(xml.getEventType()!=XmlResourceParser.START_TAG)continue;
                if(xml.getName().equals("manifest")){
                    pkg.packageName=xml.getAttributeValue(null,"package");
                    pkg.setLongVersionCode(xml.getAttributeIntValue(NS,"versionCode",0));
                    pkg.versionName=xml.getAttributeValue(NS,"versionName");
                }
                if(!xml.getName().equals("application"))continue;
                assertEquals(old?"NITEOWL TV":"Score Cinema",xml.getAttributeValue(NS,"label"));
                for(String k:new String[]{"icon","roundIcon","banner"}){
                    int rid=xml.getAttributeResourceValue(NS,k,0);
                    assertNotEquals(0,rid);
                    Drawable logo=resources.getDrawableForDensity(rid,320,null);
                    int w=k.equals("banner")?640:216, h=w==640?360:216;
                    Bitmap frame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                    logo.setBounds(0,0,w,h);logo.draw(new Canvas(frame));
                    if(old)previous.put(k,frame);
                    else {
                        assertFalse(frame.sameAs(previous.get(k)));
                        int expected=k.equals("icon")?R.mipmap.platinum_owl:k.equals("roundIcon")?
                            R.mipmap.platinum_round:R.drawable.platinum_tv;
                        Drawable reference=base.getDrawableForDensity(expected,320,null);
                        Bitmap expectedFrame=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                        reference.setBounds(0,0,w,h);reference.draw(new Canvas(expectedFrame));
                        assertTrue("Packaged "+k+" did not match the Score Cinema resource",frame.sameAs(expectedFrame));
                        expectedFrame.recycle();
                    }
                    File folder=new File(System.getProperty("evidence","build/upgrade"),name);
                    folder.mkdirs();
                    try(FileOutputStream out=new FileOutputStream(new File(folder,(old?"old-":"new-")+k+".png"))){
                        assertTrue(frame.compress(Bitmap.CompressFormat.PNG,100,out));
                    }
                    draws++;
                }
            }
        }
        assertEquals(3,draws);
        assertEquals("com.niteowltv.player",pkg.packageName);
        assertEquals(old?462:463,pkg.getLongVersionCode());
        assertEquals(old?"4.1.13-M08.4.5":"1.0",pkg.versionName);
        return pkg;
    }
    @Test public void fromSavedRelease()throws Exception{
        String name=System.getProperty("variant","Shield");
        PackageInfo prior=read(new File(System.getProperty("previous"),"NiteOwl-"+name+"-M08.4.5.apk"),name,true);
        PackageInfo next=read(new File(System.getProperty("current"),"ScoreCinema-"+name+"-1.0.apk"),name,false);
        assertArrayEquals(prior.signatures,next.signatures);
        assertTrue(ApplicationUpdates.Companion.validUpdate(prior,next));
        assertFalse(ApplicationUpdates.Companion.validUpdate(next,prior));
        assertFalse(ApplicationUpdates.Companion.validUpdate(next,next));
        System.out.println(name+" signed manifests 462 -> 463, three launcher resources replaced, in-app gate accepted upgrade and rejected older/equal versions");
    }
}
