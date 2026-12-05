package com.aistudio.newtube.data.innertube

import com.aistudio.newtube.data.extractor.ChannelPageData
import com.aistudio.newtube.data.extractor.ChannelTabDescriptor
import com.aistudio.newtube.data.extractor.CodecCompatibility
import com.aistudio.newtube.data.extractor.PagedResult
import com.aistudio.newtube.data.extractor.PlaylistPageData
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.ChannelSummary
import com.aistudio.newtube.domain.model.ChapterItem
import com.aistudio.newtube.domain.model.CommentItem
import com.aistudio.newtube.domain.model.PlaylistSummary
import com.aistudio.newtube.domain.model.SearchResultItem
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.SubtitleOption
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.domain.model.VideoStreamOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class ParsedPlayerPayload(
    val playabilityStatus: String,
    val playabilityReason: String,
    val details: StreamDetails?
)

data class ParsedNextPayload(
    val relatedVideos: List<VideoItem>,
    val chapters: List<ChapterItem>,
    val commentsContinuation: String?,
    val channelAvatarUrl: String,
    val subscriberCount: Long,
    val likeCount: Long,
    val uploadDateText: String
)

/**
 * Pure Kotlin parser for YouTube InnerTube `/player`, `/next`, `/search`, `/browse`,
 * comments, and autocomplete JSON responses.
 */
object InnerTubeParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parsePlayer(root: JsonObject, fallbackVideoId: String): ParsedPlayerPayload {
        val statusObj = root["playabilityStatus"]?.jsonObject
        val status = statusObj?.get("status")?.jsonPrimitive?.contentOrNull ?: "UNKNOWN"
        val reason = statusObj?.get("reason")?.jsonPrimitive?.contentOrNull
            ?: extractText(statusObj?.get("errorScreen")?.jsonObject?.get("playerErrorMessageRenderer")?.jsonObject?.get("reason"))
            ?: "Video unavailable"

        val videoDetails = root["videoDetails"]?.jsonObject
        val streamingData = root["streamingData"]?.jsonObject
        if (!status.equals("OK", ignoreCase = true) || streamingData == null) {
            return ParsedPlayerPayload(status, reason, null)
        }

        val videoId = videoDetails?.get("videoId")?.jsonPrimitive?.contentOrNull ?: fallbackVideoId
        val title = videoDetails?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty()
        val description = videoDetails?.get("shortDescription")?.jsonPrimitive?.contentOrNull.orEmpty()
        val channelName = videoDetails?.get("author")?.jsonPrimitive?.contentOrNull ?: "Unknown"
        val channelId = videoDetails?.get("channelId")?.jsonPrimitive?.contentOrNull.orEmpty()
        val channelUrl = if (channelId.isNotBlank()) "https://www.youtube.com/channel/$channelId" else ""
        val durationSec = videoDetails?.get("lengthSeconds")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
        val viewCount = videoDetails?.get("viewCount")?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: -1L
        val isLive = videoDetails?.get("isLiveContent")?.jsonPrimitive?.booleanOrNull == true ||
            videoDetails?.get("isLive")?.jsonPrimitive?.booleanOrNull == true
        val thumbUrl = extractBestThumbnail(videoDetails?.get("thumbnail"))
            .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }

        val microformat = root["microformat"]?.jsonObject?.get("playerMicroformatRenderer")?.jsonObject
        val uploadDate = microformat?.get("publishDate")?.jsonPrimitive?.contentOrNull
            ?: microformat?.get("uploadDate")?.jsonPrimitive?.contentOrNull
            ?: ""

        val muxed = mutableListOf<VideoStreamOption>()
        streamingData["formats"]?.let { el ->
            if (el is JsonArray) {
                el.mapNotNull { it as? JsonObject }.forEach { fmt ->
                    parseVideoFormat(fmt, isVideoOnly = false)?.let { opt ->
                        if (CodecCompatibility.isStreamPlayable(opt)) muxed.add(opt)
                    }
                }
            }
        }

        val videoOnly = mutableListOf<VideoStreamOption>()
        val audioOnly = mutableListOf<AudioStreamOption>()
        streamingData["adaptiveFormats"]?.let { el ->
            if (el is JsonArray) {
                el.mapNotNull { it as? JsonObject }.forEach { fmt ->
                    val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (mime.startsWith("audio/", ignoreCase = true)) {
                        parseAudioFormat(fmt)?.let { audioOnly.add(it) }
                    } else if (mime.startsWith("video/", ignoreCase = true)) {
                        parseVideoFormat(fmt, isVideoOnly = true)?.let { opt ->
                            if (CodecCompatibility.isStreamPlayable(opt)) videoOnly.add(opt)
                        }
                    }
                }
            }
        }

        val sortedMuxed = muxed.sortedWith(
            compareByDescending<VideoStreamOption> { it.height }.thenByDescending { it.fps }
        )
        val sortedVideoOnly = videoOnly.sortedWith(
            compareByDescending<VideoStreamOption> { it.height }
                .thenByDescending { it.fps }
                .thenByDescending { CodecCompatibility.codecPriorityScore(it.codecLabel) }
        )
        val sortedAudio = audioOnly.sortedByDescending { it.bitrate }

        val captions = parseCaptions(root)
        val dashUrl = streamingData["dashManifestUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val hlsUrl = streamingData["hlsManifestUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

        val details = StreamDetails(
            videoId = videoId,
            url = "https://www.youtube.com/watch?v=$videoId",
            title = title,
            description = description,
            channelName = channelName,
            channelId = channelId,
            channelUrl = channelUrl,
            channelAvatarUrl = "",
            subscriberCount = -1L,
            thumbnailUrl = thumbUrl,
            viewCount = viewCount,
            likeCount = -1L,
            uploadDateText = uploadDate,
            durationSeconds = durationSec,
            isLive = isLive,
            isShorts = false,
            dashManifestUrl = dashUrl,
            hlsManifestUrl = hlsUrl,
            videoOnlyStreams = sortedVideoOnly,
            muxedStreams = sortedMuxed,
            audioStreams = sortedAudio,
            subtitles = captions
        )
        return ParsedPlayerPayload(status, reason, details)
    }

    private fun parseVideoFormat(fmt: JsonObject, isVideoOnly: Boolean): VideoStreamOption? {
        val url = fmt["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val itag = fmt["itag"]?.jsonPrimitive?.intOrNull ?: return null
        val rawMime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val baseMime = rawMime.substringBefore(';').trim().ifBlank { "video/mp4" }
        val codecs = extractCodecsParam(rawMime)
        val width = fmt["width"]?.jsonPrimitive?.intOrNull ?: 0
        val height = fmt["height"]?.jsonPrimitive?.intOrNull ?: 0
        val fps = fmt["fps"]?.jsonPrimitive?.intOrNull ?: 30
        val bitrate = fmt["bitrate"]?.jsonPrimitive?.intOrNull
            ?: fmt["averageBitrate"]?.jsonPrimitive?.intOrNull ?: 0
        val qualityLabel = fmt["qualityLabel"]?.jsonPrimitive?.contentOrNull.orEmpty()
            .ifBlank { if (height > 0) "${height}p" else "Auto" }
        val formatName = if (baseMime.contains("webm", ignoreCase = true)) "WEBM" else "MP4"
        val contentLength = fmt["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: -1L
        val initRange = parseByteRange(fmt["initRange"] as? JsonObject)
        val indexRange = parseByteRange(fmt["indexRange"] as? JsonObject)

        return VideoStreamOption(
            id = itag.toString(),
            url = url,
            resolution = qualityLabel,
            height = height,
            fps = fps,
            codecLabel = codecs.ifBlank { formatName },
            mimeType = baseMime,
            formatName = formatName,
            bitrate = bitrate,
            isVideoOnly = isVideoOnly,
            contentLength = contentLength,
            width = width,
            initRange = initRange,
            indexRange = indexRange
        )
    }

    private fun parseAudioFormat(fmt: JsonObject): AudioStreamOption? {
        val url = fmt["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val itag = fmt["itag"]?.jsonPrimitive?.intOrNull ?: return null
        val rawMime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val baseMime = rawMime.substringBefore(';').trim().ifBlank { "audio/mp4" }
        val codecs = extractCodecsParam(rawMime)
        val bitrate = fmt["averageBitrate"]?.jsonPrimitive?.intOrNull
            ?: fmt["bitrate"]?.jsonPrimitive?.intOrNull ?: 0
        val sampleRate = fmt["audioSampleRate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 48000
        val formatName = if (baseMime.contains("webm", ignoreCase = true)) "OPUS" else "M4A"
        val audioTrack = fmt["audioTrack"]?.jsonObject
        val langCode = audioTrack?.get("id")?.jsonPrimitive?.contentOrNull?.substringBefore('.')
        val trackName = audioTrack?.get("displayName")?.jsonPrimitive?.contentOrNull
        val contentLength = fmt["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: -1L
        val initRange = parseByteRange(fmt["initRange"] as? JsonObject)
        val indexRange = parseByteRange(fmt["indexRange"] as? JsonObject)

        return AudioStreamOption(
            id = itag.toString(),
            url = url,
            codecLabel = codecs.ifBlank { formatName },
            formatName = formatName,
            bitrate = bitrate,
            languageCode = langCode,
            trackName = trackName,
            contentLength = contentLength,
            mimeType = baseMime,
            audioSampleRate = sampleRate,
            initRange = initRange,
            indexRange = indexRange
        )
    }

    private fun parseByteRange(obj: JsonObject?): String? {
        if (obj == null) return null
        val start = obj["start"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return null
        val end = obj["end"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: return null
        return "$start-$end"
    }

    private fun extractCodecsParam(mimeType: String): String {
        val match = Regex("""codecs\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(mimeType)
        return match?.groupValues?.getOrNull(1).orEmpty()
    }

    private fun parseCaptions(root: JsonObject): List<SubtitleOption> {
        val tracks = root["captions"]?.jsonObject
            ?.get("playerCaptionsTracklistRenderer")?.jsonObject
            ?.get("captionTracks") as? JsonArray ?: return emptyList()

        return tracks.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val rawUrl = obj["baseUrl"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val vttUrl = if (rawUrl.contains("fmt=")) rawUrl else "$rawUrl&fmt=vtt"
            val lang = obj["languageCode"]?.jsonPrimitive?.contentOrNull ?: "en"
            val name = extractText(obj["name"]).ifBlank { lang }
            val kind = obj["kind"]?.jsonPrimitive?.contentOrNull.orEmpty()
            SubtitleOption(
                url = vttUrl,
                languageCode = lang,
                displayName = name,
                isAutoGenerated = kind.equals("asr", ignoreCase = true),
                mimeType = "text/vtt"
            )
        }.distinctBy { "${it.languageCode}_${it.isAutoGenerated}" }
    }

    fun parseNext(root: JsonObject): ParsedNextPayload {
        val compactVideos = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("compactVideoRenderer", "videoRenderer"), compactVideos)
        val related = compactVideos.mapNotNull { parseVideoRenderer(it) }
            .filter { !it.isShorts }
            .distinctBy { it.videoId }

        val chapters = parseChapters(root)

        val ownerRenderers = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("videoOwnerRenderer"), ownerRenderers)
        val owner = ownerRenderers.firstOrNull()
        val avatar = extractBestThumbnail(owner?.get("thumbnail"))
        val subText = extractText(owner?.get("subscriberCountText"))
        val subCount = parseCompactNumber(subText)

        val primaryInfos = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("videoPrimaryInfoRenderer"), primaryInfos)
        val primary = primaryInfos.firstOrNull()
        val dateText = extractText(primary?.get("dateText") ?: primary?.get("relativeDateText"))

        val likeCount = extractLikeCount(root)

        val commentContinuation = findCommentsContinuation(root)

        return ParsedNextPayload(
            relatedVideos = related,
            chapters = chapters,
            commentsContinuation = commentContinuation,
            channelAvatarUrl = avatar,
            subscriberCount = subCount,
            likeCount = likeCount,
            uploadDateText = dateText
        )
    }

    private fun extractLikeCount(root: JsonObject): Long {
        val toggles = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("segmentedLikeDislikeButtonViewModel", "likeButtonViewModel"), toggles)
        toggles.forEach { obj ->
            val raw = obj.toString()
            val match = Regex(""""likeCount"\s*:\s*(\d+)""").find(raw)
                ?: Regex(""""accessibilityText"\s*:\s*"like this video along with ([0-9,]+) other people"""").find(raw)
            if (match != null) {
                return match.groupValues[1].replace(",", "").toLongOrNull() ?: -1L
            }
        }
        return -1L
    }

    private fun parseChapters(root: JsonObject): List<ChapterItem> {
        val markers = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("chapterRenderer"), markers)
        return markers.mapNotNull { ch ->
            val title = extractText(ch["title"]).ifBlank { return@mapNotNull null }
            val startMs = ch["timeRangeStartMillis"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val thumb = extractBestThumbnail(ch["thumbnail"])
            ChapterItem(
                title = title,
                startTimeSeconds = (startMs / 1000L).toInt(),
                thumbnailUrl = thumb
            )
        }.distinctBy { it.startTimeSeconds }
    }

    private fun findCommentsContinuation(root: JsonObject): String? {
        val sections = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("itemSectionRenderer"), sections)
        for (sec in sections) {
            val secId = sec["sectionIdentifier"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val targetId = sec["targetId"]?.jsonPrimitive?.contentOrNull.orEmpty()
            if (secId.contains("comment", ignoreCase = true) || targetId.contains("comment", ignoreCase = true)) {
                findFirstStringByKey(sec, "token")?.let { return it }
            }
        }
        val headerEntries = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("commentsEntryPointHeaderRenderer"), headerEntries)
        for (entry in headerEntries) {
            findFirstStringByKey(entry, "token")?.let { return it }
        }
        return null
    }

    fun parseSearch(root: JsonObject): PagedResult<SearchResultItem> {
        val items = mutableListOf<SearchResultItem>()
        val renderers = mutableListOf<Pair<String, JsonObject>>()
        collectRenderersWithType(
            root,
            setOf("videoRenderer", "channelRenderer", "playlistRenderer", "gridVideoRenderer", "compactVideoRenderer"),
            renderers
        )
        renderers.forEach { (type, obj) ->
            when (type) {
                "videoRenderer", "gridVideoRenderer", "compactVideoRenderer" -> {
                    parseVideoRenderer(obj)?.takeIf { !it.isShorts }?.let {
                        items.add(SearchResultItem.Video(it))
                    }
                }
                "channelRenderer" -> {
                    parseChannelRenderer(obj)?.let { items.add(SearchResultItem.Channel(it)) }
                }
                "playlistRenderer" -> {
                    parsePlaylistRenderer(obj)?.let { items.add(SearchResultItem.Playlist(it)) }
                }
            }
        }
        val nextToken = extractLastContinuationToken(root)
        return PagedResult(items = items, nextPage = nextToken)
    }

    fun parseChannelSummaryAndTabs(root: JsonObject, fallbackUrl: String): ChannelPageData {
        val header = root["header"]?.jsonObject
        val c4 = header?.get("c4TabbedHeaderRenderer")?.jsonObject
        val pageHeader = header?.get("pageHeaderRenderer")?.jsonObject
        val metadata = root["metadata"]?.jsonObject?.get("channelMetadataRenderer")?.jsonObject

        val channelId = c4?.get("channelId")?.jsonPrimitive?.contentOrNull
            ?: metadata?.get("externalId")?.jsonPrimitive?.contentOrNull
            ?: extractChannelIdFromUrl(fallbackUrl)
        val name = c4?.get("title")?.jsonPrimitive?.contentOrNull
            ?: pageHeader?.get("pageTitle")?.jsonPrimitive?.contentOrNull
            ?: metadata?.get("title")?.jsonPrimitive?.contentOrNull
            ?: "Channel"
        val avatar = extractBestThumbnail(c4?.get("avatar"))
            .ifBlank { extractBestThumbnail(metadata?.get("avatar")) }
            .ifBlank { findBestThumbnailInElement(pageHeader?.get("content")) }
        val banner = extractBestThumbnail(c4?.get("banner") ?: c4?.get("mobileBanner"))
            .ifBlank { findBestThumbnailInElement(pageHeader?.get("content")?.jsonObject?.get("pageHeaderViewModel")?.jsonObject?.get("banner")) }
        val subText = extractText(c4?.get("subscriberCountText"))
            .ifBlank {
                findTextMatching(pageHeader, "subscriber")
            }
        val subCount = parseCompactNumber(subText)
        val desc = metadata?.get("description")?.jsonPrimitive?.contentOrNull.orEmpty()
        val isVerified = c4?.toString()?.contains("VERIFIED", ignoreCase = true) == true ||
            pageHeader?.toString()?.contains("VERIFIED", ignoreCase = true) == true

        val summary = ChannelSummary(
            channelId = channelId,
            url = if (channelId.startsWith("UC")) "https://www.youtube.com/channel/$channelId" else fallbackUrl,
            name = name,
            avatarUrl = avatar,
            bannerUrl = banner,
            subscriberCount = subCount,
            description = desc,
            isVerified = isVerified
        )

        val tabObjs = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("tabRenderer"), tabObjs)
        val tabs = tabObjs.mapNotNull { tab ->
            val title = tab["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (title.isBlank() ||
                title.equals("Shorts", ignoreCase = true) ||
                title.equals("Search", ignoreCase = true) ||
                title.equals("About", ignoreCase = true)
            ) {
                return@mapNotNull null
            }
            val endpoint = tab["endpoint"]?.jsonObject?.get("browseEndpoint")?.jsonObject
            val browseId = endpoint?.get("browseId")?.jsonPrimitive?.contentOrNull ?: channelId
            val params = endpoint?.get("params")?.jsonPrimitive?.contentOrNull
            val initialItems = parseSearch(tab).items
            val cont = extractLastContinuationToken(tab)
            ChannelTabDescriptor(
                title = title,
                browseId = browseId,
                params = params,
                initialItems = initialItems,
                continuation = cont
            )
        }.distinctBy { it.title }

        val effectiveTabs = if (tabs.isNotEmpty()) tabs else {
            listOf(ChannelTabDescriptor(title = "Videos", browseId = channelId))
        }
        return ChannelPageData(summary = summary, tabs = effectiveTabs)
    }

    fun parsePlaylist(root: JsonObject, playlistUrl: String): PlaylistPageData {
        val header = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("playlistHeaderRenderer", "pageHeaderViewModel"), header)
        val headerObj = header.firstOrNull()
        val metadata = root["metadata"]?.jsonObject?.get("playlistMetadataRenderer")?.jsonObject
        val title = extractText(headerObj?.get("title"))
            .ifBlank { metadata?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty() }
            .ifBlank { "Playlist" }
        val owner = extractText(headerObj?.get("ownerText"))
        val numText = extractText(headerObj?.get("numVideosText"))
        val streamCount = numText.filter { it.isDigit() }.toLongOrNull() ?: 0L

        val videoRenderers = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("playlistVideoRenderer", "gridVideoRenderer", "videoRenderer"), videoRenderers)
        val videos = videoRenderers.mapNotNull { parseVideoRenderer(it) }
            .filter { !it.isShorts }
            .distinctBy { it.videoId }

        val thumb = videos.firstOrNull()?.thumbnailUrl.orEmpty()
        val nextToken = extractLastContinuationToken(root)
        return PlaylistPageData(
            summary = PlaylistSummary(
                id = playlistUrl,
                url = playlistUrl,
                title = title,
                uploaderName = owner,
                thumbnailUrl = thumb,
                streamCount = if (streamCount > 0) streamCount else videos.size.toLong(),
                isLocal = false
            ),
            items = videos,
            nextPage = nextToken
        )
    }

    fun parseComments(root: JsonObject): PagedResult<CommentItem> {
        val items = mutableListOf<CommentItem>()

        // Classic commentRenderer
        val classicRenderers = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("commentRenderer"), classicRenderers)
        classicRenderers.forEach { c ->
            val id = c["commentId"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val author = extractText(c["authorText"]).ifBlank { "User" }
            val avatar = extractBestThumbnail(c["authorThumbnail"])
            val text = extractText(c["contentText"])
            val published = extractText(c["publishedTimeText"])
            val likes = parseCompactNumber(extractText(c["voteCount"])).coerceAtLeast(0L).toInt()
            val replies = c["replyCount"]?.jsonPrimitive?.intOrNull ?: 0
            val hearted = c["actionButtons"]?.toString()?.contains("creatorHeart", ignoreCase = true) == true
            if (text.isNotBlank()) {
                items.add(
                    CommentItem(
                        id = id,
                        authorName = author,
                        authorAvatarUrl = avatar,
                        text = text,
                        publishedText = published,
                        likeCount = likes,
                        replyCount = replies,
                        isHearted = hearted
                    )
                )
            }
        }

        // Modern frameworkUpdates commentEntityPayload
        val payloads = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("commentEntityPayload"), payloads)
        payloads.forEach { p ->
            val props = p["properties"]?.jsonObject ?: return@forEach
            val id = props["commentId"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val text = props["content"]?.jsonObject?.get("content")?.jsonPrimitive?.contentOrNull.orEmpty()
            val published = props["publishedTime"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val authorObj = p["author"]?.jsonObject
            val author = authorObj?.get("displayName")?.jsonPrimitive?.contentOrNull ?: "User"
            val avatar = authorObj?.get("avatarThumbnailUrl")?.jsonPrimitive?.contentOrNull.orEmpty()
            val toolbar = p["toolbar"]?.jsonObject
            val likes = parseCompactNumber(toolbar?.get("likeCountNotliked")?.jsonPrimitive?.contentOrNull.orEmpty())
                .coerceAtLeast(0L).toInt()
            val replies = toolbar?.get("replyCount")?.jsonPrimitive?.contentOrNull?.filter { it.isDigit() }
                ?.toIntOrNull() ?: 0
            val hearted = toolbar?.get("heartActiveTooltip")?.jsonPrimitive?.contentOrNull?.isNotBlank() == true
            if (text.isNotBlank() && items.none { it.id == id }) {
                items.add(
                    CommentItem(
                        id = id,
                        authorName = author,
                        authorAvatarUrl = avatar,
                        text = text,
                        publishedText = published,
                        likeCount = likes,
                        replyCount = replies,
                        isHearted = hearted
                    )
                )
            }
        }

        val nextToken = extractLastContinuationToken(root)
        return PagedResult(items = items, nextPage = nextToken)
    }

    fun parseVideoItemsFromBrowse(root: JsonObject): List<VideoItem> {
        val objs = mutableListOf<JsonObject>()
        collectByKeys(root, setOf("videoRenderer", "gridVideoRenderer", "compactVideoRenderer", "playlistVideoRenderer"), objs)
        return objs.mapNotNull { parseVideoRenderer(it) }
            .filter { !it.isShorts }
            .distinctBy { it.videoId }
    }

    fun parseSuggestions(rawJsonArray: String): List<String> {
        return runCatching {
            val arr = json.parseToJsonElement(rawJsonArray).jsonArray
            val list = arr.getOrNull(1) as? JsonArray ?: return emptyList()
            list.mapNotNull { it.jsonPrimitive.contentOrNull }.filter { it.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    private fun parseVideoRenderer(obj: JsonObject): VideoItem? {
        val videoId = obj["videoId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val navUrl = obj["navigationEndpoint"]?.jsonObject
            ?.get("commandMetadata")?.jsonObject
            ?.get("webCommandMetadata")?.jsonObject
            ?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
        if (navUrl.contains("/shorts/")) return null

        val title = extractText(obj["title"]).ifBlank { return null }
        val byline = obj["ownerText"] ?: obj["shortBylineText"] ?: obj["longBylineText"]
        val channelName = extractText(byline).ifBlank { "YouTube Channel" }
        val browseChannelId = findFirstStringByKey(byline, "browseId").orEmpty()
        val channelUrl = if (browseChannelId.startsWith("UC")) {
            "https://www.youtube.com/channel/$browseChannelId"
        } else ""
        val thumb = extractBestThumbnail(obj["thumbnail"])
            .ifBlank { "https://i.ytimg.com/vi/$videoId/hqdefault.jpg" }
        val avatar = extractBestThumbnail(
            obj["channelThumbnailSupportedRenderers"]?.jsonObject
                ?.get("channelThumbnailWithLinkRenderer")?.jsonObject
                ?.get("thumbnail")
        )
        val lengthText = extractText(obj["lengthText"])
            .ifBlank { extractLengthFromOverlay(obj["thumbnailOverlays"]) }
        val durationSec = parseDurationSeconds(lengthText)
        val viewText = extractText(obj["viewCountText"] ?: obj["shortViewCountText"])
        val views = parseCompactNumber(viewText)
        val published = extractText(obj["publishedTimeText"])
        val isLive = lengthText.equals("LIVE", ignoreCase = true) ||
            extractText(obj["badges"]).contains("LIVE", ignoreCase = true) ||
            obj["thumbnailOverlays"]?.toString()?.contains("\"style\":\"LIVE\"") == true

        return VideoItem(
            videoId = videoId,
            url = "https://www.youtube.com/watch?v=$videoId",
            title = title,
            channelName = channelName,
            channelId = browseChannelId,
            channelUrl = channelUrl,
            channelAvatarUrl = avatar,
            thumbnailUrl = thumb,
            durationSeconds = durationSec,
            viewCount = views,
            uploadDateText = published,
            isLive = isLive,
            isShorts = false
        )
    }

    private fun parseChannelRenderer(obj: JsonObject): ChannelSummary? {
        val channelId = obj["channelId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null
        val name = extractText(obj["title"]).ifBlank { "Channel" }
        val avatar = extractBestThumbnail(obj["thumbnail"])
        val subCount = parseCompactNumber(extractText(obj["videoCountText"] ?: obj["subscriberCountText"]))
        val desc = extractText(obj["descriptionSnippet"])
        val verified = obj["ownerBadges"]?.toString()?.contains("VERIFIED", ignoreCase = true) == true
        return ChannelSummary(
            channelId = channelId,
            url = "https://www.youtube.com/channel/$channelId",
            name = name,
            avatarUrl = avatar,
            subscriberCount = subCount,
            description = desc,
            isVerified = verified
        )
    }

    private fun parsePlaylistRenderer(obj: JsonObject): PlaylistSummary? {
        val playlistId = obj["playlistId"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            ?: return null
        val title = extractText(obj["title"]).ifBlank { "Playlist" }
        val uploader = extractText(obj["shortBylineText"] ?: obj["longBylineText"])
        val thumb = extractBestThumbnail(obj["thumbnails"]?.jsonArray?.firstOrNull() ?: obj["thumbnail"])
        val count = obj["videoCount"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
            ?: extractText(obj["videoCountText"]).filter { it.isDigit() }.toLongOrNull() ?: 0L
        return PlaylistSummary(
            id = playlistId,
            url = "https://www.youtube.com/playlist?list=$playlistId",
            title = title,
            uploaderName = uploader,
            thumbnailUrl = thumb,
            streamCount = count,
            isLocal = false
        )
    }

    private fun extractLengthFromOverlay(overlaysEl: JsonElement?): String {
        val arr = overlaysEl as? JsonArray ?: return ""
        for (el in arr) {
            val status = (el as? JsonObject)?.get("thumbnailOverlayTimeStatusRenderer")?.jsonObject
            if (status != null) {
                val t = extractText(status["text"])
                if (t.isNotBlank()) return t
            }
        }
        return ""
    }

    private fun extractLastContinuationToken(element: JsonElement): String? {
        val contItems = mutableListOf<JsonObject>()
        collectByKeys(element, setOf("continuationItemRenderer"), contItems)
        for (item in contItems.asReversed()) {
            val token = findFirstStringByKey(item, "token")
            if (!token.isNullOrBlank()) return token
        }
        return null
    }

    private fun collectByKeys(element: JsonElement, keys: Set<String>, out: MutableList<JsonObject>) {
        when (element) {
            is JsonObject -> {
                element.forEach { (k, v) ->
                    if (k in keys && v is JsonObject) {
                        out.add(v)
                    } else if (k !in IGNORED_CONTAINER_KEYS) {
                        collectByKeys(v, keys, out)
                    }
                }
            }
            is JsonArray -> element.forEach { collectByKeys(it, keys, out) }
            else -> Unit
        }
    }

    private fun collectRenderersWithType(
        element: JsonElement,
        keys: Set<String>,
        out: MutableList<Pair<String, JsonObject>>
    ) {
        when (element) {
            is JsonObject -> {
                element.forEach { (k, v) ->
                    if (k in keys && v is JsonObject) {
                        out.add(k to v)
                    } else if (k !in IGNORED_CONTAINER_KEYS) {
                        collectRenderersWithType(v, keys, out)
                    }
                }
            }
            is JsonArray -> element.forEach { collectRenderersWithType(it, keys, out) }
            else -> Unit
        }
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

    private fun findTextMatching(el: JsonElement?, needle: String): String {
        if (el == null) return ""
        return when (el) {
            is JsonObject -> {
                val txt = el["content"]?.jsonPrimitive?.contentOrNull
                if (txt != null && txt.contains(needle, ignoreCase = true)) return txt
                el.values.firstNotNullOfOrNull { child ->
                    findTextMatching(child, needle).takeIf { it.isNotBlank() }
                }.orEmpty()
            }
            is JsonArray -> el.firstNotNullOfOrNull { child ->
                findTextMatching(child, needle).takeIf { it.isNotBlank() }
            }.orEmpty()
            else -> ""
        }
    }

    private fun findBestThumbnailInElement(el: JsonElement?): String {
        if (el == null) return ""
        val urls = mutableListOf<String>()
        collectThumbnailUrls(el, urls)
        return urls.lastOrNull().orEmpty()
    }

    private fun collectThumbnailUrls(el: JsonElement, out: MutableList<String>) {
        when (el) {
            is JsonObject -> {
                el["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("http") || it.startsWith("//") }?.let {
                    out.add(if (it.startsWith("//")) "https:$it" else it)
                }
                el.values.forEach { collectThumbnailUrls(it, out) }
            }
            is JsonArray -> el.forEach { collectThumbnailUrls(it, out) }
            else -> Unit
        }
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

    private fun extractChannelIdFromUrl(url: String): String {
        return url.substringAfter("/channel/", "").substringBefore('/').substringBefore('?')
            .ifBlank { url }
    }

    fun parseDurationSeconds(text: String): Long {
        val parts = text.trim().split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            2 -> parts[0] * 60L + parts[1]
            1 -> parts[0]
            else -> 0L
        }
    }

    fun parseCompactNumber(text: String): Long {
        val cleaned = text.lowercase()
            .replace("subscribers", "")
            .replace("subscriber", "")
            .replace("views", "")
            .replace("view", "")
            .replace(",", "")
            .trim()
        val match = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*([kmb])?").find(cleaned) ?: return -1L
        val num = match.groupValues[1].toDoubleOrNull() ?: return -1L
        return when (match.groupValues[2]) {
            "k" -> (num * 1_000).toLong()
            "m" -> (num * 1_000_000).toLong()
            "b" -> (num * 1_000_000_000).toLong()
            else -> num.toLong()
        }
    }

    private val IGNORED_CONTAINER_KEYS = setOf("reelShelfRenderer", "richShelfRenderer")
}
