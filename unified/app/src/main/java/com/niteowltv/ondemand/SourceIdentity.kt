package com.niteowltv.ondemand

import java.util.Locale

/** Source matching is global. Region is never a playback eligibility filter. */
internal object SourceIdentity {
    private val imdb = Regex("tt[0-9]{5,12}")
    private val coordinate = Regex("(?i)(?<![a-z0-9])(?:S[0-9]{1,4}[ ._-]*E[0-9]{1,4}|(?:19|20)[0-9]{2}[.-][0-9]{2}[.-][0-9]{2})(?![0-9])")
    // Region suffixes identify localized editions; they aren't country restrictions.
    private val editionTags by lazy {
        buildSet {
            for (country in Locale.getISOCountries()) {
                add(country.lowercase(Locale.ROOT))
                add(EpisodeIdentity.normalize(Locale.Builder().setRegion(country).build().getDisplayCountry(Locale.ENGLISH)))
            }
            addAll(setOf("usa", "u s", "uk", "u k", "south korea", "north korea", "latin america"))
        }
    }

    /** Only derive an episode video ID from a known IMDb SERIES ID and valid coordinates. */
    fun imdbVideoId(candidates: List<String>, season: Int?, episode: Int?): String? {
        if (season == null || episode == null || season !in 0..9999 || episode !in 1..9999) return null
        val series = candidates.firstOrNull { it.matches(imdb) } ?: return null
        return "$series:$season:$episode"
    }

    /**
     * Reject obvious wrong-series filenames. Locale/edition aliases are permitted only
     * for a request keyed by the same verified IMDb series ID plus episode coordinates.
     * The season/episode and broadcast-date guards in PlaybackLookup run separately.
     */
    fun filenameMatchesSeries(filename: String, title: String, verifiedImdbVideoId: Boolean = false): Boolean {
        if (filename.isBlank() || title.isBlank()) return true
        val name = filename.substringAfterLast('/').substringAfterLast('\\')
        val marker = coordinate.find(name) ?: return true
        val prefix = EpisodeIdentity.normalize(name.take(marker.range.first))
        if (prefix.isBlank() || prefix.none { it.isLetter() }) return true
        val series = EpisodeIdentity.normalize(title)
        val clean = prefix.replace(Regex(" (?:19|20)[0-9]{2}$"), "")
        if (clean == series || clean == "espn $series" || clean == "the $series") return true
        if (!verifiedImdbVideoId || series.isEmpty() || !clean.startsWith("$series ")) return false
        return clean.removePrefix("$series ") in editionTags
    }
}
