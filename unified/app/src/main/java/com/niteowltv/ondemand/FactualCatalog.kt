package com.niteowltv.ondemand

import org.json.JSONArray
import org.json.JSONObject

/** Read-only extension to mazeExplore. The app-wide request gates, cancellation,
 * provider switch, cooldown and stale-cache fallback all stay in Engine. */
internal class FactualCatalog(private val engine: Engine) {
    fun page(args: JSONObject): JSONObject {
        require(engine.providers.enabled("maze")) { "Enable TVmaze to browse this catalog." }
        val mode = args.getString("source")
        val page = args.optInt("page", 0)
        val day = args.optString("day")
        val query = args.optString("query").trim()
        val path = when (mode) {
            "index" -> { require(page in 0..9999); "shows?page=$page" }
            "search" -> { require(query.length in 2..100); "search/shows?q=" + enc(query) }
            "air", "web" -> {
                require(ReleaseDates.valid(day))
                (if (mode == "air") "schedule?country=US&date=" else "schedule/web?date=") + day
            }
            else -> error("Invalid catalog request")
        }
        val bucket = when(mode) {
            "index" -> "maze-index"
            "search" -> "maze-title-search"
            else -> "schedule-raw"
        }
        val key = if (mode == "index") page.toString() else path
        engine.usedStale.set(false)
        val data = try {
            JSONArray(engine.cached(bucket, key) { engine.providers.fetch("maze", path).toString() })
        } catch (status: ApiStatus) {
            if (mode == "index" && status.status == 404) JSONArray() else throw status
        }
        return compact(mode, data).put("stale", engine.usedStale.get() == true)
    }

    companion object {
        /** Keep the factual type separate from the player media type (series).
         * Never forward episode summaries as evidence of the show's genre. */
        internal fun compact(mode: String, data: JSONArray): JSONObject {
            val shows = linkedMapOf<Int, JSONObject>()
            val dates = JSONArray()
            for (entry in arrayObjects(data)) {
                val show = when (mode) {
                    "index" -> entry
                    "search" -> entry.optJSONObject("show")
                    else -> entry.optJSONObject("show") ?: entry.optJSONObject("_embedded")?.optJSONObject("show")
                } ?: continue
                val id = show.optInt("id")
                if (id <= 0) continue
                if (show.optString("type") !in setOf("Documentary", "Reality")) {
                    // A changed provider type invalidates an older catalog hit.
                    shows[id] = obj("id" to id)
                    continue
                }
                shows[id] = show
                if (mode == "web" || mode == "air") {
                    val air = entry.optString("airdate")
                    if (ReleaseDates.valid(air)) dates.put(JSONArray(listOf(
                        id, air, entry.optInt("season", 0), entry.optInt("number", 0),
                        entry.optString("type"), entry.optString("airstamp", "")
                    )))
                }
            }
            return obj("shows" to JSONArray(shows.values.toList()), "episodes" to dates,
                "more" to (mode == "index" && data.length() > 0))
        }
    }
}
