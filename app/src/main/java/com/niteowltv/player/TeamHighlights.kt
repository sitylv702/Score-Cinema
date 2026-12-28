package com.niteowltv.player

/** Applies only to a team page. The general Sports Highlights filters remain independent. */
internal class TeamHighlights(val competition:String,val name:String,val code:String){
    val league=HighlightCoverage.family(competition)
    private val full=GameBroadcasts.normal(name)
    private val names=buildSet {
        add(full)
        // Derive unique nicknames from the existing league directory, never a shared city or suffix.
        val clubs=HighlightCoverage.teams[league].orEmpty().map(GameBroadcasts::normal)
        if(full in clubs){
            val words=full.trim().split(" ")
            for(i in words.lastIndex downTo 1){
                val suffix=" "+words.drop(i).joinToString(" ")+" "
                if(suffix.trim().length>=3 && clubs.count{it.endsWith(suffix)}==1){
                    add(suffix)
                    break
                }
            }
        }
        if(league=="NFL" && full==" new england patriots ")add(" pats ")
    }
    private val abbreviation=GameBroadcasts.normal(code).takeIf{
        code.length in 2..5 && code.all{c->c.isLetterOrDigit()}
    }
    private fun participant(text:String):Boolean{
        val label=GameBroadcasts.normal(text)
        return label in names || label==abbreviation
    }
    fun matches(clip:Highlight):Boolean{
        if(clip.league!=league || full.isBlank())return false
        // A known game outranks a publisher, description or nickname in the title.
        clip.game?.let{game->
            if(league=="NCAA" && '/' in game.id && game.id.substringBefore('/')!=competition)return false
            return participant(game.first) || participant(game.second)
        }
        if(clip.participants.isNotEmpty())
            return clip.participants.size<=2 && clip.participants.any(::participant)
        val matchup=clip.matchup
        val title=GameBroadcasts.normal(matchup?:clip.title)
        if(names.any{title.contains(it)})return true
        if(matchup!=null)return matchup.split(duel).any(::participant)
        // A team publisher can identify an individual play without a matchup in its title.
        return clip.source.team?.let{GameBroadcasts.normal(it)==full}==true
    }
    private companion object {
        val duel=Regex("""(?i)\s+(?:vs\.?|v\.?|versus|at|@)\s+""")
    }
}
