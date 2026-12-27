package com.clypzo.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchlistDao {
    @Query("SELECT * FROM watchlist ORDER BY addedAtMs DESC")
    fun observeAll(): Flow<List<WatchlistEntity>>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM watchlist " +
            "WHERE type = :type AND contentId = :contentId)"
    )
    fun observeIsWatchlisted(type: String, contentId: String): Flow<Boolean>

    @Query(
        "SELECT EXISTS(SELECT 1 FROM watchlist " +
            "WHERE type = :type AND contentId = :contentId)"
    )
    suspend fun isWatchlisted(type: String, contentId: String): Boolean

    @Upsert
    suspend fun upsert(entity: WatchlistEntity)

    @Delete
    suspend fun delete(entity: WatchlistEntity)

    @Query("DELETE FROM watchlist WHERE type = :type AND contentId = :contentId")
    suspend fun deleteById(type: String, contentId: String)

    @Query("DELETE FROM watchlist")
    suspend fun clear()
}

@Dao
interface WatchHistoryDao {
    @Query("SELECT * FROM watch_history ORDER BY updatedAtMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 50): Flow<List<WatchHistoryEntity>>

    @Query(
        "SELECT * FROM watch_history WHERE type = :type AND contentId = :contentId " +
            "ORDER BY updatedAtMs DESC LIMIT 1"
    )
    suspend fun latestFor(type: String, contentId: String): WatchHistoryEntity?

    @Query(
        "SELECT * FROM watch_history WHERE type = :type AND contentId = :contentId " +
            "AND season = :season AND episode = :episode LIMIT 1"
    )
    suspend fun get(
        type: String,
        contentId: String,
        season: Int,
        episode: Int,
    ): WatchHistoryEntity?

    @Upsert
    suspend fun upsert(entity: WatchHistoryEntity)

    @Query(
        "UPDATE watch_history SET positionMs = :positionMs, " +
            "durationMs = :durationMs, updatedAtMs = :updatedAtMs " +
            "WHERE type = :type AND contentId = :contentId " +
            "AND season = :season AND episode = :episode"
    )
    suspend fun updateProgress(
        type: String,
        contentId: String,
        season: Int,
        episode: Int,
        positionMs: Long,
        durationMs: Long,
        updatedAtMs: Long = System.currentTimeMillis(),
    ): Int

    @Delete
    suspend fun delete(entity: WatchHistoryEntity)

    @Query("DELETE FROM watch_history WHERE type = :type AND contentId = :contentId")
    suspend fun deleteForContent(type: String, contentId: String)

    @Query("DELETE FROM watch_history")
    suspend fun clear()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY updatedAtMs DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query(
        "SELECT * FROM downloads WHERE type = :type AND contentId = :contentId " +
            "AND season = :season AND episode = :episode LIMIT 1"
    )
    fun observeOne(
        type: String,
        contentId: String,
        season: Int,
        episode: Int,
    ): Flow<DownloadEntity?>

    @Query(
        "SELECT * FROM downloads WHERE type = :type AND contentId = :contentId " +
            "AND season = :season AND episode = :episode LIMIT 1"
    )
    suspend fun get(
        type: String,
        contentId: String,
        season: Int,
        episode: Int,
    ): DownloadEntity?

    @Upsert
    suspend fun upsert(entity: DownloadEntity)

    @Query(
        "UPDATE downloads SET downloadStatus = :status, percent = :percent, " +
            "bytesDownloaded = :bytesDownloaded, contentLength = :contentLength, " +
            "localPath = CASE WHEN :localPath = '' THEN localPath ELSE :localPath END, " +
            "updatedAtMs = :updatedAtMs " +
            "WHERE type = :type AND contentId = :contentId " +
            "AND season = :season AND episode = :episode"
    )
    suspend fun updateStatus(
        type: String,
        contentId: String,
        season: Int,
        episode: Int,
        status: String,
        percent: Float,
        bytesDownloaded: Long,
        contentLength: Long,
        localPath: String = "",
        updatedAtMs: Long = System.currentTimeMillis(),
    ): Int

    @Delete
    suspend fun delete(entity: DownloadEntity)

    @Query(
        "DELETE FROM downloads WHERE type = :type AND contentId = :contentId " +
            "AND season = :season AND episode = :episode"
    )
    suspend fun deleteById(type: String, contentId: String, season: Int, episode: Int)

    @Query("DELETE FROM downloads WHERE type = :type AND contentId = :contentId")
    suspend fun deleteForContent(type: String, contentId: String)

    @Query("DELETE FROM downloads")
    suspend fun clear()
}
