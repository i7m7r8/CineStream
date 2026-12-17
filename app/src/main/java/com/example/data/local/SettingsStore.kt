package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.PlayerEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "cinestream_settings")

data class AppSettings(
    val defaultPlayerEngine: PlayerEngine = PlayerEngine.EXOPLAYER,
    val downloadChunkCount: Int = 8,
    val torrentSequentialBufferMb: Int = 24,
    val preferredQuality: String = "1080p"
)

class SettingsStore(private val context: Context) {

    private object Keys {
        val DEFAULT_PLAYER = stringPreferencesKey("default_player_engine")
        val DOWNLOAD_CHUNKS = intPreferencesKey("download_chunk_count")
        val TORRENT_BUFFER_MB = intPreferencesKey("torrent_buffer_mb")
        val PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val engine = prefs[Keys.DEFAULT_PLAYER]?.let {
            runCatching { PlayerEngine.valueOf(it) }.getOrNull()
        } ?: PlayerEngine.EXOPLAYER

        AppSettings(
            defaultPlayerEngine = engine,
            downloadChunkCount = (prefs[Keys.DOWNLOAD_CHUNKS] ?: 8).coerceIn(2, 16),
            torrentSequentialBufferMb = (prefs[Keys.TORRENT_BUFFER_MB] ?: 24).coerceIn(8, 128),
            preferredQuality = prefs[Keys.PREFERRED_QUALITY] ?: "1080p"
        )
    }

    suspend fun setDefaultPlayer(engine: PlayerEngine) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_PLAYER] = engine.name }
    }

    suspend fun setDownloadChunks(count: Int) {
        context.settingsDataStore.edit { it[Keys.DOWNLOAD_CHUNKS] = count.coerceIn(2, 16) }
    }

    suspend fun setTorrentBufferMb(mb: Int) {
        context.settingsDataStore.edit { it[Keys.TORRENT_BUFFER_MB] = mb.coerceIn(8, 128) }
    }

    suspend fun setPreferredQuality(quality: String) {
        context.settingsDataStore.edit { it[Keys.PREFERRED_QUALITY] = quality }
    }
}
