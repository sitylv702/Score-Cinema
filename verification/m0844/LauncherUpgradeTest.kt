@file:Suppress("DEPRECATION")
package com.niteowltv.player

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Process
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.util.zip.ZipFile

/**
 * Run in a fresh test JVM per variant with -DoldApk and -DnewApk pointing to
 * the signed M08.4.3 and M08.4.4 releases. Exercise Android archive resources
 * and the simulated package registry in place. No device launcher cache,
 * PackageInstaller transaction, or actual user database is exercised.
 * Verify both signatures independently with apksigner before this check.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="w960dp-h540dp-land-television-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LauncherUpgradeTest {
    private val pkg="com.niteowltv.player"
    private val component=ComponentName(pkg,"$pkg.MainActivity")
    private val ns="http://schemas.android.com/apk/res/android"
    private val app get()=RuntimeEnvironment.getApplication()
    private val pm get()=app.packageManager
    private val categories=listOf(Intent.CATEGORY_LAUNCHER,Intent.CATEGORY_LEANBACK_LAUNCHER)
    private data class Mark(val icon:Int,val round:Int,val banner:Int)
    private data class State(val code:Int,val certificate:String,val icon:List<Int>,val banner:List<Int>)

    private fun certificate(apk:File):String=ZipFile(apk).use{z->
        val entry=z.entries().asSequence().single{it.name.startsWith("META-INF/") && it.name.endsWith(".RSA")}
        val cert=z.getInputStream(entry).use{CertificateFactory.getInstance("X.509").generateCertificates(it).single()}
        MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(""){"%02x".format(it)}
    }

    private fun render(res:Resources,id:Int,banner:Boolean,version:Int):List<Int>{
        val drawable=res.getDrawable(id,null)
        if(!banner){
            check(drawable is AdaptiveIconDrawable)
            if(version==461)check(drawable.monochrome!=null)
        }else check(drawable.intrinsicWidth*9==drawable.intrinsicHeight*16)
        val w=if(banner)640 else 216
        val h=if(banner)360 else 216
        val b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        try{
            drawable.setBounds(0,0,w,h)
            drawable.draw(Canvas(b))
            val pixels=IntArray(w*h)
            b.getPixels(pixels,0,w,0,0,w,h)
            val silver=pixels.count{pixel->
                val r=(pixel shr 16) and 255
                val g=(pixel shr 8) and 255
                val bl=pixel and 255
                val lo=minOf(r,g,bl)
                lo>130 && maxOf(r,g,bl)-lo<38 && pixel ushr 24>128
            }
            check(silver>w*h/400){"Blank launcher artwork, resource $id"}
            return listOf(silver,pixels.contentHashCode())
        }finally{b.recycle()}
    }

    private fun publish(property:String,expected:Int):State{
        val apk=File(requireNotNull(System.getProperty(property))).canonicalFile
        check(apk.isFile)
        val signer=certificate(apk)
        check(signer=="9c1c7f2e58d47fa67f38029e317c2c234c40203049a4b263e439c0b2bcd73837")
        val assets=AssetManager::class.java.getDeclaredConstructor().apply{isAccessible=true}.newInstance()
        val cookie=AssetManager::class.java.getMethod("addAssetPath",String::class.java)
            .invoke(assets,apk.path) as Int
        check(cookie!=0)
        val res=Resources(assets,app.resources.displayMetrics,app.resources.configuration)
        var code=0
        var version=""
        var application=Mark(0,0,0)
        var activity=Mark(0,0,0)
        var inMain=false
        var filter:IntentFilter?=null
        var filterIcon=0
        val launchFilters=mutableListOf<IntentFilter>()
        // PackageInfo omits intent filters and some round-icon fields. Obtain
        // these from the same installed artifact's compiled binary manifest.
        assets.openXmlResourceParser(cookie,"AndroidManifest.xml").use{x->
            fun attr(k:String)=x.getAttributeValue(ns,k).orEmpty()
            fun ref(k:String)=x.getAttributeResourceValue(ns,k,0)
            fun mark()=Mark(ref("icon"),ref("roundIcon"),ref("banner"))
            while(true)when(x.next()){
                XmlPullParser.END_DOCUMENT->break
                XmlPullParser.START_TAG->when(x.name){
                    "manifest"->{
                        check(x.getAttributeValue(null,"package")==pkg)
                        code=x.getAttributeIntValue(ns,"versionCode",0)
                        version=attr("versionName")
                    }
                    "application"->application=mark()
                    "activity"->{
                        inMain=attr("name")==component.className
                        if(inMain){
                            check(x.getAttributeBooleanValue(ns,"exported",false))
                            activity=mark()
                        }
                    }
                    "intent-filter"->if(inMain){filter=IntentFilter();filterIcon=ref("icon")}
                    "action"->filter?.addAction(attr("name"))
                    "category"->filter?.addCategory(attr("name"))
                }
                XmlPullParser.END_TAG->when(x.name){
                    "activity"->inMain=false
                    "intent-filter"->{
                        filter?.takeIf{it.hasAction(Intent.ACTION_MAIN)}?.let{
                            if(expected==461)check(filterIcon==application.icon)
                            launchFilters+=it
                        }
                        filter=null
                    }
                }
            }
        }
        check(code==expected && version==(if(expected==460)"4.1.13-M08.4.3" else "4.1.13-M08.4.4"))
        check(categories.all{category->launchFilters.any{it.hasCategory(category)}})
        if(expected==461)check(activity==application)
        val names=listOf(application.icon,application.round,application.banner).map{res.getResourceEntryName(it)}
        check(names==if(expected==461)listOf("platinum_owl","platinum_round","platinum_tv")
            else listOf("ic_launcher","ic_launcher","banner")){names}
        // Some versions of the shadow do not implement the archive parser.
        // The fallback constructs the launcher record only from the XML above.
        val parsed=runCatching{pm.getPackageArchiveInfo(apk.path,PackageManager.GET_ACTIVITIES)}.getOrNull()
        val record=parsed?:PackageInfo().apply{
            packageName=pkg;versionCode=code;versionName=version
            val recordApp=ApplicationInfo().apply{
                packageName=pkg;icon=application.icon;banner=application.banner
            }
            applicationInfo=recordApp
            activities=arrayOf(ActivityInfo().apply{
                packageName=pkg;name=component.className;exported=true
                icon=activity.icon;banner=activity.banner;applicationInfo=recordApp
            })
        }
        check(record.packageName==pkg && record.versionCode==code)
        val info=requireNotNull(record.applicationInfo)
        info.sourceDir=apk.path;info.publicSourceDir=apk.path
        info.uid=Process.myUid();info.dataDir=app.applicationInfo.dataDir
        val main=requireNotNull(record.activities).single{it.name==component.className}
        main.applicationInfo=info
        val registry=Shadows.shadowOf(pm)
        // Install the activity separately so the shadow creates an intent-filter table.
        record.activities=record.activities.orEmpty().filterNot{it.name==component.className}.toTypedArray()
        registry.installPackage(record)
        registry.addOrUpdateActivity(main)
        registry.clearIntentFilterForActivity(component)
        launchFilters.forEach{registry.addIntentFilterForActivity(component,it)}
        check(pm.getPackageInfo(pkg,0).versionCode==code)
        check(pm.getApplicationInfo(pkg,0).sourceDir==apk.path)
        for(category in categories){
            val intent=Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(pkg)
            val resolved=requireNotNull(pm.resolveActivity(intent,0)?.activityInfo)
            check(resolved.packageName==pkg && resolved.name==component.className && resolved.exported)
            val owner=requireNotNull(resolved.applicationInfo)
            val effectiveIcon=resolved.icon.takeIf{it!=0}?:owner.icon
            val effectiveBanner=resolved.banner.takeIf{it!=0}?:owner.banner
            check(effectiveIcon in listOf(application.icon,application.round) && effectiveBanner==application.banner)
        }
        val icon=render(res,application.icon,false,code)
        val round=render(res,application.round,false,code)
        val banner=render(res,application.banner,true,code)
        println("LAUNCH code=$code parser="+(if(parsed!=null)"archive" else "binary XML")+
            " resolved=$categories resources=$names rendered=$icon/$round/$banner")
        assets.close()
        return State(code,signer,icon,banner)
    }

    @Test fun replaceLauncherEntryInPlace(){
        if(BuildConfig.FLAVOR=="mobile")RuntimeEnvironment.setQualifiers("w432dp-h936dp-port-xxhdpi")
        // The fixture host has its own test ID. Each APK package is verified in publish().
        val old=publish("oldApk",460)
        val key="launcher-upgrade-fixture"
        val token=java.util.UUID.randomUUID().toString()
        check(app.getSharedPreferences(key,0).edit().putString("profile",token).commit())
        val newer=publish("newApk",461)
        check(newer.code>old.code && newer.certificate==old.certificate)
        check(newer.icon!=old.icon && newer.banner!=old.banner){"Unchanged launcher rendering"}
        check(pkg !in Shadows.shadowOf(pm).deletedPackages)
        check(app.getSharedPreferences(key,0).getString("profile",null)==token)
        println("LAUNCH simulated replacement 460 -> 461, unchanged signer, sentinel retained. No device launcher exercised.")
    }
}
