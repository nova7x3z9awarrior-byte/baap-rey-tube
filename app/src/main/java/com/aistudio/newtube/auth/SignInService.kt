package com.aistudio.newtube.auth

import android.net.Uri
import android.os.Build
import com.aistudio.newtube.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

enum class AuthEndpointFlavor {
    GOOGLE_PKCE,
    GOOGLE_OAUTH,
    YOUTUBE_TV
}

data class OAuthClientCredentials(
    val clientId: String,
    val clientSecret: String = "",
    val source: String = "custom"
) {
    val supportsDeviceFlow: Boolean
        get() = clientId.isNotBlank() && clientSecret.isNotBlank()

    val supportsPkceFlow: Boolean
        get() = clientId.isNotBlank() && clientSecret.isBlank()
}

data class PkcePair(
    val codeVerifier: String,
    val codeChallenge: String,
    val state: String
)

@Serializable
data class DeviceCodeResponse(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_url") val verificationUrl: String = "",
    @SerialName("expires_in") val expiresInSeconds: Int = 1800,
    @SerialName("interval") val intervalSeconds: Int = 5,
    val authFlavor: String = AuthEndpointFlavor.GOOGLE_OAUTH.name
)

@Serializable
data class OAuthTokenResponse(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_in") val expiresInSeconds: Long = 3600L,
    @SerialName("token_type") val tokenType: String = "Bearer",
    val error: String? = null,
    @SerialName("error_description") val errorDescription: String? = null
)

sealed class TokenPollOutcome {
    data class Authorized(val tokens: OAuthTokenResponse) : TokenPollOutcome()
    data object Pending : TokenPollOutcome()
    data object SlowDown : TokenPollOutcome()
    data object Denied : TokenPollOutcome()
    data object Expired : TokenPollOutcome()
    data class Failed(val message: String) : TokenPollOutcome()
}

data class YouTubeProfileInfo(
    val accountId: String,
    val channelName: String,
    val handle: String,
    val avatarUrl: String
)

/**
 * Clean YouTube / Google OAuth 2.0 authentication service without scraped or embedded secrets:
 * - If a public OAuth Client ID (no secret) is configured, runs OAuth 2.0 PKCE (S256) via Custom Tabs.
 * - If a TV/Limited-Input Client ID + Secret is configured (via Secrets or user dialog), runs
 *   OAuth 2.0 Device Code authorization + token polling.
 */
class SignInService(
    private val httpClient: OkHttpClient,
    private val sessionStore: AccountSessionStore
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun resolveExplicitCredentials(): OAuthClientCredentials? {
        val buildId = BuildConfig.YOUTUBE_OAUTH_CLIENT_ID.trim()
        val buildSecret = BuildConfig.YOUTUBE_OAUTH_CLIENT_SECRET.trim()
        if (buildId.isNotEmpty()) {
            return OAuthClientCredentials(
                clientId = buildId,
                clientSecret = buildSecret,
                source = "build_config"
            )
        }
        val snap = sessionStore.loadSnapshot()
        val storedId = snap.customClientId.trim()
        val storedSecret = snap.customClientSecret.trim()
        if (storedId.isNotEmpty()) {
            return OAuthClientCredentials(
                clientId = storedId,
                clientSecret = storedSecret,
                source = "custom_override"
            )
        }
        return null
    }

    fun buildPkceAuthorizationUrl(
        clientId: String,
        redirectUri: String,
        pkce: PkcePair
    ): String {
        return Uri.parse(GOOGLE_AUTH_ENDPOINT).buildUpon()
            .appendQueryParameter("client_id", clientId.trim())
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", YOUTUBE_SCOPE)
            .appendQueryParameter("code_challenge", pkce.codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", pkce.state)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()
            .toString()
    }

    suspend fun exchangePkceAuthorizationCode(
        clientId: String,
        authorizationCode: String,
        codeVerifier: String,
        redirectUri: String
    ): Result<OAuthTokenResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val form = buildPkceExchangeForm(
                clientId = clientId,
                authorizationCode = authorizationCode,
                codeVerifier = codeVerifier,
                redirectUri = redirectUri
            )
            val req = Request.Builder()
                .url(GOOGLE_TOKEN_ENDPOINT)
                .post(form)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val parsed = json.decodeFromString<OAuthTokenResponse>(raw)
                if (!resp.isSuccessful || parsed.accessToken.isBlank()) {
                    error(parsed.errorDescription ?: parsed.error ?: "Authorization failed (HTTP ${resp.code})")
                }
                parsed
            }
        }
    }

    suspend fun requestDeviceCode(credentials: OAuthClientCredentials): Result<DeviceCodeResponse> =
        withContext(Dispatchers.IO) {
            if (!credentials.supportsDeviceFlow) {
                return@withContext Result.failure(
                    IllegalStateException("Device-code sign-in requires both a Client ID and Client Secret.")
                )
            }
            val deviceId = sessionStore.getOrCreateDeviceId()
            val deviceModel = "ytlr::${Build.MANUFACTURER}_${Build.MODEL}".take(64)

            val googleResult = postDeviceCode(
                endpoint = GOOGLE_DEVICE_CODE_ENDPOINT,
                form = FormBody.Builder()
                    .add("client_id", credentials.clientId)
                    .add("scope", YOUTUBE_SCOPE)
                    .build(),
                flavor = AuthEndpointFlavor.GOOGLE_OAUTH
            )
            if (googleResult.isSuccess) return@withContext googleResult

            postDeviceCode(
                endpoint = YOUTUBE_DEVICE_CODE_ENDPOINT,
                form = FormBody.Builder()
                    .add("client_id", credentials.clientId)
                    .add("scope", YOUTUBE_TV_SCOPE)
                    .add("device_id", deviceId)
                    .add("device_model", deviceModel)
                    .build(),
                flavor = AuthEndpointFlavor.YOUTUBE_TV
            )
        }

    private fun postDeviceCode(
        endpoint: String,
        form: FormBody,
        flavor: AuthEndpointFlavor
    ): Result<DeviceCodeResponse> = runCatching {
        val req = Request.Builder()
            .url(endpoint)
            .post(form)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val parsedErr = runCatching { json.decodeFromString<OAuthTokenResponse>(raw) }.getOrNull()
                error(parsedErr?.errorDescription ?: parsedErr?.error ?: "Device code request failed (HTTP ${resp.code})")
            }
            val decoded = json.decodeFromString<DeviceCodeResponse>(raw)
            val normalizedUrl = decoded.verificationUrl.ifBlank { GOOGLE_DEVICE_ACTIVATE_URL }
            decoded.copy(
                verificationUrl = normalizedUrl,
                authFlavor = flavor.name
            )
        }
    }

    suspend fun pollDeviceToken(
        credentials: OAuthClientCredentials,
        deviceCode: String,
        authFlavor: AuthEndpointFlavor = AuthEndpointFlavor.GOOGLE_OAUTH
    ): TokenPollOutcome = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint = when (authFlavor) {
                AuthEndpointFlavor.YOUTUBE_TV -> YOUTUBE_TOKEN_ENDPOINT
                AuthEndpointFlavor.GOOGLE_OAUTH, AuthEndpointFlavor.GOOGLE_PKCE -> GOOGLE_TOKEN_ENDPOINT
            }
            val form = buildTokenPollForm(credentials, deviceCode, authFlavor)
            val req = Request.Builder()
                .url(endpoint)
                .post(form)
                .build()

            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val parsed = json.decodeFromString<OAuthTokenResponse>(raw)
                when {
                    resp.isSuccessful && parsed.accessToken.isNotBlank() -> TokenPollOutcome.Authorized(parsed)
                    parsed.error == "authorization_pending" -> TokenPollOutcome.Pending
                    parsed.error == "slow_down" -> TokenPollOutcome.SlowDown
                    parsed.error == "access_denied" -> TokenPollOutcome.Denied
                    parsed.error == "expired_token" -> TokenPollOutcome.Expired
                    else -> TokenPollOutcome.Failed(parsed.errorDescription ?: parsed.error ?: "HTTP ${resp.code}")
                }
            }
        }.getOrElse { err ->
            TokenPollOutcome.Failed(err.message ?: "Network error while checking sign-in status")
        }
    }

    internal fun buildPkceExchangeForm(
        clientId: String,
        authorizationCode: String,
        codeVerifier: String,
        redirectUri: String
    ): FormBody {
        return FormBody.Builder()
            .add("client_id", clientId.trim())
            .add("code", authorizationCode)
            .add("code_verifier", codeVerifier)
            .add("redirect_uri", redirectUri)
            .add("grant_type", "authorization_code")
            .build()
    }

    internal fun buildTokenPollForm(
        credentials: OAuthClientCredentials,
        deviceCode: String,
        authFlavor: AuthEndpointFlavor
    ): FormBody {
        val (grantType, codeParamName) = when (authFlavor) {
            AuthEndpointFlavor.YOUTUBE_TV -> YOUTUBE_DEVICE_GRANT_TYPE to "code"
            AuthEndpointFlavor.GOOGLE_OAUTH, AuthEndpointFlavor.GOOGLE_PKCE -> GOOGLE_DEVICE_GRANT_TYPE to "device_code"
        }
        return FormBody.Builder().apply {
            add("client_id", credentials.clientId)
            if (credentials.clientSecret.isNotBlank()) {
                add("client_secret", credentials.clientSecret)
            }
            add(codeParamName, deviceCode)
            add("grant_type", grantType)
        }.build()
    }

    internal fun buildRefreshForm(
        credentials: OAuthClientCredentials,
        refreshToken: String
    ): FormBody {
        return FormBody.Builder().apply {
            add("client_id", credentials.clientId)
            if (credentials.clientSecret.isNotBlank()) {
                add("client_secret", credentials.clientSecret)
            }
            add("refresh_token", refreshToken)
            add("grant_type", "refresh_token")
        }.build()
    }

    suspend fun refreshAccessToken(
        credentials: OAuthClientCredentials,
        refreshToken: String,
        authFlavor: AuthEndpointFlavor = AuthEndpointFlavor.GOOGLE_OAUTH
    ): Result<OAuthTokenResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint = when (authFlavor) {
                AuthEndpointFlavor.YOUTUBE_TV -> YOUTUBE_TOKEN_ENDPOINT
                AuthEndpointFlavor.GOOGLE_OAUTH, AuthEndpointFlavor.GOOGLE_PKCE -> GOOGLE_TOKEN_ENDPOINT
            }
            val form = buildRefreshForm(credentials, refreshToken)
            val req = Request.Builder()
                .url(endpoint)
                .post(form)
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                val parsed = json.decodeFromString<OAuthTokenResponse>(raw)
                if (!resp.isSuccessful || parsed.accessToken.isBlank()) {
                    error(parsed.errorDescription ?: parsed.error ?: "Token refresh failed (HTTP ${resp.code})")
                }
                parsed
            }
        }
    }

    suspend fun fetchYouTubeProfile(accessToken: String): YouTubeProfileInfo = withContext(Dispatchers.IO) {
        runCatching {
            val bodyJson = """
                {
                  "context": {
                    "client": {
                      "clientName": "WEB",
                      "clientVersion": "2.20250312.01.00",
                      "hl": "en",
                      "gl": "US"
                    }
                  }
                }
            """.trimIndent()
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/account/accounts_list")
                .header("Authorization", "Bearer $accessToken")
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Profile HTTP ${resp.code}")
                val root = json.parseToJsonElement(raw).jsonObject
                extractProfileFromAccountsList(root)
            }
        }.getOrElse {
            YouTubeProfileInfo(
                accountId = "yt_${accessToken.hashCode().toUInt()}",
                channelName = "YouTube Account",
                handle = "",
                avatarUrl = ""
            )
        }
    }

    private fun extractProfileFromAccountsList(root: JsonObject): YouTubeProfileInfo {
        val accountItems = mutableListOf<JsonObject>()
        collectObjectsByKey(root, "accountItemRenderer", accountItems)
        val first = accountItems.firstOrNull()
        val name = first?.get("accountName")?.jsonObject?.let { textFromRuns(it) }
            ?.takeIf { it.isNotBlank() } ?: "YouTube Account"
        val handle = first?.get("channelHandle")?.jsonObject?.let { textFromRuns(it) }.orEmpty()
        val avatar = first?.get("accountPhoto")?.jsonObject
            ?.get("thumbnails")?.jsonArray
            ?.lastOrNull()?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull.orEmpty()
        val pageId = first?.get("serviceEndpoint")?.jsonObject
            ?.toString()?.let { s ->
                Regex("\"obfuscatedGaiaId\":\"([^\"]+)\"").find(s)?.groupValues?.getOrNull(1)
            }.orEmpty()
        val accountId = pageId.ifBlank { handle.ifBlank { name } }
        return YouTubeProfileInfo(
            accountId = accountId,
            channelName = name,
            handle = handle,
            avatarUrl = avatar
        )
    }

    private fun textFromRuns(obj: JsonObject): String {
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return ""
        return runs.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.contentOrNull }.joinToString("")
    }

    private fun collectObjectsByKey(element: Any, targetKey: String, out: MutableList<JsonObject>) {
        when (element) {
            is JsonObject -> {
                element.forEach { (k, v) ->
                    if (k == targetKey && v is JsonObject) {
                        out.add(v)
                    } else {
                        collectObjectsByKey(v, targetKey, out)
                    }
                }
            }
            is JsonArray -> element.forEach { collectObjectsByKey(it, targetKey, out) }
        }
    }

    companion object {
        const val GOOGLE_DEVICE_ACTIVATE_URL = "https://www.google.com/device"
        const val YT_QR_ACTIVATE_PREFIX = "https://youtube.com/qr/activate/"

        private const val GOOGLE_AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val GOOGLE_DEVICE_CODE_ENDPOINT = "https://oauth2.googleapis.com/device/code"
        private const val GOOGLE_TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
        private const val GOOGLE_DEVICE_GRANT_TYPE = "urn:ietf:params:oauth:grant-type:device_code"
        private const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube"

        private const val YOUTUBE_DEVICE_CODE_ENDPOINT = "https://www.youtube.com/o/oauth2/device/code"
        private const val YOUTUBE_TOKEN_ENDPOINT = "https://www.youtube.com/o/oauth2/token"
        private const val YOUTUBE_DEVICE_GRANT_TYPE = "http://oauth.net/grant_type/device/1.0"
        private const val YOUTUBE_TV_SCOPE =
            "http://gdata.youtube.com https://www.googleapis.com/auth/youtube"

        fun generatePkcePair(): PkcePair {
            val rng = SecureRandom()
            val verifierBytes = ByteArray(48)
            rng.nextBytes(verifierBytes)
            val encoder = Base64.getUrlEncoder().withoutPadding()
            val codeVerifier = encoder.encodeToString(verifierBytes)

            val stateBytes = ByteArray(24)
            rng.nextBytes(stateBytes)
            val state = encoder.encodeToString(stateBytes)

            val challengeDigest = MessageDigest.getInstance("SHA-256")
                .digest(codeVerifier.toByteArray(Charsets.US_ASCII))
            val codeChallenge = encoder.encodeToString(challengeDigest)

            return PkcePair(
                codeVerifier = codeVerifier,
                codeChallenge = codeChallenge,
                state = state
            )
        }
    }
}
