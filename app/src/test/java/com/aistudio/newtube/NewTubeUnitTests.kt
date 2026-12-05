package com.aistudio.newtube

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.aistudio.newtube.auth.AccountSession
import com.aistudio.newtube.auth.AccountSessionStore
import com.aistudio.newtube.auth.AuthEndpointFlavor
import com.aistudio.newtube.auth.OAuthClientCredentials
import com.aistudio.newtube.auth.PendingDeviceAuth
import com.aistudio.newtube.auth.SignInService
import com.aistudio.newtube.data.cache.MediaCacheManager
import com.aistudio.newtube.data.extractor.CodecCompatibility
import com.aistudio.newtube.data.extractor.YouTubeRepository
import com.aistudio.newtube.data.innertube.DashManifestBuilder
import com.aistudio.newtube.data.innertube.InnerTubeParser
import com.aistudio.newtube.data.local.FeedCacheStore
import com.aistudio.newtube.data.local.NewTubeDatabase
import com.aistudio.newtube.data.local.PlaylistEntity
import com.aistudio.newtube.data.local.PlaylistVideoEntity
import com.aistudio.newtube.data.local.SubscriptionEntity
import com.aistudio.newtube.data.local.WatchHistoryEntity
import com.aistudio.newtube.data.network.BandwidthMonitor
import com.aistudio.newtube.data.network.MediaTransportManager
import com.aistudio.newtube.data.network.OkHttpDownloader
import com.aistudio.newtube.data.network.TransportFailureCategory
import com.aistudio.newtube.data.network.TransportKind
import com.aistudio.newtube.data.preferences.SettingsDataStore
import com.aistudio.newtube.domain.model.AudioStreamOption
import com.aistudio.newtube.domain.model.SearchResultItem
import com.aistudio.newtube.domain.model.StreamDetails
import com.aistudio.newtube.domain.model.ThemeMode
import com.aistudio.newtube.domain.model.VideoItem
import com.aistudio.newtube.domain.model.VideoStreamOption
import com.aistudio.newtube.downloads.DownloadRepository
import com.aistudio.newtube.downloads.DownloadStorage
import com.aistudio.newtube.downloads.MediaMuxerHelper
import com.aistudio.newtube.player.Media3NextPreloader
import com.aistudio.newtube.player.SystemPipBridge
import com.aistudio.newtube.ui.utils.Formatters
import com.aistudio.newtube.ui.viewmodels.HomeCategory
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NewTubeUnitTests {

    private lateinit var context: Context
    private lateinit var database: NewTubeDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, NewTubeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun `formatters output expected human readable values`() {
        assertEquals("1:05", Formatters.formatDuration(65))
        assertEquals("1:01:05", Formatters.formatDuration(3665))
        assertEquals("1.5M views", Formatters.formatViews(1_500_000))
        assertEquals("2.4K views", Formatters.formatViews(2_400))
        assertEquals("1.25M subscribers", Formatters.formatSubscribers(1_250_000))
        assertEquals("2.0 MB", Formatters.formatFileSize(2L * 1024L * 1024L))
        assertEquals("1m 30s left", Formatters.formatEta(90))
    }

    @Test
    fun `youtube repository extracts video IDs from watch short and shorts URLs`() {
        assertEquals(
            "dQw4w9WgXcQ",
            YouTubeRepository.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        )
        assertEquals(
            "dQw4w9WgXcQ",
            YouTubeRepository.extractVideoId("https://youtu.be/dQw4w9WgXcQ?t=42")
        )
        assertEquals(
            "abc123XYZ99",
            YouTubeRepository.extractVideoId("https://youtube.com/shorts/abc123XYZ99")
        )
        assertEquals(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            YouTubeRepository.normalizeVideoUrl("dQw4w9WgXcQ")
        )
    }

    @Test
    fun `codec compatibility normalizes standard codecs`() {
        assertEquals("video/avc", CodecCompatibility.normalizeMimeType("avc1.64002a", "video/mp4"))
        assertEquals("video/x-vnd.on2.vp9", CodecCompatibility.normalizeMimeType("vp09.00.41.08", "video/webm"))
        assertEquals("video/hevc", CodecCompatibility.normalizeMimeType("hev1.1.6.L120", "video/mp4"))
        assertEquals("video/av01", CodecCompatibility.normalizeMimeType("av01.0.08M.08", "video/mp4"))
    }

    @Test
    fun `home categories contain Home and exclude Trending and Shorts`() {
        val labels = HomeCategory.entries.map { it.label }
        assertTrue(labels.contains("Home"))
        assertEquals(listOf("Home", "Subs", "Music", "Live"), labels)
        assertFalse(labels.any { it.equals("Trending", ignoreCase = true) })
        assertFalse(labels.any { it.equals("Shorts", ignoreCase = true) })
    }

    @Test
    fun `download storage targets Suii-Tubee public directories and resolves mime types`() {
        assertEquals("Movies/Suii-Tubee/", DownloadStorage.getPublicFolderDisplayLabel(isAudioOnly = false))
        assertEquals("Music/Suii-Tubee/", DownloadStorage.getPublicFolderDisplayLabel(isAudioOnly = true))
        assertEquals("video/mp4" to "mp4", DownloadStorage.resolveMimeAndExtension("MPEG_4", isAudioOnly = false))
        assertEquals("audio/mp4" to "m4a", DownloadStorage.resolveMimeAndExtension("M4A", isAudioOnly = true))
        assertEquals("video/webm" to "webm", DownloadStorage.resolveMimeAndExtension("WEBM", isAudioOnly = false))
    }

    @Test
    fun `media muxer helper pairs mux-compatible video and audio streams`() {
        val avc1080 = VideoStreamOption(
            id = "137", url = "https://example.com/v1080", resolution = "1080p",
            height = 1080, fps = 30, codecLabel = "avc1.640028", mimeType = "video/mp4",
            formatName = "MPEG_4", bitrate = 2_000_000, isVideoOnly = true
        )
        val vp91080 = VideoStreamOption(
            id = "248", url = "https://example.com/vp9", resolution = "1080p",
            height = 1080, fps = 30, codecLabel = "vp9", mimeType = "video/webm",
            formatName = "WEBM", bitrate = 1_800_000, isVideoOnly = true
        )
        val aacAudio = AudioStreamOption(
            id = "140", url = "https://example.com/a140", codecLabel = "mp4a.40.2",
            formatName = "M4A", bitrate = 128
        )
        val opusAudio = AudioStreamOption(
            id = "251", url = "https://example.com/a251", codecLabel = "opus",
            formatName = "WEBM", bitrate = 160
        )
        val details = StreamDetails(
            videoId = "abc", url = "https://youtube.com/watch?v=abc", title = "Test",
            description = "", channelName = "Ch", channelId = "c1", channelUrl = "",
            channelAvatarUrl = "", subscriberCount = 0, thumbnailUrl = "", viewCount = 100,
            likeCount = 10, uploadDateText = "", durationSeconds = 120, isLive = false, isShorts = false,
            videoOnlyStreams = listOf(vp91080, avc1080),
            audioStreams = listOf(opusAudio, aacAudio)
        )

        val pickedVideo = MediaMuxerHelper.selectBestDownloadableVideo(
            details.videoOnlyStreams + details.muxedStreams,
            details.audioStreams,
            1080
        )
        assertNotNull(pickedVideo)
        assertEquals("137", pickedVideo?.id)

        val pairedAudio = MediaMuxerHelper.selectCompatibleAudioForVideo(pickedVideo!!, details.audioStreams)
        assertNotNull(pairedAudio)
        assertEquals("140", pairedAudio?.id)
    }

    @Test
    fun `account session store persists pending auth and enforces strict non-robolectric keystore security`() {
        val store = AccountSessionStore(context)
        val acc = AccountSession(
            accountId = "acct_1",
            channelName = "Test Creator",
            handle = "@testcreator",
            avatarUrl = "",
            accessToken = "ya29.token",
            refreshToken = "1//refresh",
            expiresAtEpochMs = System.currentTimeMillis() + 3_600_000L
        )
        val pending = PendingDeviceAuth(
            deviceCode = "dev_code_xyz",
            userCode = "ABCD-EFGH",
            verificationUrl = "https://yt.be/activate",
            qrActivationUrl = "https://youtube.com/qr/activate/ABCD-EFGH",
            clientId = "client_1",
            clientSecret = "secret_1",
            authFlavor = AuthEndpointFlavor.YOUTUBE_TV.name,
            expiresAtEpochMs = System.currentTimeMillis() + 600_000L,
            intervalSeconds = 5
        )
        store.saveSnapshot(
            com.aistudio.newtube.auth.AccountStoreSnapshot(
                accounts = listOf(acc),
                activeAccountId = acc.accountId
            )
        )
        store.savePendingDeviceAuth(pending)

        val loaded = store.loadSnapshot()
        assertEquals(acc.accountId, loaded.activeAccountId)
        assertEquals("Test Creator", loaded.accounts.first().channelName)
        assertEquals("ABCD-EFGH", store.loadPendingDeviceAuth()?.userCode)

        val deviceId1 = store.getOrCreateDeviceId()
        val deviceId2 = store.getOrCreateDeviceId()
        assertTrue(deviceId1.isNotBlank())
        assertEquals(deviceId1, deviceId2)

        // Outside Robolectric, Keystore unavailability must throw SecurityException rather than storing plaintext.
        val originalFingerprint = Build.FINGERPRINT
        try {
            ReflectionHelpers.setStaticField(Build::class.java, "FINGERPRINT", "Pixel_8_Release")
            assertThrows(SecurityException::class.java) {
                store.savePendingDeviceAuth(pending)
            }
        } finally {
            ReflectionHelpers.setStaticField(Build::class.java, "FINGERPRINT", originalFingerprint)
        }

        store.savePendingDeviceAuth(null)
        assertNull(store.loadPendingDeviceAuth())
        store.clearAll()
        assertEquals(null, store.loadSnapshot().activeAccountId)
    }

    @Test
    fun `signInService builds correct token poll forms for YouTube TV and Google OAuth`() {
        val service = SignInService(OkHttpClient(), AccountSessionStore(context))
        val creds = OAuthClientCredentials("cid_123", "csec_456", source = "tvhtml5")

        val ytForm = service.buildTokenPollForm(creds, "tv_dev_code", AuthEndpointFlavor.YOUTUBE_TV)
        val ytParams = (0 until ytForm.size).associate { ytForm.name(it) to ytForm.value(it) }
        assertEquals("tv_dev_code", ytParams["code"])
        assertEquals("http://oauth.net/grant_type/device/1.0", ytParams["grant_type"])
        assertFalse(ytParams.containsKey("device_code"))

        val googleForm = service.buildTokenPollForm(creds, "g_dev_code", AuthEndpointFlavor.GOOGLE_OAUTH)
        val googleParams = (0 until googleForm.size).associate { googleForm.name(it) to googleForm.value(it) }
        assertEquals("g_dev_code", googleParams["device_code"])
        assertEquals("urn:ietf:params:oauth:grant-type:device_code", googleParams["grant_type"])
        assertFalse(googleParams.containsKey("code"))
    }

    @Test
    fun `signInService builds PKCE pair, auth URL, and omits empty client_secret in forms`() {
        val service = SignInService(OkHttpClient(), AccountSessionStore(context))
        val pkceOnly = OAuthClientCredentials(clientId = "pkce_cid_123", clientSecret = "")
        assertTrue(pkceOnly.supportsPkceFlow)
        assertFalse(pkceOnly.supportsDeviceFlow)

        val pair1 = SignInService.generatePkcePair()
        val pair2 = SignInService.generatePkcePair()
        assertNotEquals(pair1.codeVerifier, pair2.codeVerifier)
        assertFalse(pair1.codeChallenge.contains("="))

        val authUrl = Uri.parse(
            service.buildPkceAuthorizationUrl(
                clientId = pkceOnly.clientId,
                redirectUri = "com.aistudio.newtube.xkrmpq:/oauth2redirect",
                pkce = pair1
            )
        )
        assertEquals("S256", authUrl.getQueryParameter("code_challenge_method"))
        assertEquals(pair1.codeChallenge, authUrl.getQueryParameter("code_challenge"))
        assertEquals("code", authUrl.getQueryParameter("response_type"))

        val exchangeForm = service.buildPkceExchangeForm(
            clientId = pkceOnly.clientId,
            authorizationCode = "auth_code_99",
            codeVerifier = pair1.codeVerifier,
            redirectUri = "com.aistudio.newtube.xkrmpq:/oauth2redirect"
        )
        val exchangeParams = (0 until exchangeForm.size).associate { exchangeForm.name(it) to exchangeForm.value(it) }
        assertEquals("authorization_code", exchangeParams["grant_type"])
        assertEquals(pair1.codeVerifier, exchangeParams["code_verifier"])
        assertFalse(exchangeParams.containsKey("client_secret"))

        val refreshForm = service.buildRefreshForm(pkceOnly, "1//refresh_tok")
        val refreshParams = (0 until refreshForm.size).associate { refreshForm.name(it) to refreshForm.value(it) }
        assertEquals("refresh_token", refreshParams["grant_type"])
        assertFalse(refreshParams.containsKey("client_secret"))
    }

    @Test
    fun `dashManifestBuilder builds valid base64 MPD with escaped XML and byte ranges`() {
        val v1080 = VideoStreamOption(
            id = "137",
            url = "https://rr1.googlevideo.com/videoplayback?itag=137&id=abc",
            resolution = "1080p",
            height = 1080,
            fps = 30,
            codecLabel = "avc1.640028",
            mimeType = "video/mp4",
            formatName = "MP4",
            bitrate = 2_400_000,
            isVideoOnly = true,
            width = 1920,
            initRange = "0-740",
            indexRange = "741-1500"
        )
        val a140 = AudioStreamOption(
            id = "140",
            url = "https://rr1.googlevideo.com/videoplayback?itag=140&id=abc",
            codecLabel = "mp4a.40.2",
            formatName = "M4A",
            bitrate = 128_000,
            mimeType = "audio/mp4",
            audioSampleRate = 44100,
            initRange = "0-600",
            indexRange = "601-1200"
        )
        val details = StreamDetails(
            videoId = "abc123",
            url = "https://www.youtube.com/watch?v=abc123",
            title = "DASH Test",
            description = "",
            channelName = "Channel",
            channelId = "UC1",
            channelUrl = "",
            channelAvatarUrl = "",
            subscriberCount = 100L,
            thumbnailUrl = "",
            viewCount = 1000L,
            likeCount = 50L,
            uploadDateText = "",
            durationSeconds = 180L,
            isLive = false,
            isShorts = false,
            videoOnlyStreams = listOf(v1080),
            audioStreams = listOf(a140)
        )

        val xml = DashManifestBuilder.buildMpdXml(details)
        assertNotNull(xml)
        assertTrue(xml!!.contains("mediaPresentationDuration=\"PT180S\""))
        assertTrue(xml.contains("<BaseURL>https://rr1.googlevideo.com/videoplayback?itag=137&amp;id=abc</BaseURL>"))
        assertTrue(xml.contains("<SegmentBase indexRange=\"741-1500\">"))
        assertTrue(xml.contains("<Initialization range=\"0-740\"/>"))

        val dataUri = DashManifestBuilder.buildDataUri(details)
        assertNotNull(dataUri)
        assertTrue(dataUri!!.startsWith("data:application/dash+xml;base64,"))

        assertNull(DashManifestBuilder.buildMpdXml(details.copy(isLive = true)))
        assertNull(DashManifestBuilder.buildMpdXml(details.copy(videoOnlyStreams = listOf(v1080.copy(indexRange = null)))))
    }

    @Test
    fun `innerTubeParser parses player, next, search, comments, and autocomplete cleanly`() {
        val playerJson = Json.parseToJsonElement(
            """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": {
                "videoId": "vid_123",
                "title": "InnerTube Video",
                "author": "Tech Channel",
                "channelId": "UC_TECH",
                "lengthSeconds": "245",
                "viewCount": "123456",
                "isLiveContent": false,
                "thumbnail": { "thumbnails": [{ "url": "https://i.ytimg.com/vi/vid_123/maxresdefault.jpg" }] }
              },
              "streamingData": {
                "formats": [
                  {
                    "itag": 18,
                    "url": "https://rr1.googlevideo.com/v18",
                    "mimeType": "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                    "width": 640,
                    "height": 360,
                    "fps": 30,
                    "bitrate": 500000,
                    "qualityLabel": "360p"
                  }
                ],
                "adaptiveFormats": [
                  {
                    "itag": 137,
                    "url": "https://rr1.googlevideo.com/v137",
                    "mimeType": "video/mp4; codecs=\"avc1.640028\"",
                    "width": 1920,
                    "height": 1080,
                    "fps": 60,
                    "bitrate": 2400000,
                    "qualityLabel": "1080p60",
                    "contentLength": "48000000",
                    "initRange": { "start": "0", "end": "740" },
                    "indexRange": { "start": "741", "end": "1400" }
                  },
                  {
                    "itag": 140,
                    "url": "https://rr1.googlevideo.com/a140",
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "averageBitrate": 128000,
                    "audioSampleRate": "44100",
                    "contentLength": "4000000",
                    "initRange": { "start": "0", "end": "600" },
                    "indexRange": { "start": "601", "end": "1100" }
                  }
                ]
              },
              "captions": {
                "playerCaptionsTracklistRenderer": {
                  "captionTracks": [
                    { "baseUrl": "https://www.youtube.com/api/timedtext?v=vid_123", "languageCode": "en", "name": { "simpleText": "English" } }
                  ]
                }
              }
            }
            """.trimIndent()
        ).jsonObject

        val parsedPlayer = InnerTubeParser.parsePlayer(playerJson, "fallback")
        assertEquals("OK", parsedPlayer.playabilityStatus)
        val details = parsedPlayer.details
        assertNotNull(details)
        assertEquals("InnerTube Video", details?.title)
        assertEquals(245L, details?.durationSeconds)
        assertEquals("0-740", details?.videoOnlyStreams?.first()?.initRange)
        assertEquals("741-1400", details?.videoOnlyStreams?.first()?.indexRange)
        assertEquals(44100, details?.audioStreams?.first()?.audioSampleRate)
        assertTrue(details?.subtitles?.first()?.url?.contains("fmt=vtt") == true)

        val searchJson = Json.parseToJsonElement(
            """
            {
              "contents": {
                "itemSectionRenderer": {
                  "contents": [
                    {
                      "videoRenderer": {
                        "videoId": "rel_1",
                        "title": { "runs": [{ "text": "Related Full Video" }] },
                        "ownerText": { "runs": [{ "text": "Creator A", "navigationEndpoint": { "browseEndpoint": { "browseId": "UC_A" } } }] },
                        "lengthText": { "simpleText": "12:34" },
                        "viewCountText": { "simpleText": "1.2M views" }
                      }
                    },
                    {
                      "videoRenderer": {
                        "videoId": "short_1",
                        "title": { "simpleText": "Short Clip" },
                        "navigationEndpoint": { "commandMetadata": { "webCommandMetadata": { "url": "/shorts/short_1" } } }
                      }
                    },
                    {
                      "channelRenderer": {
                        "channelId": "UC_B",
                        "title": { "simpleText": "Channel B" },
                        "subscriberCountText": { "simpleText": "500K subscribers" }
                      }
                    },
                    {
                      "continuationItemRenderer": {
                        "continuationEndpoint": { "continuationCommand": { "token": "CONT_TOKEN_1" } }
                      }
                    }
                  ]
                }
              }
            }
            """.trimIndent()
        ).jsonObject

        val searchResult = InnerTubeParser.parseSearch(searchJson)
        assertEquals(2, searchResult.items.size)
        assertTrue(searchResult.items[0] is SearchResultItem.Video)
        assertTrue(searchResult.items[1] is SearchResultItem.Channel)
        assertEquals("CONT_TOKEN_1", searchResult.nextPage)

        val suggestions = InnerTubeParser.parseSuggestions("""["kotlin",["kotlin coroutines","kotlin compose"]]""")
        assertEquals(listOf("kotlin coroutines", "kotlin compose"), suggestions)
    }

    @Test
    fun `systemPipBridge clamps extreme aspect ratios and caps actions cleanly`() {
        val ultraWide = SystemPipBridge.clampAspectRatio(5.0f)
        assertTrue(ultraWide.toFloat() in 2.30f..2.36f)

        val tallPortrait = SystemPipBridge.clampAspectRatio(0.1f)
        assertTrue(tallPortrait.toFloat() in 0.44f..0.46f)

        val invalid = SystemPipBridge.clampAspectRatio(Float.NaN)
        assertTrue(invalid.toFloat() in 1.75f..1.80f)

        val threeActions = SystemPipBridge.buildActionSpecs(isPlaying = true, maxActions = 3)
        assertEquals(listOf("Previous", "Pause", "Next"), threeActions.map { it.title })

        val oneAction = SystemPipBridge.buildActionSpecs(isPlaying = false, maxActions = 1)
        assertEquals(listOf("Play"), oneAction.map { it.title })

        assertTrue(SystemPipBridge.buildActionSpecs(isPlaying = true, maxActions = 0).isEmpty())
    }

    @Test
    fun `downloadRepository interrupted registry toggles instantaneously`() {
        val id = "vid_dl_test_1"
        DownloadRepository.clearInterrupted(id)
        assertFalse(DownloadRepository.isInterrupted(id))
        DownloadRepository.markInterrupted(id)
        assertTrue(DownloadRepository.isInterrupted(id))
        DownloadRepository.clearInterrupted(id)
        assertFalse(DownloadRepository.isInterrupted(id))
    }

    @Test
    fun `bandwidthMonitor tracks EWMA throughput, TTFB, rebuffer backoff, and metered ceilings`() {
        val monitor = BandwidthMonitor(context = null)
        monitor.recordDirectTransferSample(bytes = 2_500_000L, durationMs = 1_000L, isDownload = false)
        monitor.recordTtfbSample(72L)

        val snap1 = monitor.snapshot.value
        assertEquals(20_000_000L, snap1.smoothedBitsPerSec)
        assertEquals(72L, snap1.lastTtfbMs)
        assertEquals(1, snap1.totalSamples)
        assertEquals(1080, monitor.recommendedMaxHeight(configuredMaxHeight = 1080, isMetered = false))
        assertEquals(720, monitor.recommendedMaxHeight(configuredMaxHeight = 1080, isMetered = true))

        monitor.recordRebufferEvent()
        val snap2 = monitor.snapshot.value
        assertEquals(1, snap2.rebufferCount)
        assertTrue(snap2.smoothedBitsPerSec < snap1.smoothedBitsPerSec)
    }

    @Test
    fun `mediaTransportManager treats expired media URLs as non-penalizing and trips cooldown after repeated network errors`() {
        val downloader = OkHttpDownloader(context)
        val monitor = BandwidthMonitor(context)
        val transport = MediaTransportManager(context, downloader, monitor)
        transport.resetHealth()

        // HTTP 403/410 expired URLs must not degrade Cronet health
        transport.recordTransportFailure(
            TransportKind.CRONET,
            TransportFailureCategory.HTTP_EXPIRED_403_410,
            nowElapsedMs = 1_000L
        )
        assertEquals(0, transport.diagnostics.value.cronetFailureCount)
        assertEquals(0, transport.diagnostics.value.fallbackSwitchCount)

        // Two consecutive genuine transport errors trip fallback switch
        transport.recordTransportFailure(
            TransportKind.CRONET,
            TransportFailureCategory.NETWORK_TIMEOUT,
            nowElapsedMs = 2_000L
        )
        assertEquals(1, transport.diagnostics.value.cronetFailureCount)
        assertEquals(0, transport.diagnostics.value.fallbackSwitchCount)

        transport.recordTransportFailure(
            TransportKind.CRONET,
            TransportFailureCategory.SOCKET_DISCONNECT,
            nowElapsedMs = 3_000L
        )
        assertEquals(2, transport.diagnostics.value.cronetFailureCount)
        assertEquals(1, transport.diagnostics.value.fallbackSwitchCount)
        assertEquals(TransportKind.OKHTTP, transport.diagnostics.value.activeTransport)

        transport.resetHealth()
        assertEquals(TransportFailureCategory.NONE, transport.diagnostics.value.lastFailureCategory)
    }

    @Test
    fun `mediaCacheManager normalizes YouTube URLs across rotating signatures`() {
        val urlA = Uri.parse(
            "https://rr1---sn-4g5e6nsz.googlevideo.com/videoplayback?id=o-ABC123&itag=137&mime=video/mp4&clen=4096000&sig=SIG_ONE&expire=1700000100&ip=1.2.3.4"
        )
        val urlB = Uri.parse(
            "https://rr5---sn-99999999.googlevideo.com/videoplayback?id=o-ABC123&itag=137&mime=video/mp4&clen=4096000&sig=SIG_TWO&expire=1700099999&ip=5.6.7.8"
        )
        val urlDifferentItag = Uri.parse(
            "https://rr5---sn-99999999.googlevideo.com/videoplayback?id=o-ABC123&itag=140&mime=audio/mp4&clen=1024000&sig=SIG_TWO"
        )

        val keyA = MediaCacheManager.buildStableCacheKey(urlA)
        val keyB = MediaCacheManager.buildStableCacheKey(urlB)
        val keyAudio = MediaCacheManager.buildStableCacheKey(urlDifferentItag)

        assertTrue(keyA.startsWith("yt::"))
        assertEquals(keyA, keyB)
        assertNotEquals(keyA, keyAudio)
    }

    @Test
    fun `media3NextPreloader enforces metered and slow-link byte budgets`() {
        assertEquals(0L, Media3NextPreloader.computeByteBudget(isMetered = false, smoothedBitsPerSec = 500_000L))
        assertEquals(
            Media3NextPreloader.METERED_BYTE_BUDGET,
            Media3NextPreloader.computeByteBudget(isMetered = true, smoothedBitsPerSec = 6_000_000L)
        )
        assertEquals(
            Media3NextPreloader.UNMETERED_BYTE_BUDGET,
            Media3NextPreloader.computeByteBudget(isMetered = false, smoothedBitsPerSec = 6_000_000L)
        )
    }

    @Test
    fun `feedCacheStore persists, reads, and clears cached feed snapshots`() = runBlocking {
        val store = FeedCacheStore(context)
        store.clearAll()

        val sample = listOf(
            VideoItem(
                videoId = "vid_cached_1",
                url = "https://www.youtube.com/watch?v=vid_cached_1",
                title = "Cached Architecture Talk",
                channelName = "Android Devs",
                durationSeconds = 420L
            )
        )
        store.saveFeed("HOME", sample, updatedAtMs = 999_000L)

        val loaded = store.getFeed("HOME")
        assertNotNull(loaded)
        assertEquals(999_000L, loaded?.updatedAtMs)
        assertEquals(1, loaded?.videos?.size)
        assertEquals("vid_cached_1", loaded?.videos?.first()?.videoId)

        store.clearAll()
        assertNull(store.getFeed("HOME"))
    }

    @Test
    fun `room MIGRATION_2_3 adds resumable download verification columns`() {
        val config = SupportSQLiteOpenHelper.Configuration.builder(context)
            .name(null)
            .callback(object : SupportSQLiteOpenHelper.Callback(3) {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL(
                        """
                        CREATE TABLE downloads (
                            videoId TEXT NOT NULL PRIMARY KEY,
                            title TEXT NOT NULL,
                            isAudioOnly INTEGER NOT NULL DEFAULT 0,
                            status TEXT NOT NULL DEFAULT 'QUEUED',
                            publicContentUri TEXT,
                            mimeType TEXT NOT NULL DEFAULT 'video/mp4',
                            isVerifiedPlayable INTEGER NOT NULL DEFAULT 0
                        )
                        """.trimIndent()
                    )
                    NewTubeDatabase.MIGRATION_2_3.migrate(db)
                }

                override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                    if (oldVersion == 2 && newVersion == 3) {
                        NewTubeDatabase.MIGRATION_2_3.migrate(db)
                    }
                }
            })
            .build()

        FrameworkSQLiteOpenHelperFactory().create(config).use { helper ->
            val db = helper.writableDatabase
            db.execSQL(
                "INSERT INTO downloads (videoId, title, eTag, verifiedVideoBytes, verifiedAudioBytes) VALUES ('v1', 'Demo', '\"etag-1\"', 12345, 6789)"
            )
            db.query("SELECT eTag, verifiedVideoBytes, verifiedAudioBytes FROM downloads WHERE videoId = 'v1'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("\"etag-1\"", cursor.getString(0))
                assertEquals(12345L, cursor.getLong(1))
                assertEquals(6789L, cursor.getLong(2))
            }
        }
    }

    @Test
    fun `room database persists watch history playlists and subscriptions`() = runBlocking {
        database.ensureSystemPlaylists()
        val playlists = database.playlistDao().observePlaylists().first()
        assertTrue(playlists.any { it.systemKey == PlaylistEntity.KEY_WATCH_LATER })
        assertTrue(playlists.any { it.systemKey == PlaylistEntity.KEY_LIKED_VIDEOS })

        val watchLaterId = playlists.first { it.systemKey == PlaylistEntity.KEY_WATCH_LATER }.id
        database.playlistDao().upsertVideo(
            PlaylistVideoEntity(
                playlistId = watchLaterId,
                videoId = "vid_1",
                url = "https://www.youtube.com/watch?v=vid_1",
                title = "Sample Video",
                channelName = "Sample Channel",
                channelId = "ch_1",
                channelUrl = "https://www.youtube.com/channel/ch_1",
                thumbnailUrl = "",
                durationSeconds = 120,
                viewCount = 500,
                uploadDateText = "Today",
                position = 0
            )
        )
        val savedVideos = database.playlistDao().observePlaylistVideos(watchLaterId).first()
        assertEquals(1, savedVideos.size)
        assertEquals("vid_1", savedVideos.first().videoId)

        database.watchHistoryDao().upsert(
            WatchHistoryEntity(
                videoId = "vid_1",
                url = "https://www.youtube.com/watch?v=vid_1",
                title = "Sample Video",
                channelName = "Sample Channel",
                channelId = "ch_1",
                channelUrl = "https://www.youtube.com/channel/ch_1",
                channelAvatarUrl = "",
                thumbnailUrl = "",
                durationSeconds = 120,
                viewCount = 500,
                uploadDateText = "Today",
                watchedPositionMs = 45_000L,
                totalDurationMs = 120_000L,
                lastWatchedAt = System.currentTimeMillis()
            )
        )
        val history = database.watchHistoryDao().observeAll().first()
        assertEquals(45_000L, history.first().watchedPositionMs)

        database.subscriptionDao().upsert(
            SubscriptionEntity(
                channelId = "ch_1",
                channelName = "Sample Channel",
                channelUrl = "https://www.youtube.com/channel/ch_1",
                avatarUrl = "",
                subscriberCount = 1000
            )
        )
        assertTrue(database.subscriptionDao().isSubscribed("ch_1"))
        database.subscriptionDao().delete("ch_1")
        assertFalse(database.subscriptionDao().isSubscribed("ch_1"))
    }

    @Test
    fun `settings datastore updates 30-day download preferences and resets cleanly`() = runBlocking {
        val store = SettingsDataStore(context)
        store.setThemeMode(ThemeMode.LIGHT)
        store.setDefaultQualityHeight(1080)
        store.setWifiOnlyDownloads(true)
        store.setDownloadRememberSettingsFor30Days(
            remember = true,
            qualityHeight = 1080,
            nowMs = 1_000_000L
        )

        val updated = store.settings.first()
        assertEquals(ThemeMode.LIGHT, updated.themeMode)
        assertEquals(1080, updated.defaultQualityHeight)
        assertEquals(1080, updated.defaultDownloadQualityHeight)
        assertTrue(updated.wifiOnlyDownloads)
        assertTrue(updated.isRememberedDownloadQualityValid(nowMs = 1_000_000L + 60_000L))
        assertFalse(updated.isRememberedDownloadQualityValid(nowMs = 1_000_000L + SettingsDataStore.THIRTY_DAYS_MS + 1L))

        store.resetAll()
        val reset = store.settings.first()
        assertEquals(ThemeMode.DARK, reset.themeMode)
        assertEquals(720, reset.defaultQualityHeight)
        assertFalse(reset.wifiOnlyDownloads)
        assertFalse(reset.isRememberedDownloadQualityValid(nowMs = 1_000_000L))
    }

    @Test
    fun `application name string resource matches Suii Tube`() {
        assertEquals("Suii Tube", context.getString(R.string.app_name))
    }
}
