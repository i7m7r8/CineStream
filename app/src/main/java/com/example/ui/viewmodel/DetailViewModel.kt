package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.download.MultiChunkDownloader
import com.example.data.local.AppSettings
import com.example.data.local.SettingsStore
import com.example.data.model.EpisodeInfo
import com.example.data.model.MediaDetail
import com.example.data.model.MediaType
import com.example.data.model.StreamSource
import com.example.data.repository.ExtensionRepository
import com.example.data.repository.MediaRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DetailUiState(
    val isLoading: Boolean = true,
    val detail: MediaDetail? = null,
    val selectedSeasonNumber: Int = 1,
    val episodes: List<EpisodeInfo> = emptyList(),
    val selectedEpisode: EpisodeInfo? = null,
    val isFetchingStreams: Boolean = false,
    val streams: List<StreamSource> = emptyList(),
    val streamsLoadedOnce: Boolean = false,
    val errorMessage: String? = null,
    val feedbackMessage: String? = null
)

class DetailViewModel(
    private val mediaId: String,
    private val mediaType: MediaType,
    private val mediaRepository: MediaRepository,
    private val extensionRepository: ExtensionRepository,
    private val downloader: MultiChunkDownloader,
    settingsStore: SettingsStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState.asStateFlow()

    val isInWatchlist: StateFlow<Boolean> = mediaRepository.observeInWatchlist(mediaId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val settings: StateFlow<AppSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    init {
        loadDetail()
    }

    fun loadDetail() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val detail = mediaRepository.getMediaDetail(mediaId, mediaType)
            if (detail == null) {
                _uiState.update {
                    it.copy(isLoading = false, errorMessage = "Could not load details for this title.")
                }
                return@launch
            }
            val firstSeason = detail.seasons.firstOrNull()
            val episodes = firstSeason?.episodes ?: emptyList()
            _uiState.update {
                it.copy(
                    isLoading = false,
                    detail = detail,
                    selectedSeasonNumber = firstSeason?.seasonNumber ?: 1,
                    episodes = episodes,
                    selectedEpisode = episodes.firstOrNull()
                )
            }
            // Automatically fetch streams for immediate UX
            fetchStreams()
        }
    }

    fun selectSeason(seasonNumber: Int) {
        val detail = _uiState.value.detail ?: return
        val season = detail.seasons.find { it.seasonNumber == seasonNumber }
        _uiState.update {
            it.copy(
                selectedSeasonNumber = seasonNumber,
                episodes = season?.episodes ?: emptyList(),
                selectedEpisode = season?.episodes?.firstOrNull()
            )
        }
        val tmdbId = detail.item.tmdbId
        if ((season?.episodes?.isEmpty() == true) && tmdbId != null) {
            viewModelScope.launch {
                val loaded = mediaRepository.loadTmdbSeasonEpisodes(tmdbId, detail.item.imdbId, seasonNumber)
                _uiState.update {
                    it.copy(episodes = loaded, selectedEpisode = loaded.firstOrNull())
                }
            }
        }
    }

    fun selectEpisode(episode: EpisodeInfo) {
        _uiState.update { it.copy(selectedEpisode = episode) }
        fetchStreams()
    }

    fun fetchStreams() {
        val detail = _uiState.value.detail ?: return
        val ep = _uiState.value.selectedEpisode
        viewModelScope.launch {
            _uiState.update { it.copy(isFetchingStreams = true) }
            val found = extensionRepository.fetchAllStreams(
                item = detail.item,
                season = if (detail.item.type == MediaType.SERIES) ep?.seasonNumber ?: _uiState.value.selectedSeasonNumber else null,
                episode = if (detail.item.type == MediaType.SERIES) ep?.episodeNumber ?: 1 else null
            )
            _uiState.update {
                it.copy(
                    isFetchingStreams = false,
                    streams = found,
                    streamsLoadedOnce = true
                )
            }
        }
    }

    fun toggleWatchlist() {
        val item = _uiState.value.detail?.item ?: return
        val currentlySaved = isInWatchlist.value
        viewModelScope.launch {
            mediaRepository.toggleWatchlist(item, currentlySaved)
        }
    }

    fun startMultiChunkDownload(stream: StreamSource) {
        val url = stream.url ?: return
        val detailTitle = _uiState.value.detail?.item?.title ?: stream.title
        val ep = _uiState.value.selectedEpisode
        val finalTitle = if (ep != null) {
            "$detailTitle S${ep.seasonNumber.toString().padStart(2, '0')}E${ep.episodeNumber.toString().padStart(2, '0')}"
        } else {
            detailTitle
        }
        val chunks = settings.value.downloadChunkCount
        downloader.startDownload(title = finalTitle, url = url, chunkCount = chunks)
        _uiState.update {
            it.copy(feedbackMessage = "Queued $chunks-chunk download for $finalTitle")
        }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    class Factory(
        private val mediaId: String,
        private val mediaType: MediaType,
        private val mediaRepository: MediaRepository,
        private val extensionRepository: ExtensionRepository,
        private val downloader: MultiChunkDownloader,
        private val settingsStore: SettingsStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DetailViewModel(
                mediaId,
                mediaType,
                mediaRepository,
                extensionRepository,
                downloader,
                settingsStore
            ) as T
        }
    }
}
