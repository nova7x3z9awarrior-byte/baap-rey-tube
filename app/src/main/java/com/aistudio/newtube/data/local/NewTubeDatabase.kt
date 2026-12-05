package com.aistudio.newtube.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class Converters {
    @TypeConverter
    fun fromDownloadStatus(status: DownloadStatus): String = status.name

    @TypeConverter
    fun toDownloadStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.FAILED)
}

@Database(
    entities = [
        WatchHistoryEntity::class,
        SearchHistoryEntity::class,
        SubscriptionEntity::class,
        PlaylistEntity::class,
        PlaylistVideoEntity::class,
        DownloadEntity::class,
        ErrorLogEntity::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class NewTubeDatabase : RoomDatabase() {
    abstract fun watchHistoryDao(): WatchHistoryDao
    abstract fun searchHistoryDao(): SearchHistoryDao
    abstract fun subscriptionDao(): SubscriptionDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun downloadDao(): DownloadDao
    abstract fun errorLogDao(): ErrorLogDao

    suspend fun ensureSystemPlaylists() {
        val dao = playlistDao()
        if (dao.getBySystemKey(PlaylistEntity.KEY_WATCH_LATER) == null) {
            dao.insertPlaylist(
                PlaylistEntity(
                    name = "Watch Later",
                    description = "Videos saved to watch later",
                    isSystem = true,
                    systemKey = PlaylistEntity.KEY_WATCH_LATER
                )
            )
        }
        if (dao.getBySystemKey(PlaylistEntity.KEY_LIKED_VIDEOS) == null) {
            dao.insertPlaylist(
                PlaylistEntity(
                    name = "Liked Videos",
                    description = "Videos you liked",
                    isSystem = true,
                    systemKey = PlaylistEntity.KEY_LIKED_VIDEOS
                )
            )
        }
    }

    companion object {
        private val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN publicContentUri TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN mimeType TEXT NOT NULL DEFAULT 'video/mp4'")
                db.execSQL("ALTER TABLE downloads ADD COLUMN isVerifiedPlayable INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE downloads ADD COLUMN eTag TEXT")
                db.execSQL("ALTER TABLE downloads ADD COLUMN verifiedVideoBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE downloads ADD COLUMN verifiedAudioBytes INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(context: Context): NewTubeDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                NewTubeDatabase::class.java,
                "newtube.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
        }
    }
}
