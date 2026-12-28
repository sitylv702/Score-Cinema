package com.niteowltv.player

internal object SportsCatalog {
    const val ALL = "All Sports"
    const val DAY = "Game Day"
    private fun words(pattern: String) = Regex("(?i)(?<![a-z0-9])(?:$pattern)(?![a-z0-9])")
    internal val categories = linkedMapOf(
        "NFL" to words("nfl|national football league|redzone"),
        "NBA" to words("nba|wnba|national basketball association"),
        "MLB" to words("mlb|major league baseball"),
        "NHL" to words("nhl|stanley cup"),
        "UFC / MMA" to words("ufc|mma|ultimate fighting"),
        "Boxing" to words("boxing(?! day)|boxeo"),
        "Soccer" to words("soccer|premier league|champions league|bundesliga|la liga|uefa|fifa|mls"),
        "College Sports" to words("ncaa[a-z]*|college (?:sports|football|basketball)|espnu|sec network|acc network|big ten|btn"),
        "PPV Events" to words("ppv|pay per view"),
        "Sports Replays" to words("sports? replays?"),
        "24/7 Sports" to words("24/7 sports?|sports? 24/7")
    )
    private val network = words("sports?|sportsnet|espn(?:news|[0-9u]+)?|fs[12]|bein|eurosport[0-9]*|tennis|cricket|golf|racing|motorsport|football|rugby|hockey|baseball|basketball|deportes")
    val labels = listOf(ALL, DAY) + categories.keys
    fun index(channels: List<Station>) = SportsIndex(channels).snapshot()

    // Preserve the historical grouping of the independent Guide and Favorites screens.
    fun legacyGroups(channels: List<Station>): Map<String, List<Station>> {
        val result = labels.associateWithTo(linkedMapOf()) { mutableListOf<Station>() }
        val included = HashSet<String>()
        for (channel in channels) {
            val metadata = listOf(channel.group, channel.name, channel.id, channel.guideName).joinToString(" ")
            val matches = categories.filterValues { it.containsMatchIn(metadata) }.keys
            if (matches.isEmpty() && !network.containsMatchIn(metadata)) continue
            if ("PPV Events" in matches || SportsEvidence.ppvStation(channel)) {
                val evidence=SportsEvidence.base(channel)
                if (evidence.banned || !evidence.known && !evidence.groupOnly) continue
            }
            if (included.add(channel.url)) result.getValue(ALL).add(channel)
            matches.forEach { result.getValue(it).add(channel) }
            if (channel.group.isNotBlank()) result.getOrPut("› " + channel.group) { mutableListOf() }.add(channel)
        }
        return result
    }
}
