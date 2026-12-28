package com.niteowltv.player

import java.text.Normalizer
import java.util.Locale

internal object GuideOrder {
    val sections=listOf("Local", "National Networks", "Entertainment", "Sports", "News", "Other Channels", "24/7")
    // Providers concatenate labels, use full-width digits, or separate them with decorative punctuation.
    private val marker=Regex("""(?i)(?<![0-9])24\s*(?:[/⁄∕×x\p{Pd}_]\s*)?7(?![0-9])""")
    private val national=Regex("""\b(abc|cbs|nbc|fox|pbs|cw|univision|telemundo|national networks?)\b""")
    private val news=Regex("""\b(news|cnn|msnbc|cnbc|newsy|newsmax)\b""")
    private val sport=Regex("""\b(sports?|espn\w*|fs[12]|nba|nfl|mlb|nhl|ufc|tennis|soccer|racing|boxing)\b""")
    private val entertainment=Regex("""\b(movies?|cinema|entertainment|drama|comedy|music|family|kids|children|cartoons?|amc|tnt|tbs|fx|usa network|bravo|lifetime|disney)\b""")
    private fun text(s:String)=Normalizer.normalize(s,Normalizer.Form.NFKC).lowercase(Locale.US).replace('_',' ')
    private fun genre(s:String)=when{
        news.containsMatchIn(s)->4
        sport.containsMatchIn(s)->3
        national.containsMatchIn(s)->1
        entertainment.containsMatchIn(s)->2
        else->5
    }
    fun nonstop(s:Station,identity:String="")=marker.containsMatchIn(text(s.name+" "+s.group+" "+s.guideName+" "+identity))
    data class Index(val rows:List<Station>,val buckets:List<List<Station>>,val providerRows:Map<String,List<Station>>,val providerSections:Map<Int,List<String>>)
    private class Cached(val all:List<Station>,val near:Set<String>,val names:Map<String,String>,val index:Index)
    @Volatile private var cached:Cached?=null
    internal fun trim(){cached=null;OfficialGuide.trim()}
    fun index(all:List<Station>,near:Set<String>,identities:Map<String,String> = emptyMap()):Index{
        cached?.let{if(it.all===all && it.near==near && it.names==identities)return it.index}
        val buckets=List(7){ArrayList<Station>()}
        val votes=linkedMapOf<String,IntArray>()
        for(s in all){
            val label=text(s.name+" "+s.group+" "+s.guideName+" "+identities[s.key].orEmpty())
            val rank=when{
                marker.containsMatchIn(label)->6
                s.key in near->0
                else->genre(label)
            }
            buckets[rank].add(s)
            votes.getOrPut(s.group){IntArray(7)}[rank]++
        }
        val ranks=votes.mapValues{(name,counts)->
            val label=text(name)
            when{
                marker.containsMatchIn(label) || counts.take(6).sum()==0->6
                counts[0]>0 && (label.contains("local") || counts[0]==counts.sum())->0
                genre(label)!=5->genre(label)
                else->(0..5).maxBy{counts[it]}
            }
        }
        val providers=ranks.keys.sortedWith(compareBy({ranks[it]},{it.lowercase(Locale.US)},{it})).map{"› "+it}
        val rows=buckets.flatten()
        return Index(rows,buckets,rows.groupBy{it.group},providers.groupBy{ranks.getValue(it.removePrefix("› "))}).also{
            cached=Cached(all,near,identities,it)
        }
    }
    fun arrange(all:List<Station>,near:Set<String>)=index(all,near).rows
}
