package com.niteowltv.ondemand

import java.util.Locale

/** Both inputs must already belong to a series linked by a provider ID. */
data class EpisodeIdentity(val title:String,val date:String,val season:Int?,val number:Int?,val absolute:Int?=null,val ids:Set<String> = emptySet()){
    private val normalized=normalize(title)
    private val distinctive=normalized.isNotEmpty()&&!generic.matches(normalized)&&normalized!=normalize(date)
    private val qualifier=parts.findAll(normalized).map{it.value}.toSet()
    fun score(other:EpisodeIdentity,uniqueDay:Boolean):Int {
        if(date.isNotEmpty()&&other.date.isNotEmpty()&&date!=other.date)return 0
        if(ids.any{ours->other.ids.any{theirs->ours.substringBefore(':')==theirs.substringBefore(':')&&ours!=theirs}})return 0
        if(qualifier!=other.qualifier&&(qualifier.isNotEmpty()||other.qualifier.isNotEmpty()))return 0
        if(ids.intersect(other.ids).isNotEmpty())return 100
        if(distinctive&&other.distinctive&&normalized!=other.normalized)return 0
        val named=distinctive&&other.distinctive&&normalized==other.normalized
        val dated=date.isNotEmpty()&&date==other.date
        val numbered=season!=null&&season==other.season&&number!=null&&number>=0&&number==other.number
        val sequential=absolute!=null&&absolute>0&&absolute==other.absolute
        return when{
            dated&&named->90
            dated&&numbered->80
            dated&&sequential->75
            dated&&uniqueDay->65
            named&&(numbered||sequential)->60
            else->0
        }
    }
    fun <T> select(candidates:List<T>,identity:(T)->EpisodeIdentity,uniqueRequestedDay:Boolean):T?{
        val refs=candidates.map(identity)
        val uniqueDay=uniqueRequestedDay&&date.isNotEmpty()&&refs.count{it.date==date}==1
        val scores=refs.map{score(it,uniqueDay)};val best=scores.maxOrNull()?:return null
        if(best==0||scores.count{it==best}!=1)return null
        return candidates[scores.indexOf(best)]
    }
    companion object{
        fun normalize(v:String)=java.text.Normalizer.normalize(v,java.text.Normalizer.Form.NFKD).lowercase(Locale.US).replace(Regex("\\p{M}+"),"").replace(Regex("[^\\p{L}\\p{N}]+")," ").trim()
        private val generic=Regex("(episode|show|season|s|ep|e|tba|tbd|untitled|special|[0-9]| )+")
        private val parts=Regex("\\b(?:part|pt|reunion|finale|premiere|special|recap)(?: (?:[0-9]+|one|two|three|four|i{1,3}|iv))?\\b")
    }
}
