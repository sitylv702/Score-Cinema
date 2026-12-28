package com.niteowltv.player

import android.content.SharedPreferences

internal enum class DirectorType(val title:String) {
    ZONE("Red Zone alerts"), LIVE_SCORE("Live score updates"), EXTRA("Overtime"),
    CLOSE("Close games"), START("Event starts"), OPPORTUNITY("Major scoring opportunities")
}
internal enum class ScoreMode(val label:String){
    FOLLOWED("Followed Teams Only"), ALL("All Selected Sports"), OFF("Off"), LEAGUES("Favorite Leagues Only")
}

/** These identifiers are separate from schedule, channel, favorites and ranking filters. */
internal class DirectorPreferences(private val prefs:SharedPreferences){
    companion object {
        const val SPORTS="director-disabled-sports-v1"
        const val TYPES="director-disabled-types-v1"
        const val MODE="director-score-mode-v1"
        fun relevant(key:String?)=key==null || key==NetworkPolicy.disabled || key==NetworkPolicy.subscriptions || key in setOf(SPORTS,TYPES,"director-on","director-teams",MODE)
        private val combat=Regex("""(?i)\b(ufc|mma|pfl|bkfc|bellator|rizin|one championship|glory)\b""")
        private val wrestling=Regex("""(?i)\b(wrestling|wwe|aew|njpw|tna|nxt|roh)\b""")
        private val boxing=Regex("""(?i)\b(boxing|boxeo|top rank|matchroom|pbc|golden boy|queensberry|wbc|wba)\b""")
        private val fixed=listOf("NFL","NBA","WNBA","MLB","NHL","College Football","Men’s College Basketball",
            "Women’s College Basketball","UFC / MMA","Boxing","Soccer","Tennis","Motorsports","Wrestling")
        private val extra=mapOf("NCAA Hockey" to "College Hockey","NCAA Baseball" to "College Baseball",
            "NCAA Softball" to "College Softball","NCAA Volleyball" to "College Volleyball","NCAA Lacrosse" to "College Lacrosse")
        fun sport(league:String):String = when(league){
            "NCAA Football","College Football"->"College Football"
            "NCAA Men","NCAA Men's Basketball","Men's College Basketball","Men’s College Basketball"->"Men’s College Basketball"
            "NCAA Women","NCAA Women's Basketball","Women's College Basketball","Women’s College Basketball"->"Women’s College Basketball"
            in fixed->league
            in extra.values->league
            else->when{
                wrestling.containsMatchIn(league)->"Wrestling"
                boxing.containsMatchIn(league)->"Boxing"
                combat.containsMatchIn(league) || league=="ONE"->"UFC / MMA"
                ScheduleSports.family(league) in listOf("Soccer","Tennis","Motorsports","Golf")->ScheduleSports.family(league)
                league in Scoreboards.feeds->extra[league]?:league
                else->"Other sports"
            }
        }
        fun fight(f:Fight):String {
            val category=sport(f.promotion)
            return if(category=="Other sports")sport(f.title) else category
        }
        val choices by lazy{(fixed+Scoreboards.feeds.keys.map(::sport)+"Other sports").distinct()}
        val types=DirectorType.values().map{it.name}
    }
    var favoriteLeagues=emptySet<String>()
    private var sports=emptySet<String>()
    private var disabled=emptySet<String>()
    var scoreMode=ScoreMode.FOLLOWED
        private set
    fun choose(mode:ScoreMode){
        prefs.edit().putString(MODE,mode.name).apply()
        refresh()
    }
    init{refresh()}
    fun refresh(){
        scoreMode=ScoreMode.values().firstOrNull{it.name==prefs.getString(MODE,null)}?:ScoreMode.FOLLOWED
        sports=prefs.getStringSet(SPORTS,emptySet()).orEmpty().toSet()
        disabled=prefs.getStringSet(TYPES,emptySet()).orEmpty().toSet()
    }
    fun set(key:String,blocked:Set<String>){
        require(key==SPORTS || key==TYPES)
        prefs.edit().putStringSet(key,blocked.toSet()).apply()
        refresh()
    }
    fun sportOn(league:String)=sport(league) !in sports && NetworkPolicy.league(prefs,league)
    fun typeOn(t:DirectorType)=t.name !in disabled
    fun allows(league:String,t:DirectorType)=typeOn(t) && sportOn(league)
    fun topOn()=DirectorType.values().any{it!=DirectorType.LIVE_SCORE && typeOn(it)}
    fun scoreOn()=typeOn(DirectorType.LIVE_SCORE) && scoreMode!=ScoreMode.OFF
    fun gameOn()=(scoreOn() || topOn()) && choices.any{it !in sports}
    fun scores(g:Match,favorites:Set<String>)=scoreOn() && sportOn(g.league) &&
        NetworkPolicy.permits(prefs,g) && (scoreMode==ScoreMode.ALL || if(scoreMode==ScoreMode.LEAGUES)g.league in favoriteLeagues else DirectorRules.follows(g,favorites))
    fun reason(p:DirectorPick,previous:Match?,now:Long):DirectorType?{
        val g=p.game
        if(!NetworkPolicy.permits(prefs,g) || !sportOn(g.league) || !GuardianPro.live(g,now))return null
        if(typeOn(DirectorType.ZONE) && DirectorPopup.zoneKey(g)!=null)return DirectorType.ZONE
        if(p.extra && typeOn(DirectorType.EXTRA))return DirectorType.EXTRA
        if(typeOn(DirectorType.OPPORTUNITY) && !g.context?.opportunity.isNullOrBlank())return DirectorType.OPPORTUNITY
        if(typeOn(DirectorType.START) && previous?.state=="pre" && previous.id==g.id && previous.verifiedAt<g.verifiedAt &&
            GuardianPro.fresh(previous.verifiedAt,now) && ScoreVerification.same(previous,g))return DirectorType.START
        return DirectorType.CLOSE.takeIf{p.lateClose && typeOn(it)}
    }
}
