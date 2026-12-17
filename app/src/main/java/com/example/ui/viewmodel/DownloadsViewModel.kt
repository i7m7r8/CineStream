package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.download.MultiChunkDownloader
import com.example.data.local.AppSettings
import com.example.data.local.SettingsStore
import com.example.data.model.DownloadTaskUi
import com.example.data.model.PlayerEngine
import com.example.data.model.TorrentSessionState
import com.example.data.repository.MediaRepository
import com.example.data.torrent.TorrentStreamEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DownloadsViewModel(
    private val downloader: MultiChunkDownloader,
    private val torrentEngine: TorrentStreamEngine,
    private val settingsStore: SettingsStore,
    mediaRepository: MediaRepository
) : ViewModel() {

    val downloads: StateFlow<List<DownloadTaskUi>> = downloader.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val torrentSessions: StateFlow<Map<String, TorrentSessionState>> = torrentEngine.sessions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val settings: StateFlow<AppSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    val isTmdbConfigured: Boolean = mediaRepository.isTmdbConfigured

    private val _torrentCacheBytes = MutableStateFlow(torrentEngine.getCacheSizeBytes())
    val torrentCacheBytes: StateFlow<Long> = _torrentCacheBytes.asStateFlow()

    fun startNewDownload(title: String, url: String) {
        if (url.isBlank()) return
        val cleanTitle = title.ifBlank { url.substringAfterLast('/').substringBefore('?').ifBlank { "CineStream_Video" } }
        downloader.startDownload(cleanTitle, url.trim(), settings.value.downloadChunkCount)
    }

    fun pauseDownload(id: String) = downloader.pauseDownload(id)

    fun resumeDownload(id: String) = downloader.resumeDownload(id)

    fun deleteDownload(id: String) = downloader.deleteDownload(id)

    fun stopTorrent(id: String) {
        torrentEngine.stopSession(id)
        refreshCacheSize()
    }

    fun clearTorrentCache() {
        torrentEngine.clearCache()
        refreshCacheSize()
    }

    fun refreshCacheSize() {
        _torrentCacheBytes.value = torrentEngine.getCacheSizeBytes()
    }

    fun setDefaultPlayer(engine: PlayerEngine) {
        viewModelScope.launch { settingsStore.setDefaultPlayer(engine) }
    }

    fun setDownloadChunks(chunks: Int) {
        viewModelScope.launch { settingsStore.setDownloadChunks(chunks) }
    }

    fun setTorrentBufferMb(mb: Int) {
        viewModelScope.launch { settingsStore.setTorrentBufferMb(mb) }
    }

    class Factory(
        private val downloader: MultiChunkDownloader,
        private val torrentEngine: TorrentStreamEngine,
        private val settingsStore: SettingsStore,
        private val mediaRepository: MediaRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DownloadsViewModel(downloader, torrentEngine, settingsStore, mediaRepository) as T
        }
    }
}
