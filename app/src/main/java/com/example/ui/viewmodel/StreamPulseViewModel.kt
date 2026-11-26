package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.download.MediaDownloadManager
import com.example.data.download.MediaStoreSaver
import com.example.data.local.AppDatabase
import com.example.data.local.DownloadTaskEntity
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.UserPreferences
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.MediaAggregatorRepository
import com.example.model.CountryFilter
import com.example.model.DownloadStatus
import com.example.model.MediaResult
import com.example.model.PlatformFilterTab
import com.example.model.QualityOption
import com.example.model.ReleaseYearFilter
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

sealed interface SearchUiState {
    data object Loading : SearchUiState
    data class Success(
        val allResults: List<MediaResult>,
        val queryUsed: String
    ) : SearchUiState

    data class Error(val message: String) : SearchUiState
}

data class StreamPulseUiState(
    val query: String = "",
    val selectedPlatformTab: PlatformFilterTab = PlatformFilterTab.ALL,
    val selectedYearFilter: ReleaseYearFilter = ReleaseYearFilter.ALL,
    val selectedCountryFilter: CountryFilter = CountryFilter.GLOBAL,
    val searchState: SearchUiState = SearchUiState.Loading,
    val selectedMediaForQuality: MediaResult? = null,
    val isDownloadDrawerOpen: Boolean = false,
    val isSettingsOpen: Boolean = false,
    val backendTestMessage: String? = null,
    val isTestingBackend: Boolean = false,
    val snackbarMessage: String? = null
) {
    val allResults: List<MediaResult>
        get() = (searchState as? SearchUiState.Success)?.allResults.orEmpty()

    val filteredResults: List<MediaResult>
        get() = allResults.filter { selectedPlatformTab.matches(it.platform) }

    fun countForTab(tab: PlatformFilterTab): Int =
        allResults.count { tab.matches(it.platform) }
}

class StreamPulseViewModel(application: Application) : AndroidViewModel(application) {

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val database = AppDatabase.getInstance(application)
    private val dao = database.downloadDao()
    private val preferencesRepo = UserPreferencesRepository(application)
    private val aggregatorRepo = MediaAggregatorRepository(okHttpClient)
    private val mediaStoreSaver = MediaStoreSaver(application)
    private val downloadManager = MediaDownloadManager(
        context = application,
        dao = dao,
        okHttpClient = okHttpClient,
        dynamicClient = aggregatorRepo.dynamicClient,
        mediaStoreSaver = mediaStoreSaver
    )

    private val _uiState = MutableStateFlow(StreamPulseUiState())
    val uiState: StateFlow<StreamPulseUiState> = _uiState.asStateFlow()

    val preferences: StateFlow<UserPreferences> = preferencesRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = UserPreferences()
    )

    val activeDownloads: StateFlow<List<DownloadTaskEntity>> = dao.observeActiveTasks().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val completedVideos: StateFlow<List<DownloadTaskEntity>> = dao.observeCompletedVideos().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val completedAudio: StateFlow<List<DownloadTaskEntity>> = dao.observeCompletedAudio().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val recentSearches: StateFlow<List<String>> = dao.observeRecentSearches()
        .combine(_uiState) { history, _ -> history.map { it.query } }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val liveSpeeds: StateFlow<Map<String, Long>> = downloadManager.liveSpeeds

    val totalActiveSpeed: StateFlow<Long> = downloadManager.liveSpeeds
        .combine(activeDownloads) { speeds, active ->
            active.filter { it.status == DownloadStatus.DOWNLOADING.name }
                .sumOf { speeds[it.id] ?: 0L }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0L
        )

    private var searchJob: Job? = null

    init {
        performSearch(queryOverride = "Coke Studio", saveToHistory = false)
    }

    fun onQueryChange(newQuery: String) {
        _uiState.update { it.copy(query = newQuery) }
    }

    fun performSearch(queryOverride: String? = null, saveToHistory: Boolean = true) {
        val targetQuery = (queryOverride ?: _uiState.value.query).trim()
        if (queryOverride != null) {
            _uiState.update { it.copy(query = targetQuery) }
        }
        val effectiveQuery = targetQuery.ifBlank { "Trending Music" }

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(searchState = SearchUiState.Loading) }
            if (saveToHistory && targetQuery.isNotBlank()) {
                dao.upsertSearch(SearchHistoryEntity(query = targetQuery))
            }

            runCatching {
                aggregatorRepo.searchAllPlatforms(
                    query = effectiveQuery,
                    yearFilter = _uiState.value.selectedYearFilter,
                    countryFilter = _uiState.value.selectedCountryFilter,
                    customBackendUrl = preferences.value.customBackendUrl
                )
            }.onSuccess { results ->
                _uiState.update {
                    it.copy(
                        searchState = SearchUiState.Success(
                            allResults = results,
                            queryUsed = effectiveQuery
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        searchState = SearchUiState.Error(
                            err.localizedMessage ?: "Unable to reach media sources. Check network connection."
                        )
                    )
                }
            }
        }
    }

    fun selectPlatformTab(tab: PlatformFilterTab) {
        _uiState.update { it.copy(selectedPlatformTab = tab) }
    }

    fun selectYearFilter(filter: ReleaseYearFilter) {
        if (_uiState.value.selectedYearFilter == filter) return
        _uiState.update { it.copy(selectedYearFilter = filter) }
        performSearch(saveToHistory = false)
    }

    fun selectCountryFilter(filter: CountryFilter) {
        if (_uiState.value.selectedCountryFilter == filter) return
        _uiState.update { it.copy(selectedCountryFilter = filter) }
        performSearch(saveToHistory = false)
    }

    fun resetFilters() {
        _uiState.update {
            it.copy(
                selectedPlatformTab = PlatformFilterTab.ALL,
                selectedYearFilter = ReleaseYearFilter.ALL,
                selectedCountryFilter = CountryFilter.GLOBAL
            )
        }
        performSearch(saveToHistory = false)
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch { dao.deleteSearch(query) }
    }

    fun openQualitySheet(media: MediaResult) {
        _uiState.update { it.copy(selectedMediaForQuality = media) }
    }

    fun closeQualitySheet() {
        _uiState.update { it.copy(selectedMediaForQuality = null) }
    }

    fun setDownloadDrawerOpen(open: Boolean) {
        _uiState.update { it.copy(isDownloadDrawerOpen = open) }
    }

    fun setSettingsOpen(open: Boolean) {
        _uiState.update { it.copy(isSettingsOpen = open, backendTestMessage = null) }
    }

    fun startDownload(media: MediaResult, quality: QualityOption) {
        downloadManager.enqueueDownload(
            media = media,
            quality = quality,
            customBackendUrl = preferences.value.customBackendUrl
        )
        _uiState.update {
            it.copy(
                selectedMediaForQuality = null,
                snackbarMessage = "Queued ${quality.label} • ${media.title.take(36)}"
            )
        }
    }

    fun pauseDownload(taskId: String) {
        downloadManager.pauseDownload(taskId)
    }

    fun resumeDownload(taskId: String) {
        downloadManager.resumeDownload(taskId, preferences.value.customBackendUrl)
    }

    fun retryDownload(taskId: String) {
        downloadManager.retryDownload(taskId, preferences.value.customBackendUrl)
    }

    fun deleteDownload(taskId: String, deleteMediaStoreFile: Boolean) {
        downloadManager.cancelOrDelete(taskId, deleteMediaStoreFile)
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { preferencesRepo.setThemeMode(mode) }
    }

    fun setDefaultQuality(label: String) {
        viewModelScope.launch { preferencesRepo.setDefaultQuality(label) }
    }

    fun saveCustomBackendUrl(url: String) {
        viewModelScope.launch {
            preferencesRepo.setCustomBackendUrl(url)
            _uiState.update {
                it.copy(
                    backendTestMessage = if (url.isBlank()) {
                        "Cleared custom server. Using built-in multi-platform aggregator."
                    } else {
                        "Saved backend URL. New searches will include your yt-dlp server."
                    }
                )
            }
        }
    }

    fun testCustomBackend(url: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingBackend = true, backendTestMessage = null) }
            val result = withContext(Dispatchers.IO) {
                aggregatorRepo.dynamicClient.testCustomBackendHealth(url)
            }
            _uiState.update {
                it.copy(
                    isTestingBackend = false,
                    backendTestMessage = result.fold(
                        onSuccess = { msg -> msg },
                        onFailure = { err -> err.localizedMessage ?: "Connection failed" }
                    )
                )
            }
        }
    }

    fun showMessage(msg: String) {
        _uiState.update { it.copy(snackbarMessage = msg) }
    }

    fun consumeSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }
}
