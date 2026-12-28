package com.niteowltv.player

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File

class ApplicationUpdates:NightScreen(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var updateJob:Job?=null
    private val installed by lazy { packageManager.getPackageInfo(packageName,PackageManager.GET_SIGNATURES) }
    private var pendingPermissionFile:String?=null
    private fun show(builder:AlertDialog.Builder){builder.show()}
    private fun notice(title:String,message:String){show(AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("Close",null))}
    override fun onCreate(state:Bundle?){super.onCreate(state)
        pendingPermissionFile=state?.getString("pending-update")
        val layout=android.widget.LinearLayout(this).apply{orientation=1;setPadding(24,24,24,24)}
        layout.addView(android.widget.TextView(this).apply{text="Application Updates  •  Installed version "+installed.versionName})
        layout.addView(android.widget.Button(this).apply{text="Check for updates";setOnClickListener{
            isEnabled=false
            scope.launch{
                val result=withContext(Dispatchers.IO){runCatching{
                    val tags=Feeds.read("https://api.github.com/repos/sitylv702/Score-Cinema/releases"){org.json.JSONArray(it.bufferedReader().readText())}
                    val versions=(0 until tags.length()).map{tags.getJSONObject(it)}.filter{!it.optBoolean("draft") && !it.optBoolean("prerelease")}.mapNotNull{
                        Regex("""(?<![0-9])([0-9]+)\.([0-9]+)\.([0-9]+)(?:\.[0-9]+)?(?![0-9])""").find(it.optString("tag_name"))?.value
                    }
                    fun key(v:String)=(v.split('.')+listOf("0","0","0","0")).take(4).fold(0L){n,p->n*10000+(p.toIntOrNull()?:0)}
                    versions.filter{key(it)>key(installed.versionName.orEmpty())}.maxByOrNull{key(it)}
                }}
                isEnabled=true
                result.onSuccess{version->if(version==null)notice("Application Updates","No newer published release found.") else
                    show(AlertDialog.Builder(this@ApplicationUpdates).setTitle("Version "+version+" available").setNegativeButton("Close",null).setPositiveButton("View releases"){_,_->runCatching{startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/sitylv702/Score-Cinema/releases")))}.onFailure{notice("Application Updates","A browser is unavailable.")}})}
                    .onFailure{notice("Application Updates","Could not check releases. Try again later.")}
            }
        }})
        layout.addView(android.widget.Button(this).apply{text="Choose APK";setOnClickListener{choose()}})
        setContentView(layout)
    }
    override fun onSaveInstanceState(out:Bundle){super.onSaveInstanceState(out);out.putString("pending-update",pendingPermissionFile)}
    override fun onDestroy(){scope.cancel();super.onDestroy()}
    private fun choose(){show(AlertDialog.Builder(this).setTitle("Update Score Cinema").setMessage("Installed version ${installed.versionName}. Choose a newer Score Cinema APK to review.")
                .setNegativeButton("Cancel",null).setPositiveButton("Choose APK"){_,_->
                    val pick=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/vnd.android.package-archive")
                    runCatching{startActivityForResult(pick,81)}.onFailure{notice("Update","A file picker is unavailable on this device.")}
                }) }
    override fun onActivityResult(code:Int,result:Int,data:Intent?){
        super.onActivityResult(code,result,data)
        if(code==82){
            val name=pendingPermissionFile
            pendingPermissionFile=null
            if(name!=null && name==File(name).name){
                val file=File(updateDirectory,name)
                if(file.isFile && (Build.VERSION.SDK_INT<26 || packageManager.canRequestPackageInstalls()))review(file)
                else file.delete()
            }
            return
        }
        val uri=data?.data?:return
        if(code!=81 || result!=RESULT_OK || updateJob?.isActive==true)return
        updateJob=scope.launch{
            val candidate=withContext(Dispatchers.IO){runCatching{
                updateDirectory.mkdirs()
                updateDirectory.listFiles()?.filter{System.currentTimeMillis()-it.lastModified()>86400000L}?.forEach{it.delete()}
                val candidate=File.createTempFile("update-",".apk",updateDirectory)
                try{
                contentResolver.openInputStream(uri)!!.use{input->candidate.outputStream().use{out->
                    val buf=ByteArray(65536);var total=0L
                    while(true){val n=input.read(buf);if(n<0)break;total+=n;require(total<=128L*1024*1024);out.write(buf,0,n)}
                }}
                candidate
                }catch(e:Exception){candidate.delete();throw e}
            }.getOrNull()}
            if(candidate!=null)review(candidate) else notice("Update","Could not open the selected APK.")
        }
    }
    private val updateDirectory get()=File(cacheDir,"home-update")
    internal companion object{
        fun validUpdate(installed:android.content.pm.PackageInfo,pkg:android.content.pm.PackageInfo?):Boolean =
            pkg!=null && pkg.packageName==installed.packageName && !pkg.signatures.isNullOrEmpty() &&
                pkg.signatures?.toSet()==installed.signatures?.toSet() &&
                androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(pkg)>androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(installed)
    }
    private fun review(file:File){scope.launch {
        val pkg=withContext(Dispatchers.IO){packageManager.getPackageArchiveInfo(file.path,PackageManager.GET_SIGNATURES)}
        if(pkg==null || !validUpdate(installed,pkg)){
            file.delete();notice("Update","Choose a newer APK signed for this copy of Score Cinema.");return@launch
        }
        show(AlertDialog.Builder(this@ApplicationUpdates).setTitle("Review update").setMessage("Install Score Cinema ${pkg.versionName}? Android will ask you to confirm.")
            .setNegativeButton("Cancel",null).setPositiveButton("Continue"){_,_->
                runCatching{
                    if(Build.VERSION.SDK_INT>=26 && !packageManager.canRequestPackageInstalls()){
                        pendingPermissionFile=file.name
                        startActivityForResult(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName")),82)
                    }else{
                        val uri=FileProvider.getUriForFile(this@ApplicationUpdates,"$packageName.homeupdates",file)
                        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }
                }.onFailure{notice("Update","The system installer is unavailable.")}
            })
    }}
}
