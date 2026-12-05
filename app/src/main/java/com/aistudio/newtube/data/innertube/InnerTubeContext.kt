package com.aistudio.newtube.data.innertube

import com.aistudio.newtube.data.network.OkHttpDownloader
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * SmartTube-inspired InnerTube client definitions and HTTP transport wrapper.
 * Supports multi-client fallback (ANDROID_VR -> IOS -> TVHTML5_SIMPLY -> ANDROID -> WEB)
 * over the unified OkHttpClient + 50 MB HTTP cache.
 */
enum class InnerTubeClientProfile(
    val clientName: String,
    val clientVersion: String,
    val clientIdHeader: String,
    val userAgent: String,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val osName: String? = null,
    val osVersion: String? = null,
    val androidSdkVersion: Int? = null,
    val thirdPartyEmbedUrl: String? = null
) {
    ANDROID_VR(
        clientName = "ANDROID_VR",
        clientVersion = "1.60.19",
        clientIdHeader = "28",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
        deviceMake = "Oculus",
        deviceModel = "Quest 3",
        osName = "Android",
        osVersion = "12",
        androidSdkVersion = 32
    ),
    IOS(
        clientName = "IOS",
        clientVersion = "20.10.4",
        clientIdHeader = "5",
        userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        deviceMake = "Apple",
        deviceModel = "iPhone16,2",
        osName = "iPhone",
        osVersion = "18.3.2.22D82"
    ),
    TVHTML5_SIMPLY(
        clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
        clientVersion = "2.0",
        clientIdHeader = "85",
        userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
        thirdPartyEmbedUrl = "https://www.youtube.com/"
    ),
    ANDROID(
        clientName = "ANDROID",
        clientVersion = "20.10.38",
        clientIdHeader = "3",
        userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14; en_US) gzip",
        osName = "Android",
        osVersion = "14",
        androidSdkVersion = 34
    ),
    WEB(
        clientName = "WEB",
        clientVersion = "2.20250312.01.00",
        clientIdHeader = "1",
        userAgent = OkHttpDownloader.USER_AGENT,
        osName = "Windows",
        osVersion = "10.0"
    )
}

class InnerTubeGateway(
    private val downloader: OkHttpDownloader
) {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val client: OkHttpClient
        get() = downloader.okHttpClient

    fun buildContextJson(
        profile: InnerTubeClientProfile,
        languageCode: String = "en",
        countryCode: String = "US"
    ): JsonObject = buildJsonObject {
        putJsonObject("client") {
            put("clientName", profile.clientName)
            put("clientVersion", profile.clientVersion)
            put("hl", languageCode)
            put("gl", countryCode)
            profile.deviceMake?.let { put("deviceMake", it) }
            profile.deviceModel?.let { put("deviceModel", it) }
            profile.osName?.let { put("osName", it) }
            profile.osVersion?.let { put("osVersion", it) }
            profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
            if (profile == InnerTubeClientProfile.WEB) {
                put("platform", "DESKTOP")
            }
        }
        profile.thirdPartyEmbedUrl?.let { embedUrl ->
            putJsonObject("thirdParty") {
                put("embedUrl", embedUrl)
            }
        }
        putJsonObject("user") {
            put("lockedSafetyMode", false)
        }
        putJsonObject("request") {
            put("useSsl", true)
        }
    }

    fun postPlayer(
        videoId: String,
        profile: InnerTubeClientProfile,
        languageCode: String = "en",
        countryCode: String = "US"
    ): JsonObject {
        val body = buildJsonObject {
            put("context", buildContextJson(profile, languageCode, countryCode))
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
            putJsonObject("playbackContext") {
                putJsonObject("contentPlaybackContext") {
                    put("html5Preference", "HTML5_PREF_WANTS")
                }
            }
        }
        return executePost("player", profile, body)
    }

    fun postNext(
        videoId: String? = null,
        continuation: String? = null,
        profile: InnerTubeClientProfile = InnerTubeClientProfile.WEB,
        languageCode: String = "en",
        countryCode: String = "US"
    ): JsonObject {
        val body = buildJsonObject {
            put("context", buildContextJson(profile, languageCode, countryCode))
            if (!continuation.isNullOrBlank()) {
                put("continuation", continuation)
            } else if (!videoId.isNullOrBlank()) {
                put("videoId", videoId)
            }
        }
        return executePost("next", profile, body)
    }

    fun postSearch(
        query: String,
        params: String? = null,
        continuation: String? = null,
        languageCode: String = "en",
        countryCode: String = "US"
    ): JsonObject {
        val profile = InnerTubeClientProfile.WEB
        val body = buildJsonObject {
            put("context", buildContextJson(profile, languageCode, countryCode))
            if (!continuation.isNullOrBlank()) {
                put("continuation", continuation)
            } else {
                put("query", query)
                if (!params.isNullOrBlank()) {
                    put("params", params)
                }
            }
        }
        return executePost("search", profile, body)
    }

    fun postBrowse(
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null,
        profile: InnerTubeClientProfile = InnerTubeClientProfile.WEB,
        languageCode: String = "en",
        countryCode: String = "US"
    ): JsonObject {
        val body = buildJsonObject {
            put("context", buildContextJson(profile, languageCode, countryCode))
            if (!continuation.isNullOrBlank()) {
                put("continuation", continuation)
            } else {
                if (!browseId.isNullOrBlank()) put("browseId", browseId)
                if (!params.isNullOrBlank()) put("params", params)
            }
        }
        return executePost("browse", profile, body)
    }

    fun resolveBrowseIdFromUrl(
        url: String,
        languageCode: String = "en",
        countryCode: String = "US"
    ): String? {
        return runCatching {
            val body = buildJsonObject {
                put("context", buildContextJson(InnerTubeClientProfile.WEB, languageCode, countryCode))
                put("url", url)
            }
            val resp = executePost("navigation/resolve_url", InnerTubeClientProfile.WEB, body)
            resp["endpoint"]?.jsonObject
                ?.get("browseEndpoint")?.jsonObject
                ?.get("browseId")?.jsonPrimitive?.contentOrNull
        }.getOrNull()
    }

    fun getText(url: String, userAgent: String = OkHttpDownloader.USER_AGENT): String {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} for $url")
            }
            return resp.body?.string().orEmpty()
        }
    }

    private fun executePost(
        endpoint: String,
        profile: InnerTubeClientProfile,
        body: JsonObject
    ): JsonObject {
        val url = "https://www.youtube.com/youtubei/v1/$endpoint?prettyPrint=false"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", profile.userAgent)
            .header("X-YouTube-Client-Name", profile.clientIdHeader)
            .header("X-YouTube-Client-Version", profile.clientVersion)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/")
            .post(body.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("InnerTube /$endpoint failed (HTTP ${resp.code})")
            }
            return json.parseToJsonElement(raw).jsonObject
        }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
