package com.niteowltv.player

/** Bundled approved marks and original vector pictograms for missing provider artwork. */
internal object SportsMarks {
    private val symbols = listOf(
        "bkfc|bare knuckle" to R.drawable.sport_bare_knuckle,
        "ufc" to R.drawable.sports_icon_6,
        "mma|mixed martial arts|bellator|pfl|one championship|one friday fights|one fight night|one fc|rizin" to R.drawable.sport_mma,
        "boxing|boxeo|matchroom|queensberry|top rank|golden boy|pbc|glory|combat calendar" to R.drawable.sports_icon_7,
        "wrestling|wwe|aew|wrestlemania|tna" to R.drawable.sport_wrestling,
        "wnba" to R.drawable.sport_basketball,
        "ncaa[a-z]*|college sports|march madness|espnu" to R.drawable.sports_icon_9,
        "nfl|redzone" to R.drawable.sports_icon_2,
        "nba" to R.drawable.sports_icon_3,
        "mlb" to R.drawable.sports_icon_4,
        "nhl" to R.drawable.sports_icon_5,
        "tennis|atp|wta" to R.drawable.sport_tennis,
        "golf|pga|lpga" to R.drawable.sport_golf,
        "motorsports?|racing|f1|formula (?:one|1)|nascar|indycar|motogp" to R.drawable.sport_racing,
        "soccer|futbol|mls|uefa|fifa|epl|ucl|nwsl|premier league|champions league|europa league|liga|laliga|bundesliga|serie a|ligue 1|international friendlies" to R.drawable.sports_icon_8,
        "football|rugby|ufl|cfl|six nations" to R.drawable.sport_football,
        "basketball|euroleague|fiba" to R.drawable.sport_basketball,
        "baseball|softball" to R.drawable.sport_baseball,
        "hockey" to R.drawable.sport_hockey,
        "volleyball" to R.drawable.sport_volleyball,
        "lacrosse" to R.drawable.sport_lacrosse,
        "cricket|ipl" to R.drawable.sport_cricket,
        "cycling" to R.drawable.sport_cycling,
        "swimming" to R.drawable.sport_swimming,
        "athletics|track and field" to R.drawable.sport_track
    ).map { (pattern, id) -> Regex("(?i)(?<![a-z0-9])(?:$pattern)(?![a-z0-9])") to id }

    private val leagues = android.util.LruCache<String, Int>(256)
    fun forLeague(label: String): Int = leagues.get(label) ?: resolve(label).also { leagues.put(label, it) }
    private fun resolve(label: String) = if (label.equals("ONE",true)) R.drawable.sport_mma
        else symbols.firstOrNull { it.first.containsMatchIn(label) }?.second ?: R.drawable.sports_icon_0

    fun forOptionalStation(station: Station): Int {
        if (station.sportsMark >= 0) return station.sportsMark
        val evidence = SportsEvidence.base(station)
        val result = if (evidence.banned || !evidence.known && !evidence.groupOnly) 0 else {
            val channel = resolve(station.name)
            if (channel != R.drawable.sports_icon_0) channel else forLeague(station.group)
        }
        station.sportsMark = result
        return result
    }

    fun forStation(station: Station) = forOptionalStation(station).takeIf { it != 0 } ?: R.drawable.sports_icon_0
}
