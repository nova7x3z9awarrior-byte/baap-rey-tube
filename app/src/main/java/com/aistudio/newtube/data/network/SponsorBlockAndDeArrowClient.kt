package com.aistudio.newtube.data.network

import com.aistudio.newtube.domain.model.SponsorSegment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

class SponsorBlockAndDeArrowClient(
    private val client: OkHttpClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class SbSegmentDto(
        val segment: List<Float> = emptyList(),
        val category: String = "",
        val actionType: String = "skip"
    )

    @Serializable
    private data class DeArrowResponseDto(
        val titles: List<DeArrowTitleDto> = emptyList()
    )

    @Serializable
    private data class DeArrowTitleDto(
        val title: String = "",
        val original: Boolean = false,
        val votes: Int = 0
    )

    suspend fun fetchSkipSegments(videoId: String): List<SponsorSegment> = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext emptyList()
        val url =
            "https://sponsor.ajay.app/api/skipSegments?videoID=$videoId&categories=[\"sponsor\",\"selfpromo\",\"interaction\",\"intro\",\"outro\"]"
        runCatching {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val body = resp.body?.string() ?: return@use emptyList()
                val parsed = json.decodeFromString<List<SbSegmentDto>>(body)
                parsed.mapNotNull { dto ->
                    if (dto.segment.size >= 2) {
                        SponsorSegment(
                            startSec = dto.segment[0],
                            endSec = dto.segment[1],
                            category = dto.category,
                            actionType = dto.actionType
                        )
                    } else null
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchDeArrowTitle(videoId: String): String? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        val url = "https://sponsor.ajay.app/api/branding?videoID=$videoId"
        runCatching {
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string() ?: return@use null
                val parsed = json.decodeFromString<DeArrowResponseDto>(body)
                parsed.titles
                    .filter { !it.original && it.title.isNotBlank() }
                    .maxByOrNull { it.votes }
                    ?.title
                    ?.replace(">", "")
                    ?.trim()
            }
        }.getOrNull()
    }
}
