package com.aistudio.newtube.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val videoId: String,
    val url: String,
    val title: String,
    val channelName: String,
    val channelId: String,
    val channelUrl: String,
    val channelAvatarUrl: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val viewCount: Long,
    val uploadDateText: String,
    val watchedPositionMs: Long,
    val totalDurationMs: Long,
    val lastWatchedAt: Long,
    val isLiked: Boolean = false,
    val isShorts: Boolean = false
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val timestamp: Long
)

@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val channelId: String,
    val channelName: String,
    val channelUrl: String,
    val avatarUrl: String,
    val subscriberCount: Long,
    val groupName: String = "All",
    val notificationsEnabled: Boolean = true,
    val subscribedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val description: String = "",
    val isSystem: Boolean = false,
    val systemKey: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    companion object {
        const val KEY_WATCH_LATER = "watch_later"
        const val KEY_LIKED_VIDEOS = "liked_videos"
    }
}

@Entity(
    tableName = "playlist_videos",
    primaryKeys = ["playlistId", "videoId"],
    foreignKeys = [
        ForeignKey(
            entity = PlaylistEntity::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("playlistId")]
)
data class PlaylistVideoEntity(
    val playlistId: Long,
    val videoId: String,
    val url: String,
    val title: String,
    val channelName: String,
    val channelId: String,
    val channelUrl: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val viewCount: Long,
    val uploadDateText: String,
    val position: Int,
    val addedAt: Long = System.currentTimeMillis()
)

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val videoId: String,
    val videoWatchUrl: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val resolution: String,
    val formatLabel: String,
    val isAudioOnly: Boolean,
    val videoStreamUrl: String?,
    val audioStreamUrl: String?,
    val videoFilePath: String?,
    val audioFilePath: String?,
    val outputFilePath: String?,
    val publicContentUri: String? = null,
    val mimeType: String = "video/mp4",
    val isVerifiedPlayable: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val etaSeconds: Long = -1L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String? = null,
    val eTag: String? = null,
    val verifiedVideoBytes: Long = 0L,
    val verifiedAudioBytes: Long = 0L,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)

@Entity(tableName = "error_logs")
data class ErrorLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestamp: Long = System.currentTimeMillis(),
    val tag: String,
    val message: String,
    val details: String = ""
)
