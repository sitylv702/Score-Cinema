package com.niteowltv.player

import android.app.AlertDialog
import android.content.Context
import android.text.InputFilter
import android.widget.EditText
import kotlinx.coroutines.*
import java.util.Locale

internal object LocalMarket {
    data class Region(val market:String,val zone:String)
    private data class Directory(val zips:Map<String,Region>,val calls:Map<String,String>,val cities:Map<String,String>)
    @Volatile private var loaded:Directory?=null
    private val words=Regex("[A-Z0-9]+")
    private val affiliate=Regex("\\b(ABC|NBC|CBS|FOX|PBS|CW|TELEMUNDO|UNIVISION|LOCAL[S]?)\\b")
    private fun tokens(s:String)=words.findAll(s.uppercase(Locale.US)).map{it.value}.toList()
    private fun directory(ctx:Context):Directory=loaded?:synchronized(this){
        loaded?:run {
            val zips=HashMap<String,Region>()
            ctx.assets.open("market_zips.tsv").bufferedReader().useLines{lines->lines.forEach{val p=it.split('\t');zips[p[0]]=Region(p[1],p[2])}}
            val calls=ctx.assets.open("market_calls.tsv").bufferedReader().useLines{lines->lines.associate{it.substringBefore('\t') to it.substringAfter('\t')}}
            val pairs=zips.values.map{it.market}.distinct().flatMap{market->market.substringBefore(',').split(" - ").map{tokens(it).joinToString(" ") to market}}
            Directory(zips,calls,pairs.groupBy{it.first}.mapNotNull{(city,hits)->hits.map{it.second}.distinct().singleOrNull()?.let{city to it}}.toMap()).also{loaded=it}
        }
    }
    fun callsigns(ctx:Context):Set<String> = directory(ctx).calls.keys
    fun lookup(ctx:Context,zip:String)=directory(ctx).zips[zip]
    private fun fingerprint(all:List<Station>,epg:Map<String,String>):String {
        val digest=LocalIndexDigest()
        all.forEach{digest.add(it.key);digest.add(it.name);digest.add(it.group);digest.add(it.id);digest.add(it.guideName);digest.add(epg[it.key].orEmpty())}
        return digest.finish()
    }
    private fun saved(ctx:Context,key:String,all:List<Station>):List<Pair<String,Station>>?=runCatching {
        val file=java.io.File(ctx.filesDir,"local-index-v1/$key")
        java.io.DataInputStream(android.util.AtomicFile(file).openRead().buffered()).use{input->
            List(input.readInt().also{require(it in 0..all.size)}){input.readUTF() to all[input.readInt()]}
        }
    }.getOrNull()
    private fun persist(ctx:Context,key:String,all:List<Station>,rows:List<Pair<String,Station>>){runCatching{
        val folder=java.io.File(ctx.filesDir,"local-index-v1").apply{mkdirs()}
        val file=android.util.AtomicFile(java.io.File(folder,key));val positions=java.util.IdentityHashMap<Station,Int>();all.forEachIndexed{i,s->positions[s]=i}
        val raw=file.startWrite()
        try{val out=java.io.DataOutputStream(raw);out.writeInt(rows.size);rows.forEach{(market,station)->out.writeUTF(market);out.writeInt(positions.getValue(station))};out.flush();file.finishWrite(raw)}catch(e:Exception){file.failWrite(raw);throw e}
        folder.listFiles()?.filter{it.isFile && it.name.length==64}?.sortedByDescending{it.lastModified()}?.drop(8)?.forEach{it.delete()}
    }}
    private var previous:List<Station>?=null
    private var previousNames:Map<String,String>?=null
    private var entries=emptyList<LocalDirectory.Entry>()
    private var lastMarket:String?=null
    private var ordered=emptyList<Station>()
    private var ranked=emptyList<Pair<String,Station>>()
    @Synchronized fun channels(ctx:Context,all:List<Station>,preferred:String,epg:Map<String,String> = emptyMap()):List<Station>{
        if(previous!==all || epg!=previousNames){
            val key=fingerprint(all,epg)
            ranked=saved(ctx,key,all)?:run {
            val d=directory(ctx)
            all.mapNotNull{s->
                val text=listOf(s.name,s.id,s.guideName,s.group,epg[s.key].orEmpty()).joinToString(" ").uppercase(Locale.US)
                val terms=tokens(text)
                val call=terms.firstNotNullOfOrNull{d.calls[it]?:d.calls[it.removeSuffix("DT").removeSuffix("TV")]}
                val local=affiliate.containsMatchIn(text)
                val city=if(call==null && local) terms.indices.firstNotNullOfOrNull{i->
                    (minOf(4,terms.size-i) downTo 1).firstNotNullOfOrNull{n->d.cities[terms.subList(i,i+n).joinToString(" ")]}
                } else null
                val market=call?:city
                if(market!=null || local && (text.contains("LOCAL") || city!=null)) (market?:"\uffff") to s else null
            }.sortedWith(compareBy({it.first},{it.second.name.uppercase(Locale.US)})).also{persist(ctx,key,all,it)}
            }
            entries=ranked.map{(m,s)->LocalDirectory.Entry(m,s.key,s.name,s.number,GuideOrder.nonstop(s,epg[s.key].orEmpty()))}
            previous=all;previousNames=epg;lastMarket=null
        }
        if(lastMarket==preferred)return ordered
        val (near,other)=ranked.partition{it.first==preferred}
        ordered=(near+other).map{it.second};lastMarket=preferred
        return ordered
    }
    @Synchronized fun directoryRows(ctx:Context,all:List<Station>,preferred:String,epg:Map<String,String>):List<LocalDirectory.Entry>{
        channels(ctx,all,preferred,epg)
        return entries
    }
    fun edit(host:PlayerActivity){
        val input=EditText(host).apply{inputType=2;filters=arrayOf(InputFilter.LengthFilter(5));hint="Five-digit US ZIP code";setText(host.pref.getString("market-zip",""))}
        val dialog=AlertDialog.Builder(host).setTitle("Local TV Market").setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",null).show()
        dialog.getButton(-1).setOnClickListener{
            val zip=input.text.toString()
            if(!zip.matches(Regex("[0-9]{5}"))){input.error="Enter five digits";return@setOnClickListener}
            host.scope.launch{
                val region=withContext(Dispatchers.IO){lookup(host,zip)}
                if(input.text.toString()!=zip || !dialog.isShowing)return@launch
                if(region==null){input.error="TV market unavailable for this ZIP code";return@launch}
                host.pref.edit().putString("market-zip",zip).putString("market-name",region.market).putString("market-zone",region.zone).apply()
                dialog.dismiss();host.settings();host.message(region.market)
            }
        }
    }
}
