package com.niteowltv.nexus

/** Provider format evidence is required before sharing identity with the series
 * detail, episode, and watch-intelligence paths. No requests or model lifecycle. */
internal object FactualIdentity {
    fun accepts(crime: Boolean, genres: Set<Int>, format: String): Boolean {
        if (format.lowercase() in setOf("scripted", "animation", "video", "talk show")) return false
        if (genres.any { it in setOf(16, 18, 10765) }) return false
        return if (crime) 80 in genres && (99 in genres || 10764 in genres)
        else 10764 in genres
    }

    fun query(crime: Boolean, reality: Boolean, mode: String, english: Boolean,
              year: Int, today: String, page: Int, network: Int): String {
        require(page in 1..500 && (year==0 || year in 1900..2200) && network>=0)
        val genre = if (!crime) "10764" else if (reality) "80,10764" else "80,99"
        val sort = when(mode) {
            "Top Rated" -> "vote_average.desc&vote_count.gte=5"
            "New Shows" -> "first_air_date.desc&first_air_date.lte=$today"
            "Coming Soon" -> "first_air_date.asc&first_air_date.gte=$today"
            "A–Z" -> "name.asc"
            else -> "popularity.desc"
        }
        return buildString {
            append("discover/tv?with_genres=$genre&include_adult=false&sort_by=$sort&page=$page")
            if (english) append("&with_original_language=en")
            if (year!=0) append("&first_air_date_year=$year")
            if (network!=0) append("&with_networks=$network")
        }
    }
}
