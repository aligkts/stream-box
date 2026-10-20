package com.alicious.streambox.data.xtream

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Never prints the account: it holds the server URL and credentials. */
data class XtreamAccount(val baseUrl: String, val username: String, val password: String) {
    override fun toString(): String = "XtreamAccount(<redacted>)"
}

data class XtreamCategory(val id: String, val name: String)
data class XtreamVod(val streamId: String, val name: String, val containerExtension: String?)
data class XtreamSeries(val seriesId: String, val name: String)
data class XtreamSeriesInfo(val seasons: List<Int>, val episodes: List<XtreamEpisode>)
data class XtreamEpisode(
    val id: String,
    val title: String,
    val season: Int,
    val episodeNum: Int?,
    val containerExtension: String?,
    val durationSecs: Long?,
)

/**
 * Panels disagree on shapes (numbers or strings for ids, `[]` for an empty map, missing fields),
 * so everything is read from [JsonElement] leniently. Entries without an id are skipped.
 */
internal object XtreamVodParser {
    fun categories(root: JsonElement): List<XtreamCategory> = objects(root).mapNotNull { o ->
        val id = o["category_id"].asLooseString() ?: return@mapNotNull null
        XtreamCategory(id, o["category_name"].asLooseString() ?: id)
    }

    fun vodStreams(root: JsonElement): List<XtreamVod> = objects(root).mapNotNull { o ->
        val id = o["stream_id"].asLooseString() ?: return@mapNotNull null
        XtreamVod(id, o["name"].asLooseString() ?: id, o["container_extension"].asLooseString())
    }

    fun series(root: JsonElement): List<XtreamSeries> = objects(root).mapNotNull { o ->
        val id = o["series_id"].asLooseString() ?: return@mapNotNull null
        XtreamSeries(id, o["name"].asLooseString() ?: id)
    }

    fun seriesInfo(root: JsonElement): XtreamSeriesInfo {
        val obj = root as? JsonObject ?: return XtreamSeriesInfo(emptyList(), emptyList())
        val episodes = mutableListOf<XtreamEpisode>()
        val seasons = mutableSetOf<Int>()
        (obj["episodes"] as? JsonObject)?.forEach { (key, value) ->
            val season = key.trim().toIntOrNull() ?: return@forEach
            seasons += season
            objects(value).forEach { o ->
                val id = o["id"].asLooseString() ?: return@forEach
                episodes += XtreamEpisode(
                    id = id,
                    title = o["title"].asLooseString() ?: id,
                    season = season,
                    episodeNum = o["episode_num"].asLooseString()?.toIntOrNull(),
                    containerExtension = o["container_extension"].asLooseString(),
                    durationSecs = (o["info"] as? JsonObject)?.get("duration_secs").asLooseString()?.toLongOrNull(),
                )
            }
        }
        objects(obj["seasons"]).forEach { o ->
            o["season_number"].asLooseString()?.toIntOrNull()?.let { seasons += it }
        }
        return XtreamSeriesInfo(seasons.sorted(), episodes)
    }

    /** Non-array replies (`false`, `{}`, `null`) read as an empty list. */
    private fun objects(e: JsonElement?): List<JsonObject> =
        (e as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()
}
