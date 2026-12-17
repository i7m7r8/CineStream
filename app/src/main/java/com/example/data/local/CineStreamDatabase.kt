package com.example.data.local

import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.RoomDatabase
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "extensions")
data class ExtensionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val version: String,
    val kind: String,
    val sourceUrl: String,
    val isEnabled: Boolean,
    val capabilitiesCsv: String,
    val typesCsv: String,
    val configJson: String,
    val isBuiltIn: Boolean,
    val installedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,
    val title: String,
    val url: String,
    val filePath: String,
    val totalBytes: Long,
    val downloadedBytes: Long,
    val chunkCount: Int,
    val chunksJson: String,
    val status: String,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "watchlist")
data class WatchlistEntity(
    @PrimaryKey val id: String,
    val tmdbId: Int?,
    val imdbId: String?,
    val title: String,
    val overview: String,
    val posterUrl: String?,
    val backdropUrl: String?,
    val releaseYear: String,
    val rating: Double,
    val mediaType: String,
    val addedAt: Long = System.currentTimeMillis()
)

@Dao
interface CineStreamDao {
    @Query("SELECT * FROM extensions ORDER BY isBuiltIn DESC, installedAt ASC")
    fun observeExtensions(): Flow<List<ExtensionEntity>>

    @Query("SELECT * FROM extensions WHERE isEnabled = 1")
    suspend fun getEnabledExtensions(): List<ExtensionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExtension(entity: ExtensionEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertExtensionIfAbsent(entity: ExtensionEntity)

    @Query("UPDATE extensions SET isEnabled = :enabled WHERE id = :id")
    suspend fun setExtensionEnabled(id: String, enabled: Boolean)

    @Query("DELETE FROM extensions WHERE id = :id AND isBuiltIn = 0")
    suspend fun deleteExtension(id: String)

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getDownloadById(id: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDownload(entity: DownloadEntity)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteDownload(id: String)

    @Query("SELECT * FROM watchlist ORDER BY addedAt DESC")
    fun observeWatchlist(): Flow<List<WatchlistEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM watchlist WHERE id = :id)")
    fun observeIsInWatchlist(id: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addToWatchlist(entity: WatchlistEntity)

    @Query("DELETE FROM watchlist WHERE id = :id")
    suspend fun removeFromWatchlist(id: String)
}

@Database(
    entities = [ExtensionEntity::class, DownloadEntity::class, WatchlistEntity::class],
    version = 1,
    exportSchema = false
)
abstract class CineStreamDatabase : RoomDatabase() {
    abstract fun cineStreamDao(): CineStreamDao
}
