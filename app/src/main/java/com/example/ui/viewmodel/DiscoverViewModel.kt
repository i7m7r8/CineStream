package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppSettings
import com.example.data.local.SettingsStore
import com.example.data.model.MediaItem
import com.example.data.model.MediaType
import com.example.data.repository.MediaRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DiscoverFilter(val label: String) {
    ALL("All"),
    MOVIES("Movies"),
    SERIES("TV Series"),
    OPEN_CINEMA("FOSS Open Cinema"),
    WATCHLIST("Watchlist")
}

data class DiscoverUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val selectedFilter: DiscoverFilter = DiscoverFilter.ALL,
    val featured: List<MediaItem> = emptyList(),
    val trendingMovies: List<MediaItem> = emptyList(),
    val popularSeries: List<MediaItem> = emptyList(),
    val openCinema: List<MediaItem> = emptyList(),
    val isTmdbActive: Boolean = false
)

data class SearchUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val results: List<MediaItem> = emptyList(),
    val selectedTypeFilter: MediaType? = null,
    val hasSearched: Boolean = false
)

class DiscoverViewModel(
    private val mediaRepository: MediaRepository,
    settingsStore: SettingsStore
) : ViewModel() {

    private val _discoverState = MutableStateFlow(DiscoverUiState())
    val discoverState: StateFlow<DiscoverUiState> = _discoverState.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()

    val watchlist: StateFlow<List<MediaItem>> = mediaRepository.watchlist
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<AppSettings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    private var searchJob: Job? = null

    init {
        refreshCatalog()
    }

    fun refreshCatalog() {
        viewModelScope.launch {
            _discoverState.update { it.copy(isLoading = true, errorMessage = null) }
            runCatching {
                mediaRepository.loadDiscoverCatalog()
            }.onSuccess { catalog ->
                _discoverState.update {
                    it.copy(
                        isLoading = false,
                        featured = catalog.featured,
                        trendingMovies = catalog.trendingMovies,
                        popularSeries = catalog.popularSeries,
                        openCinema = catalog.openCinema,
                        isTmdbActive = catalog.isTmdbActive,
                        errorMessage = null
                    )
                }
            }.onFailure { err ->
                _discoverState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.message ?: "Unable to load catalog"
                    )
                }
            }
        }
    }

    fun selectFilter(filter: DiscoverFilter) {
        _discoverState.update { it.copy(selectedFilter = filter) }
    }

    fun updateSearchQuery(newQuery: String) {
        _searchState.update { it.copy(query = newQuery) }
        searchJob?.cancel()
        if (newQuery.isBlank()) {
            _searchState.update { it.copy(isSearching = false, results = emptyList(), hasSearched = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(350)
            _searchState.update { it.copy(isSearching = true) }
            val results = mediaRepository.searchMedia(newQuery)
            _searchState.update {
                it.copy(isSearching = false, results = results, hasSearched = true)
            }
        }
    }

    fun setSearchTypeFilter(type: MediaType?) {
        _searchState.update { it.copy(selectedTypeFilter = type) }
    }

    class Factory(
        private val mediaRepository: MediaRepository,
        private val settingsStore: SettingsStore
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DiscoverViewModel(mediaRepository, settingsStore) as T
        }
    }
}
