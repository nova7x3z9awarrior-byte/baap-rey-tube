package com.aistudio.newtube.auth

import com.aistudio.newtube.domain.model.PlaylistSummary
import com.aistudio.newtube.domain.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Authenticated YouTube InnerTube browse client for fetching signed-in Home recommendations,
 * Subscriptions feed, Watch History, Watch Later, and user Playlists.
 */
class InnerTubeClient(private val httpClient: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true }

    suspend fun fetchBrowseVideos(
        browseId: String,
        accessToken: String,
        languageCode: String = "en",
        countryCode: String = "US"
    ): List<VideoItem> = withContext(Dispatchers.IO) {
        val root = executeBrowse(browseId, accessToken, languageCode, countryCode) ?: return@withContext emptyList()
        val videoRenderers = mutableListOf<JsonObject>()
        collectVideoRenderers(root, videoRenderers)

        videoRenderers.mapNotNull { renderer ->
            parseVideoRenderer(renderer)
        }.filter { !it.isShorts && !it.url.contains("/shorts/") }
            .distinctBy { it.videoId }
    }

    suspend fun fetchUserPlaylists(
        accessToken: String,
        languageCode: String = "en",
        countryCode: String = "US"
    ): List<PlaylistSummary> = withContext(Dispatchers.IO) {
        val root = executeBrowse("FEplaylist_aggregation", accessToken, languageCode, countryCode)
            ?: executeBrowse("FElibrary", accessToken, languageCode, countryCode)
            ?: return@withContext emptyList()

        val playlists = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("gridPlaylistRenderer", "playlistRenderer"), playlists)
        playlists.mapNotNull { obj ->
            val id = obj["playlistId"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = obj["title"]?.let { extractText(it) }?.takeIf { it.isNotBlank() } ?: "Playlist"
            val thumb = extractBestThumbnail(obj["thumbnail"] ?: obj["thumbnails"]?.jsonArray?.firstOrNull())
            val countText = obj["videoCountText"]?.let { extractText(it) }.orEmpty()
            val count = countText.filter { it.isDigit() }.toLongOrNull() ?: 0L
            PlaylistSummary(
                id = id,
                url = "https://www.youtube.com/playlist?list=$id",
                title = title,
                uploaderName = "YouTube Account",
                thumbnailUrl = thumb,
                streamCount = count,
                isLocal = false
            )
        }.distinctBy { it.id }
    }

    private fun executeBrowse(
        browseId: String,
        accessToken: String,
        languageCode: String,
        countryCode: String
    ): JsonObject? {
        return runCatching {
            val payload = """
                {
                  "context": {
                    "client": {
                      "clientName": "WEB",
                      "clientVersion": "2.20241201.01.00",
                      "hl": "$languageCode",
                      "gl": "$countryCode"
                    }
                  },
                  "browseId": "$browseId"
                }
            """.trimIndent()
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/browse")
                .header("Authorization", "Bearer $accessToken")
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val raw = resp.body?.string().orEmpty()
                json.parseToJsonElement(raw).jsonObject
            }
        }.getOrNull()
    }

    private fun collectVideoRenderers(element: JsonElement, out: MutableList<JsonObject>) {
        when (element) {
            is JsonObject -> {
                element.forEach { (key, value) ->
                    if (key in VIDEO_RENDERER_KEYS && value is JsonObject) {
                        out.add(value)
                    } else if (key !in IGNORED_KEYS) {
                        collectVideoRenderers(value, out)
                    }
                }
            }
            is JsonArray -> element.forEach { collectVideoRenderers(it, out) }
            else -> Unit
        }
    }

    private fun collectByKeys(element: JsonElement, keys: Set<String>, out: MutableList<JsonObject>) {
        when (element) {
            is JsonObject -> {
                element.forEach { (k, v) ->
                    if (k in keys && v is JsonObject) {
                        out.add(v)
                    } else {
                        collectByKeys(v, keys, out)
                    }
                }
            }
            is JsonArray -> element.forEach { collectByKeys(it, keys, out) }
            else -> Unit
        }
    }

    private fun parseVideoRenderer(obj: JsonObject): VideoItem? {
        val videoId = obj["videoId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val navEndpoint = obj["navigationEndpoint"]?.jsonObject
        val urlSlug = navEndpoint?.get("commandMetadata")?.jsonObject
            ?.get("webCommandMetadata")?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (urlSlug.contains("/shorts/")) return null

        val title = extractText(obj["title"]).ifBlank { return null }
        val channelTextObj = obj["ownerText"] ?: obj["shortBylineText"] ?: obj["longBylineText"]
        val channelName = extractText(channelTextObj).ifBlank { "YouTube Channel" }
        val browseChannelId = findFirstStringByKey(channelTextObj, "browseId").orEmpty()
        val channelUrl = if (browseChannelId.startsWith("UC")) {
            "https://www.youtube.com/channel/$browseChannelId"
        } else ""
        val thumbUrl = extractBestThumbnail(obj["thumbnail"])
        val avatarUrl = extractBestThumbnail(
            obj["channelThumbnailSupportedRenderers"]?.jsonObject
                ?.get("channelThumbnailWithLinkRenderer")?.jsonObject
                ?.get("thumbnail")
        )
        val lengthText = extractText(obj["lengthText"])
        val durationSec = parseDurationSeconds(lengthText)
        val viewText = extractText(obj["viewCountText"] ?: obj["shortViewCountText"])
        val views = parseCompactViews(viewText)
        val published = extractText(obj["publishedTimeText"])
        val isLive = lengthText.equals("LIVE", ignoreCase = true) ||
            extractText(obj["badges"]).contains("LIVE", ignoreCase = true)

        return VideoItem(
            videoId = videoId,
            url = "https://www.youtube.com/watch?v=$videoId",
            title = title,
            channelName = channelName,
            channelId = browseChannelId,
            channelUrl = channelUrl,
            channelAvatarUrl = avatarUrl,
            thumbnailUrl = thumbUrl.ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" },
            durationSeconds = durationSec,
            viewCount = views,
            uploadDateText = published,
            isLive = isLive,
            isShorts = false
        )
    }

    private fun extractText(el: JsonElement?): String {
        if (el == null) return ""
        return when (el) {
            is JsonObject -> {
                el["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
                val runs = el["runs"] as? JsonArray
                if (runs != null) {
                    return runs.mapNotNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
                        .joinToString("")
                }
                el["content"]?.jsonPrimitive?.contentOrNull ?: ""
            }
            is JsonArray -> el.mapNotNull { (it as? JsonObject)?.let { o -> extractText(o) }.takeIf { s -> !s.isNullOrBlank() } }
                .joinToString(" ")
            else -> el.jsonPrimitive.contentOrNull.orEmpty()
        }
    }

    private fun extractBestThumbnail(el: JsonElement?): String {
        val obj = el as? JsonObject ?: return ""
        val arr = obj["thumbnails"] as? JsonArray ?: return ""
        val raw = arr.lastOrNull()?.let { (it as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull }.orEmpty()
        return if (raw.startsWith("//")) "https:$raw" else raw
    }

    private fun findFirstStringByKey(el: JsonElement?, targetKey: String): String? {
        if (el == null) return null
        return when (el) {
            is JsonObject -> {
                el[targetKey]?.jsonPrimitive?.contentOrNull?.let { return it }
                el.values.firstNotNullOfOrNull { findFirstStringByKey(it, targetKey) }
            }
            is JsonArray -> el.firstNotNullOfOrNull { findFirstStringByKey(it, targetKey) }
            else -> null
        }
    }

    private fun parseDurationSeconds(text: String): Long {
        val parts = text.trim().split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            2 -> parts[0] * 60L + parts[1]
            1 -> parts[0]
            else -> 0L
        }
    }

    private fun parseCompactViews(text: String): Long {
        val cleaned = text.lowercase().replace("views", "").replace("view", "").replace(",", "").trim()
        val match = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([kmb])?").find(cleaned) ?: return -1L
        val num = match.groupValues[1].toDoubleOrNull() ?: return -1L
        return when (match.groupValues[2]) {
            "k" -> (num * 1_000).toLong()
            "m" -> (num * 1_000_000).toLong()
            "b" -> (num * 1_000_000_000).toLong()
            else -> num.toLong()
        }
    }

    companion object {
        private val VIDEO_RENDERER_KEYS = setOf(
            "videoRenderer",
            "gridVideoRenderer",
            "playlistVideoRenderer",
            "compactVideoRenderer"
        )
        private val IGNORED_KEYS = setOf("reelShelfRenderer", "richShelfRenderer")
    }
}
