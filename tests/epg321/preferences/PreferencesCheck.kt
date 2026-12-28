package com.niteowltv.player

import android.content.Context
import org.json.JSONObject
import java.security.MessageDigest
import javax.crypto.KeyGenerator

data class Source(val url:String,val user:String="",val pass:String="")
fun sourceKey(source:Source)=MessageDigest.getInstance("SHA-256").digest((source.url+'\u0000'+source.user).toByteArray()).joinToString(""){"%02x".format(it)}
class Vault(ctx:Context){
    fun key()=sharedKey
    companion object{val sharedKey=KeyGenerator.getInstance("AES").apply{init(256)}.generateKey()}
}

fun main(){
    var checks=0
    fun verify(name:String,body:()->Unit){body();checks++;println("PASS $name")}
    fun rejects(body:()->Unit){check(runCatching(body).isFailure)}
    val ctx=Context();val a=Source("https://provider.test","account-a","password-a")
    val b=Source("https://provider.test","account-b","password-b")
    val item=GuidePreferences.ExtraSource("backup-us","US backup","https://guide.test/xmltv?token=fixture-only")
    val rule=GuidePreferences.Mapping("backup-us","HBO.West.US",-60)
    val chosen=GuidePreferences.Config(extraSources=listOf(item),mappings=mapOf("channel-hash" to rule),offsetMinutes=30)
    verify("first run uses defaults without creating a stored credential"){
        check(GuidePreferences.get(ctx,a)==GuidePreferences.Config());check(ctx.db.values.isEmpty())
    }
    var saved=GuidePreferences.put(ctx,a,chosen)
    verify("encrypted settings survive a real AES-GCM decrypt and JSON round trip"){
        val otherContext=Context().also{it.db.values.putAll(ctx.db.values)}
        check(GuidePreferences.get(otherContext,a)==saved)
        check(saved.mappings["channel-hash"]==rule && saved.revision==1L)
    }
    verify("source URL and XMLTV IDs are absent from stored plaintext"){
        val raw=ctx.db.values.getValue(sourceKey(a))
        check(!raw.contains("guide.test") && !raw.contains("fixture-only") && !raw.contains("HBO.West"))
        check(!String(java.util.Base64.getDecoder().decode(raw),Charsets.ISO_8859_1).contains(item.url))
    }
    verify("same server with another account has independent guide assignments"){
        check(GuidePreferences.get(ctx,b)==GuidePreferences.Config())
        val bSaved=GuidePreferences.put(ctx,b,GuidePreferences.Config(offsetMinutes=-180))
        check(bSaved.offsetMinutes==-180);check(GuidePreferences.get(ctx,a)==saved)
    }
    verify("password rotation keeps the original account guide corrections"){
        check(GuidePreferences.get(ctx,a.copy(pass="changed"))==saved)
    }
    verify("revision advances only for successful edits"){
        saved=GuidePreferences.put(ctx,a,saved.copy(automatic=false));check(saved.revision==2L)
    }
    verify("stale settings dialog cannot overwrite newer corrections"){
        val before=ctx.db.values.toMap()
        rejects{GuidePreferences.put(ctx,a,chosen)}
        check(ctx.db.values==before && GuidePreferences.get(ctx,a)==saved)
    }
    verify("storage failure retains the last working configuration and revision"){
        ctx.db.failNextCommit=true;val before=ctx.db.values.toMap()
        rejects{GuidePreferences.put(ctx,a,saved.copy(offsetMinutes=90))}
        check(ctx.db.values==before && GuidePreferences.get(ctx,a)==saved)
    }
    verify("tampered stored corrections fail closed without replacing them"){
        val tampered=Context().also{it.db.values.putAll(ctx.db.values)}
        val bytes=java.util.Base64.getDecoder().decode(tampered.db.values.getValue(sourceKey(a)))
        bytes[bytes.lastIndex]=(bytes.last().toInt() xor 1).toByte()
        tampered.db.values[sourceKey(a)]=java.util.Base64.getEncoder().encodeToString(bytes)
        val before=tampered.db.values.toMap()
        rejects{GuidePreferences.get(tampered,a)}
        rejects{GuidePreferences.put(tampered,a,GuidePreferences.Config())}
        check(tampered.db.values==before)
    }
    verify("invalid guide addresses, duplicate source identities and orphan rules are rejected"){
        rejects{GuidePreferences.validate(chosen.copy(extraSources=listOf(item.copy(url="file:///private"))))}
        rejects{GuidePreferences.validate(chosen.copy(extraSources=listOf(item,item)))}
        rejects{GuidePreferences.validate(chosen.copy(mappings=mapOf("channel-hash" to rule.copy(sourceId="missing-source"))))}
        rejects{GuidePreferences.validate(chosen.copy(mappings=mapOf("channel-hash" to rule.copy(channelId=" "))))}
    }
    verify("correction limits prevent invalid times and invalid schedules"){
        rejects{GuidePreferences.validate(chosen.copy(offsetMinutes=1441))}
        rejects{GuidePreferences.validate(chosen.copy(refreshHours=0))}
        rejects{GuidePreferences.validate(chosen.copy(mappings=mapOf("channel-hash" to rule.copy(offsetMinutes=-1441))))}
    }
    verify("explicit feed IDs preserve their case, dots and region qualifiers"){
        check(GuidePreferences.decode(GuidePreferences.encode(chosen)).mappings["channel-hash"]?.channelId=="HBO.West.US")
        rejects{GuidePreferences.decode(JSONObject().put("format",2))}
    }
    println("$checks EPG settings regression checks passed.")
}
