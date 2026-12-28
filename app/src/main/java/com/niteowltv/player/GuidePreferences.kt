package com.niteowltv.player

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec

/** Guide corrections belong to a subscription, never to a channel name shared by providers. */
internal object GuidePreferences {
    const val PRIMARY = "provider"
    data class ExtraSource(val id:String,val name:String,val url:String,val enabled:Boolean=true)
    data class Mapping(val sourceId:String="",val channelId:String="",val offsetMinutes:Int=0,val disabled:Boolean=false)
    data class Config(
        val automatic:Boolean=true,val matchNames:Boolean=true,val fallbackEnabled:Boolean=true,
        val refreshHours:Int=6,val offsetMinutes:Int=0,val extraSources:List<ExtraSource> = GuidePresets.sources,
        val mappings:Map<String,Mapping> = emptyMap(),val revision:Long=0,
        val cacheRevision:Long=revision,val presetVersion:Int=GuidePresets.VERSION
    )
    private data class Cached(val prefs:SharedPreferences,val ciphertext:String?,val value:Config?)
    private val cached=object:LinkedHashMap<String,Cached>(16,.75f,true){
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<String,Cached>?)=size>16
    }
    private fun prefs(ctx:Context)=ctx.applicationContext.getSharedPreferences("guide-sync-v1",Context.MODE_PRIVATE)

    /** Call from an IO worker on first open; subsequent reads reuse the decoded immutable value. */
    @Synchronized fun get(ctx:Context,source:Source):Config {
        val db=prefs(ctx);val key=sourceKey(source);val raw=db.getString(key,null)
        cached[key]?.let{if(it.prefs===db && it.ciphertext==raw)
            return it.value?:throw IllegalStateException("Saved EPG corrections could not be opened")}
        val value=if(raw==null)Config() else {
            // Never overwrite an unreadable correction with defaults, which could map the wrong feed.
            try{
                val bytes=Base64.decode(raw,Base64.NO_WRAP)
                require(bytes.size>28)
                val cipher=Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE,Vault(ctx).key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
                decode(JSONObject(String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8)))
            }catch(e:Exception){
                // Failure is cached too: screen ticks must not repeatedly invoke the Keystore.
                cached[key]=Cached(db,raw,null)
                throw IllegalStateException("Saved EPG corrections could not be opened",e)
            }
        }
        cached[key]=Cached(db,raw,value)
        return value
    }
    /** A user reopening settings can retry a transient Keystore failure, on an IO worker. */
    @Synchronized fun reload(ctx:Context,source:Source):Config {
        cached.remove(sourceKey(source))
        return get(ctx,source)
    }

    /** Publish a new revision only after the encrypted settings have reached persistent storage. */
    @Synchronized fun put(ctx:Context,source:Source,config:Config):Config {
        val before=get(ctx,source)
        // A stale dialog must not silently undo a newer edit from another screen.
        check(config.revision==before.revision){"EPG settings changed. Reopen this screen."}
        val desired=validate(config)
        val revision=Math.addExact(before.revision,1L)
        // Policy changes cancel obsolete work without moving valid schedules to another cache.
        // Every content change gets a unique namespace, including after several policy edits.
        val policyOnly=desired.copy(automatic=before.automatic,refreshHours=before.refreshHours)==before
        val next=desired.copy(revision=revision,cacheRevision=if(policyOnly)before.cacheRevision else revision)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,Vault(ctx).key())
        val encrypted=cipher.iv+cipher.doFinal(encode(next).toString().toByteArray(Charsets.UTF_8))
        val raw=Base64.encodeToString(encrypted,Base64.NO_WRAP)
        val db=prefs(ctx);val key=sourceKey(source)
        val previousRaw=db.getString(key,null)
        if(!db.edit().putString(key,raw).commit()){
            // SharedPreferences changes its in-memory map even when a disk commit fails.
            // Restore that map too, so another surface cannot observe an uncommitted revision.
            val rollback=db.edit()
            if(previousRaw==null)rollback.remove(key) else rollback.putString(key,previousRaw)
            rollback.commit()
            cached[key]=Cached(db,previousRaw,before)
            throw IllegalStateException("EPG corrections could not be saved")
        }
        cached[key]=Cached(db,raw,next)
        return next
    }

    internal fun validUrl(value:String)=value.trim().toHttpUrlOrNull()!=null
    internal fun validate(config:Config):Config {
        require(config.refreshHours in 1..24){"Choose a refresh interval between 1 and 24 hours"}
        require(config.offsetMinutes in -1440..1440){"Use a time correction within 24 hours"}
        require(config.revision>=0)
        require(config.cacheRevision in 0..config.revision)
        require(config.presetVersion==GuidePresets.VERSION){"Unsupported guide preset settings"}
        val ids=config.extraSources.map{it.id}
        require(ids.size==ids.distinct().size)
        val sources=config.extraSources.map{
            require(it.id!=PRIMARY && it.id.matches(Regex("[A-Za-z0-9_-]{1,96}")))
            require(validUrl(it.url)){"Enter a complete http:// or https:// XMLTV URL"}
            it.copy(name=it.name.trim().take(80).ifBlank{"Backup guide"},url=it.url.trim())
        }
        val validSources=ids.toSet()+PRIMARY
        val mappings=config.mappings.mapValues{(station,rule)->
            require(station.isNotBlank() && station.length<=256)
            require(rule.offsetMinutes in -1440..1440){"Use a time correction within 24 hours"}
            require(rule.channelId.length<=512)
            require((rule.sourceId.isBlank() && rule.channelId.isBlank()) || (rule.sourceId in validSources && rule.channelId.isNotBlank()))
            rule.copy(channelId=rule.channelId.trim())
        }
        return config.copy(extraSources=sources.toList(),mappings=mappings.toMap())
    }

    internal fun encode(c:Config):JSONObject {
        val sources=JSONArray();c.extraSources.forEach{sources.put(JSONObject().put("id",it.id).put("name",it.name).put("url",it.url).put("enabled",it.enabled))}
        val mappings=JSONObject();c.mappings.forEach{(station,r)->mappings.put(station,JSONObject().put("source",r.sourceId).put("channel",r.channelId).put("offset",r.offsetMinutes).put("disabled",r.disabled))}
        return JSONObject().put("format",1).put("automatic",c.automatic).put("matchNames",c.matchNames)
            .put("fallbackEnabled",c.fallbackEnabled).put("refreshHours",c.refreshHours).put("offsetMinutes",c.offsetMinutes)
            .put("sources",sources).put("mappings",mappings).put("revision",c.revision)
            .put("cacheRevision",c.cacheRevision).put("presetVersion",c.presetVersion)
    }
    internal fun decode(o:JSONObject):Config {
        require(o.getInt("format")==1)
        val sources=o.optJSONArray("sources")?:JSONArray()
        val mappings=o.optJSONObject("mappings")?:JSONObject()
        val presetVersion=if(o.has("presetVersion"))o.getInt("presetVersion") else 0
        require(presetVersion in 0..GuidePresets.VERSION){"Unsupported guide preset settings"}
        val revision=o.optLong("revision",0)
        val cacheRevision=if(o.has("cacheRevision"))o.getLong("cacheRevision") else revision
        val existing=List(sources.length()){i->sources.getJSONObject(i).let{ExtraSource(it.getString("id"),it.getString("name"),it.getString("url"),it.optBoolean("enabled",true))}}
        return validate(Config(
            automatic=o.optBoolean("automatic",true),matchNames=o.optBoolean("matchNames",true),
            fallbackEnabled=o.optBoolean("fallbackEnabled",true),refreshHours=o.optInt("refreshHours",6),
            offsetMinutes=o.optInt("offsetMinutes",0),
            // Virtual migration only: startup retains the exact revision/cache and writes nothing.
            // An explicit save records the marker so removed or disabled presets stay that way.
            extraSources=if(presetVersion==0)GuidePresets.appendMissing(existing) else existing,
            mappings=mappings.keys().asSequence().associateWith{key->mappings.getJSONObject(key).let{Mapping(it.optString("source"),it.optString("channel"),it.optInt("offset",0),it.optBoolean("disabled",false))}},
            revision=revision,cacheRevision=cacheRevision,presetVersion=GuidePresets.VERSION
        ))
    }
}

/** Small optional US backups; provider listings and user-added source priority remain first. */
internal object GuidePresets {
    const val VERSION=1
    val sources:List<GuidePreferences.ExtraSource> = listOf(
        GuidePreferences.ExtraSource("epgshare-us-main","US Main (EPGShare)",
            "https://epgshare01.online/epgshare01/epg_ripper_US2.xml.gz"),
        GuidePreferences.ExtraSource("epgshare-us-sports","EPGShare US Teams (optional)",
            "https://epgshare01.online/epgshare01/epg_ripper_US_SPORTS1.xml.gz",enabled=false)
    )
    private fun address(value:String)=value.trim().toHttpUrlOrNull()?.toString()?:value.trim()
    fun appendMissing(existing:List<GuidePreferences.ExtraSource>):List<GuidePreferences.ExtraSource>{
        val ids=existing.mapTo(HashSet()){it.id}
        val urls=existing.mapTo(HashSet()){address(it.url)}
        return existing+sources.filter{it.id !in ids && address(it.url) !in urls}
    }
}
