package com.niteowltv.player

import android.util.AtomicFile
import java.io.File
import java.time.Instant
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/** Keeps the publisher entry paired with the event time the verifier actually established. */
internal class VerifiedHighlightFeed(dir:File,private val source:VideoSource) {
    private val file=AtomicFile(File(dir,source.key+".verified"))
    private val fields=listOf("yt:channelId","title","published","yt:recorded","media:description")
    private fun Element.field(key:String)=getElementsByTag(key).firstOrNull()?.wholeText().orEmpty()
    private fun entries(doc:Document)=doc.getElementsByTag("entry").associateBy{it.field("yt:videoId")}
    private fun feed()=Jsoup.parse("<feed><yt:channelId>${source.channel}</yt:channelId></feed>","",Parser.xmlParser()).apply{
        source.playlist?.let{getElementsByTag("feed").first()!!.appendElement("yt:playlistId").text(it)}
        outputSettings().prettyPrint(false)
    }
    private fun stored():Document? = try {
        file.openRead().bufferedReader().use{Jsoup.parse(it.readText(),"",Parser.xmlParser())}
    }catch(_:java.io.FileNotFoundException){null}

    private fun replay(doc:Document,now:Long,games:List<Match> = emptyList()):List<Highlight> {
        val proof=doc.clone()
        for(entry in proof.getElementsByTag("entry")){
            val time=entry.attr("niteowl-event-time").toLongOrNull()
            if(time==null || !HighlightFreshness.eligible(time,now)){entry.remove();continue}
            entry.getElementsByTag("yt:recorded").remove()
            entry.appendElement("yt:recorded").text(Instant.ofEpochMilli(time).toString())
        }
        val clips=HighlightCatalog.parse(proof,source,now,games)
        val old=entries(doc)
        return clips.map{h->
            val entry=old[h.id]
            if(entry==null)h else {
                val game=h.game?:entry.takeIf{it.hasAttr("niteowl-match")}?.let{HighlightGame(it.attr("niteowl-match"),it.attr("niteowl-league"),it.attr("niteowl-first"),it.attr("niteowl-second"))}
                h.copy(game=game,periodStart=entry.attr("niteowl-from").toLongOrNull()?:h.eventAt,
                    dateBasis=entry.attr("niteowl-proof").ifBlank{if(game!=null)"schedule" else h.dateBasis},
                    identifiedLeague=entry.attr("niteowl-sport").ifBlank{null},
                    participants=entry.attr("niteowl-teams").split("|").filter{it.isNotBlank()})
            }
        }.filter{it.league!="Broadcasters"}
    }
    fun cached(now:Long):List<Highlight>?=stored()?.let{replay(it,now)}

    fun update(doc:Document,verified:List<Highlight>,now:Long,delayed:Boolean,games:List<Match>):List<Highlight>{
        val current=entries(doc)
        val dates=verified.associate{it.id to it.eventAt}
        val next=feed()
        val root=next.getElementsByTag("feed").first()!!
        for(clip in verified){
            current[clip.id]?.clone()?.let{entry->
                entry.attr("niteowl-event-time",clip.eventAt.toString()).attr("niteowl-from",clip.periodStart.toString()).attr("niteowl-proof",clip.dateBasis)
                clip.identifiedLeague?.let{entry.attr("niteowl-sport",it)}
                if(clip.participants.isNotEmpty())entry.attr("niteowl-teams",clip.participants.joinToString("|"))
                clip.game?.let{g->entry.attr("niteowl-match",g.id).attr("niteowl-league",g.league).attr("niteowl-first",g.first).attr("niteowl-second",g.second)}
                root.appendChild(entry)
            }
        }
        val retained=ArrayList(verified.distinctBy{it.id})
        val previous=stored()
        if(previous!=null){
            val prior=entries(previous)
            // Revalidate only entries that the new pass did not already verify.
            val unresolved=previous.clone()
            unresolved.getElementsByTag("entry").filter{it.field("yt:videoId") in dates}.forEach{it.remove()}
            for(clip in replay(unresolved,now,games)){
                val old=prior.getValue(clip.id)
                val fresh=current[clip.id]
                // Feeds rotate. For a clip still in the feed, a changed title, date or
                // description must pass verification again before it can be shown.
                if(fresh==null || delayed && fields.all{fresh.field(it)==old.field(it)}){
                    root.appendChild(old.clone());retained.add(clip)
                }
            }
        }
        val xml=next.outerHtml()
        if(previous?.apply{outputSettings().prettyPrint(false)}?.outerHtml()!=xml){
            val out=file.startWrite()
            try{out.write(xml.toByteArray());file.finishWrite(out)}
            catch(e:Exception){file.failWrite(out);throw e}
        }
        return retained
    }
}
