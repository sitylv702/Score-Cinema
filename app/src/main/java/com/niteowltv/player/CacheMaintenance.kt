package com.niteowltv.player

import android.app.AlertDialog
import java.io.File
import kotlinx.coroutines.*

/** Only expired, explicitly recognized cache entries; never subscriptions or current guide. */
internal object CacheMaintenance {
    private fun candidates(root:File,now:Long):List<File> {
        val day=86400000L
        val rules=mapOf("live-guide-v1" to GuideCache.RETENTION,"game-days" to 8*day,"fight-cards" to 35*day,"official-fights" to day,"verified-fight-posters" to 7*day)
        return rules.flatMap{(name,age)->File(root,name).listFiles().orEmpty().filter{it.isFile && !it.name.endsWith(".tmp") && !it.name.endsWith(".bak") && !it.name.endsWith(".new") && now-it.lastModified()>age}}
    }
    private fun size(bytes:Long)=String.format(java.util.Locale.US,"%.2f MB",bytes/1048576.0)
    fun open(host:PlayerActivity)=open(host,host.scope)
    fun open(host:android.app.Activity,scope:CoroutineScope){scope.launch{
        val root=host.cacheDir
        val total=withContext(Dispatchers.IO){root.walkTopDown().filter{it.isFile}.sumOf{it.length()}}
        val eligible=withContext(Dispatchers.IO){candidates(root,System.currentTimeMillis()).sumOf{it.length()}}
        if(host.isFinishing || host.isDestroyed)return@launch
        AlertDialog.Builder(host).setTitle("Clear Cache").setMessage("Total cache: ${size(total)}\nExpired data eligible for removal: ${size(eligible)}\nCurrent guide, subscriptions, settings and local index are retained. In-memory logo cache is also cleared.")
            .setNegativeButton("Cancel",null).setPositiveButton("Clear expired data"){_,_->scope.launch{
                val freed=withContext(Dispatchers.IO){candidates(root,System.currentTimeMillis()).sumOf{f->val n=f.length();if(f.delete())n else 0L}}
                LogoLoader.clearMemoryCache()
                android.widget.Toast.makeText(host,"Removed ${size(freed)} of expired cache; logo cache cleared",0).show()
            }}.show()
    }}
}
