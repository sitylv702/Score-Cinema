package com.niteowltv.player

/** The same league identifiers and sport families are used by the Home rail and Game Day. */
internal object ScheduleSports {
    const val ALL = "All Sports"
    private val preferred = listOf("NFL","NBA","NHL","MLB","NCAA Football","NCAA Basketball","WNBA","UFC / MMA","Boxing","Soccer")
    private val boxing = Regex("boxing|boxeo|matchroom|queensberry|top rank|golden boy|pbc|premier boxing", RegexOption.IGNORE_CASE)
    private val mma = setOf("UFC","MMA","PFL","ONE","ONE Championship","RIZIN","Bellator","BKFC","GLORY")
    fun family(league:String) = Scoreboards.sport(league)
    fun matchesGame(league:String, sport:String, exact:String?) =
        (sport == ALL || family(league) == sport) && (exact == null || exact == league)

    fun group(league:String):String = when {
        league == "NCAA Men" || league == "NCAA Women" || league == "NCAA Basketball" -> "NCAA Basketball"
        boxing.containsMatchIn(league) -> "Boxing"
        league in mma -> "UFC / MMA"
        family(league) == "Soccer" -> "Soccer"
        else -> league
    }
    fun priority(league:String):Int {
        val rank = preferred.indexOf(group(league))
        return if (rank < 0) preferred.size else rank
    }
    fun includes(choice:String,league:String):Boolean = when(choice) {
        ALL -> true
        "NCAA","College Sports" -> league.startsWith("NCAA")
        "UFC" -> league == "UFC"
        else -> choice == league || choice == group(league) || choice == family(league)
    }
    fun choices(rows:List<HomeEvent>):List<String> {
        val leagues = (Scoreboards.feeds.keys + rows.map { it.league }).filter(String::isNotBlank)
        return (listOf(ALL) + preferred + listOf("NCAA","UFC","Tennis","Golf","Motorsports") +
            leagues.map(::family).distinct().sorted() + leagues.distinct().sorted()).distinct()
    }
}
