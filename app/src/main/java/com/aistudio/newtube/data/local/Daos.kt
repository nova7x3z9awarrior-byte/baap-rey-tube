package com.aistudio.newtube.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY lastWatchedAt DESC")
    fun observeAll(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE watchedPositionMs > 5000 AND (totalDurationMs <= 0 OR watchedPositionMs < totalDurationMs * 0.92) ORDER BY lastWatchedAt DESC LIMIT 15")
    fun observeContinueWatching(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE isLiked = 1 ORDER BY lastWatchedAt DESC")
    fun observeLikedVideos(): Flow<List<WatchHistoryEntity>>

    @Query("SELECT * FROM watch_history WHERE videoId = :videoId LIMIT 1")
    suspend fun getById(videoId: String): WatchHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WatchHistoryEntity)

    @Query("UPDATE watch_history SET watchedPositionMs = :positionMs, totalDurationMs = :durationMs, lastWatchedAt = :timestamp WHERE videoId = :videoId")
    suspend fun updateProgress(videoId: String, positionMs: Long, durationMs: Long, timestamp: Long)

    @Query("UPDATE watch_history SET isLiked = :liked WHERE videoId = :videoId")
    suspend fun setLiked(videoId: String, liked: Boolean)

    @Query("DELETE FROM watch_history WHERE videoId = :videoId")
    suspend fun deleteById(videoId: String)

    @Query("DELETE FROM watch_history")
    suspend fun clearAll()
}

@Dao
interface SearchHistoryDao {
    @Query("SELECT * FROM search_history ORDER BY timestamp DESC LIMIT 30")
    fun observeAll(): Flow<List<SearchHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SearchHistoryEntity)

    @Query("DELETE FROM search_history WHERE query = :query")
    suspend fun delete(query: String)

    @Query("DELETE FROM search_history")
    suspend fun clearAll()
}

@Dao
interface SubscriptionDao {
    @Query("SELECT * FROM subscriptions ORDER BY subscribedAt DESC")
    fun observeAll(): Flow<List<SubscriptionEntity>>

    @Query("SELECT * FROM subscriptions")
    suspend fun getAllSync(): List<SubscriptionEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE channelId = :channelId)")
    fun observeIsSubscribed(channelId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM subscriptions WHERE channelId = :channelId)")
    suspend fun isSubscribed(channelId: String): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: SubscriptionEntity)

    @Query("UPDATE subscriptions SET groupName = :groupName WHERE channelId = :channelId")
    suspend fun updateGroup(channelId: String, groupName: String)

    @Query("UPDATE subscriptions SET notificationsEnabled = :enabled WHERE channelId = :channelId")
    suspend fun setNotificationsEnabled(channelId: String, enabled: Boolean)

    @Query("DELETE FROM subscriptions WHERE channelId = :channelId")
    suspend fun delete(channelId: String)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY isSystem DESC, createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Query("SELECT * FROM playlists WHERE systemKey = :key LIMIT 1")
    suspend fun getBySystemKey(key: String): PlaylistEntity?

    @Query("SELECT * FROM playlists WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): PlaylistEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlaylist(entity: PlaylistEntity): Long

    @Query("DELETE FROM playlists WHERE id = :id AND isSystem = 0")
    suspend fun deletePlaylist(id: Long)

    @Query("SELECT * FROM playlist_videos WHERE playlistId = :playlistId ORDER BY position ASC")
    fun observePlaylistVideos(playlistId: Long): Flow<List<PlaylistVideoEntity>>

    @Query("SELECT * FROM playlist_videos WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getPlaylistVideosSync(playlistId: Long): List<PlaylistVideoEntity>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_videos WHERE playlistId = :playlistId")
    suspend fun getMaxPosition(playlistId: Long): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVideo(entity: PlaylistVideoEntity)

    @Query("DELETE FROM playlist_videos WHERE playlistId = :playlistId AND videoId = :videoId")
    suspend fun removeVideo(playlistId: Long, videoId: String)

    @Update
    suspend fun updateVideos(items: List<PlaylistVideoEntity>)

    @Transaction
    suspend fun reorderVideos(playlistId: Long, orderedVideoIds: List<String>) {
        val current = getPlaylistVideosSync(playlistId).associateBy { it.videoId }
        val updated = orderedVideoIds.mapIndexedNotNull { index, videoId ->
            current[videoId]?.copy(position = index)
        }
        updateVideos(updated)
    }
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' ORDER BY completedAt DESC")
    fun observeCompleted(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE videoId = :videoId AND status = 'COMPLETED' LIMIT 1")
    suspend fun getCompletedForVideo(videoId: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE videoId = :videoId AND isAudioOnly = :isAudioOnly AND status IN ('QUEUED', 'DOWNLOADING', 'PAUSED', 'COMPLETED') LIMIT 1")
    suspend fun getExistingByVideoAndType(videoId: String, isAudioOnly: Boolean): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' ORDER BY createdAt ASC")
    suspend fun getQueuedDownloads(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status = 'DOWNLOADING'")
    suspend fun getInProgressDownloads(): List<DownloadEntity>

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'DOWNLOADING'")
    suspend fun countActiveDownloads(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: DownloadEntity)

    @Query("UPDATE downloads SET videoStreamUrl = :videoUrl, audioStreamUrl = :audioUrl WHERE id = :id")
    suspend fun updateStreamUrls(id: String, videoUrl: String?, audioUrl: String?)

    @Query("UPDATE downloads SET eTag = :eTag, verifiedVideoBytes = :verifiedVideoBytes, verifiedAudioBytes = :verifiedAudioBytes WHERE id = :id")
    suspend fun updateRangeMetadata(
        id: String,
        eTag: String?,
        verifiedVideoBytes: Long,
        verifiedAudioBytes: Long
    )

    @Query("UPDATE downloads SET downloadedBytes = :downloadedBytes, totalBytes = :totalBytes, speedBytesPerSec = :speed, etaSeconds = :eta, status = :status WHERE id = :id")
    suspend fun updateProgress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
        speed: Long,
        eta: Long,
        status: DownloadStatus
    )

    @Query("UPDATE downloads SET status = :status, errorMessage = :errorMessage, speedBytesPerSec = 0 WHERE id = :id")
    suspend fun updateStatus(id: String, status: DownloadStatus, errorMessage: String? = null)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM downloads WHERE status = 'COMPLETED'")
    suspend fun clearCompleted()
}

@Dao
interface ErrorLogDao {
    @Query("SELECT * FROM error_logs ORDER BY timestamp DESC LIMIT 100")
    fun observeLogs(): Flow<List<ErrorLogEntity>>

    @Insert
    suspend fun insert(entity: ErrorLogEntity)

    @Query("DELETE FROM error_logs")
    suspend fun clearAll()

    @Query("DELETE FROM error_logs WHERE id NOT IN (SELECT id FROM error_logs ORDER BY timestamp DESC LIMIT 200)")
    suspend fun trimOld()
}
