package com.niteowltv.player

import android.content.SharedPreferences
import okio.ByteString.Companion.encodeUtf8
import java.util.Locale

/** Maps playlist addresses to a channel identity independent of the current playback URL. */
internal class FavoriteIndex(stations:List<Station>) {
    private fun norm(s:String)=s.trim().lowercase(Locale.ROOT)
    private fun variant(s:Station)=norm(s.name)+"\u0000"+norm(s.group)
    val byKey=stations.associateBy{it.key}
    fun identity(channel:Station):String {
        val s=byKey[channel.key]?:channel
        s.favoriteIdentity?.let{return it}
        val base=when{
            s.streamId.isNotBlank()->"stream:"+s.streamId
            s.id.isNotBlank()->"epg:"+norm(s.id)+"\u0000"+norm(s.name)
            else->"name:"+variant(s)
        }
        return base.encodeUtf8().sha256().hex().also{s.favoriteIdentity=it}
    }
    val byId=stations.associateBy(::identity)
}

internal class FavoriteLibrary(private val prefs:SharedPreferences,private val key:String,private val index:FavoriteIndex){
    private fun order()=prefs.getString(key,"").orEmpty().split(',').filter(String::isNotBlank).distinct().toMutableList()
    fun migrate(){
        val legacy=prefs.getStringSet("favorites",emptySet()).orEmpty()
        val matches=legacy.filter(index.byKey::containsKey)
        if(matches.isEmpty())return
        val ids=(order()+matches.map{index.identity(index.byKey.getValue(it))}).distinct()
        prefs.edit().putString(key,ids.joinToString(",")).putStringSet("favorites",legacy-matches.toSet()).apply()
    }
    private var savedOrder:String?=null
    private var resolved=emptyList<Station>()
    private var keys=emptySet<String>()
    fun channels():List<Station>{
        val current=prefs.getString(key,"").orEmpty()
        if(savedOrder!=current){
            resolved=current.split(',').asSequence().filter(String::isNotBlank).distinct().mapNotNull(index.byId::get).toList()
            keys=resolved.mapTo(linkedSetOf()){it.key}
            savedOrder=current
        }
        return resolved
    }
    fun channelKeys():Set<String>{channels();return keys}
    // Older installations have only the saved order. Keep that order as the initial chronology.
    fun additionOrder():List<Station>{
        val ids=order()
        val chronology=chronology(ids)
        return chronology.mapNotNull(index.byId::get)
    }
    private fun chronology(ids:List<String>):List<String>{
        val saved=prefs.getString("$key-added",null)
        if(saved==null)return ids
        val valid=ids.toHashSet()
        val kept=saved.split(',').filter{it in valid}.distinct()
        return kept+(ids-kept.toSet())
    }
    fun toggle(s:Station){
        val ids=order();val id=index.identity(s)
        val added=chronology(ids).toMutableList()
        if(ids.remove(id))added.remove(id) else {ids.add(id);added.add(id)}
        prefs.edit().putString(key,ids.joinToString(",")).putString("$key-added",added.joinToString(",")).apply()
    }
    fun move(s:Station,other:Station){
        val ids=order();val a=ids.indexOf(index.identity(s));val b=ids.indexOf(index.identity(other))
        if(a<0 || b<0 || a==b)return
        val editor=prefs.edit()
        if(prefs.getString("$key-added",null)==null)editor.putString("$key-added",ids.joinToString(","))
        ids.add(b,ids.removeAt(a))
        editor.putString(key,ids.joinToString(",")).apply()
    }
}


// The library returns the same immutable list until the saved order or lineup changes.
internal class FavoriteCategories {
    private val filters = listOf(
        "Movies Favorites" to Regex("movie|cinema|film", RegexOption.IGNORE_CASE),
        "News Favorites" to Regex("news", RegexOption.IGNORE_CASE),
        "Kids Favorites" to Regex("kids|children|cartoon", RegexOption.IGNORE_CASE)
    )
    private var saved: List<Station>? = null
    private var order = 0
    private var customGroups = emptyList<Set<String>>()
    private var groups: Map<String, List<Station>> = emptyMap()

    fun resolve(stations: List<Station>, sort: Int, custom: List<Set<String>>): Map<String, List<Station>> {
        if (saved === stations && sort == order && custom == customGroups) return groups
        if (saved !== stations || sort != order) {
            val all = when (sort) {
                1 -> stations.sortedBy { it.name.lowercase(Locale.ROOT) }
                2 -> stations.sortedBy { it.number.toLongOrNull() ?: Long.MAX_VALUE }
                else -> stations
            }
            val sports = SportsCatalog.legacyGroups(all)[SportsCatalog.ALL].orEmpty().toHashSet()
            val categories = linkedMapOf("All Favorites" to all, "Live TV Favorites" to all,
                "Sports Favorites" to all.filter { it in sports })
            for ((name, match) in filters) categories[name] = all.filter { match.containsMatchIn(it.group) }
            saved = stations
            order = sort
            groups = categories
        }
        // SharedPreferences replaces these read-only sets on edit. Older snapshots stay intact.
        customGroups = custom
        val keys = custom.flatMapTo(hashSetOf()) { it }
        val customRows = if (keys.isEmpty()) emptyList() else groups.getValue("All Favorites").filter { it.key in keys }
        groups = groups + ("Custom" to customRows)
        return groups
    }
}
