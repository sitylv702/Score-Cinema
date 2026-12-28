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
        val stripped = name.take(marker.range.first)
            .replace(Regex("^\\s*(?:\\[[^\\]]*\\]|\\([^)]*\\)|www\\.[^\\s-]+)\\s*[-_.]*\\s*", RegexOption.IGNORE_CASE), "")
        val prefix = EpisodeIdentity.normalize(stripped)
        if (prefix.isBlank() || prefix.none { it.isLetter() }) return true
        val series = EpisodeIdentity.normalize(title)
        if (series.isEmpty()) return true
        val clean = prefix.replace(Regex(" (?:19|20)[0-9]{2}$"), "")
        val noArt = { s: String -> s.removePrefix("the ").removePrefix("a ").removePrefix("an ").trim() }
        val compact = { s: String -> s.replace(" ", "") }
        if (clean == series || clean == "espn $series" || noArt(clean) == noArt(series) || compact(noArt(clean)) == compact(noArt(series))) return true
        if (!verifiedImdbVideoId) return false
        if (clean.startsWith("$series ") || series.startsWith("$clean ") || clean.contains(series) || series.contains(clean)) return true
        if (clean.removePrefix("$series ") in editionTags) return true
        val sWords = noArt(series).split(' ').filter { it.length > 1 }.toSet()
        val cWords = noArt(clean).split(' ').filter { it.length > 1 }.toSet()
        return sWords.isNotEmpty() && cWords.intersect(sWords).size * 2 >= minOf(sWords.size, cWords.size)
    }
}
