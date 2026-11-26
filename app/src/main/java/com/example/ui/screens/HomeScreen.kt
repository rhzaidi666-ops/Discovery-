package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.FilterAltOff
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.DownloadTaskEntity
import com.example.model.CountryFilter
import com.example.model.DownloadStatus
import com.example.model.PlatformFilterTab
import com.example.model.ReleaseYearFilter
import com.example.ui.components.DownloadManagerDrawer
import com.example.ui.components.FloatingDownloadFab
import com.example.ui.components.MediaResultCard
import com.example.ui.components.QualityPickerSheet
import com.example.ui.components.SearchAndFilterHeader
import com.example.ui.components.SettingsSheet
import com.example.ui.theme.PulseCyan
import com.example.ui.viewmodel.SearchUiState
import com.example.ui.viewmodel.StreamPulseViewModel
import java.util.Locale

private val quickDiscoveryPrompts = listOf(
    "Coke Studio",
    "Atif Aslam",
    "4K Nature Cinema",
    "Lo-Fi Beats",
    "90s Classic Hits",
    "Acoustic Live"
)

@Composable
fun HomeScreen(
    viewModel: StreamPulseViewModel
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val activeDownloads by viewModel.activeDownloads.collectAsStateWithLifecycle()
    val completedVideos by viewModel.completedVideos.collectAsStateWithLifecycle()
    val completedAudio by viewModel.completedAudio.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val liveSpeeds by viewModel.liveSpeeds.collectAsStateWithLifecycle()
    val totalSpeed by viewModel.totalActiveSpeed.collectAsStateWithLifecycle()

    val voicePromptText = stringResource(R.string.voice_search_prompt)
    val voiceUnavailableText = stringResource(R.string.voice_search_unavailable)

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrBlank()) {
                focusManager.clearFocus()
                viewModel.performSearch(queryOverride = spoken, saveToHistory = true)
            }
        }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        uiState.snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    val activeProgressByMediaId = remember(activeDownloads) {
        activeDownloads
            .filter { it.status == DownloadStatus.DOWNLOADING.name && it.totalBytes > 0L }
            .associate { it.mediaId to (it.downloadedBytes.toFloat() / it.totalBytes.toFloat()) }
    }

    val aggregateProgress = remember(activeDownloads) {
        val running = activeDownloads.filter { it.status == DownloadStatus.DOWNLOADING.name }
        if (running.isEmpty()) null
        else {
            val total = running.sumOf { it.totalBytes }
            val done = running.sumOf { it.downloadedBytes }
            if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.15f
        }
    }

    val tabCounts = remember(uiState.searchState) {
        PlatformFilterTab.entries.associateWith { uiState.countForTab(it) }
    }

    val openSourceUrl: (String) -> Unit = { url ->
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        }.onFailure {
            viewModel.showMessage("Could not open source link on this device")
        }
    }

    val playCompletedMedia: (DownloadTaskEntity) -> Unit = { task ->
        val uriStr = task.mediaStoreUri
        if (uriStr.isNullOrBlank()) {
            viewModel.showMessage("File path unavailable")
        } else {
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(uriStr), task.mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(intent)
            }.onFailure {
                viewModel.showMessage("No compatible media player installed for ${task.format}")
            }
        }
    }

    val shareCompletedMedia: (DownloadTaskEntity) -> Unit = { task ->
        val uriStr = task.mediaStoreUri
        if (!uriStr.isNullOrBlank()) {
            runCatching {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = task.mimeType
                    putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
                    putExtra(Intent.EXTRA_SUBJECT, task.title)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Share ${task.title}"))
            }.onFailure {
                viewModel.showMessage("Unable to share file")
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            SearchAndFilterHeader(
                query = uiState.query,
                selectedYear = uiState.selectedYearFilter,
                selectedCountry = uiState.selectedCountryFilter,
                selectedPlatformTab = uiState.selectedPlatformTab,
                tabCounts = tabCounts,
                hasCustomBackend = preferences.customBackendUrl.isNotBlank(),
                onQueryChange = viewModel::onQueryChange,
                onSubmitSearch = {
                    focusManager.clearFocus()
                    viewModel.performSearch(saveToHistory = true)
                },
                onVoiceSearchClick = {
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                        putExtra(RecognizerIntent.EXTRA_PROMPT, voicePromptText)
                    }
                    runCatching {
                        voiceLauncher.launch(intent)
                    }.onFailure {
                        viewModel.showMessage(voiceUnavailableText)
                    }
                },
                onYearSelected = viewModel::selectYearFilter,
                onCountrySelected = viewModel::selectCountryFilter,
                onPlatformSelected = viewModel::selectPlatformTab,
                onSettingsClick = { viewModel.setSettingsOpen(true) }
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val columns = if (maxWidth >= 720.dp) 2 else 1

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 8.dp,
                    bottom = 104.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("results_grid")
            ) {
                // Hero Multi-Platform Discovery Banner
                item(span = { GridItemSpan(columns) }) {
                    HeroDiscoveryCard(
                        queryUsed = (uiState.searchState as? SearchUiState.Success)?.queryUsed
                            ?: uiState.query.ifBlank { "Coke Studio" },
                        totalResults = uiState.allResults.size,
                        yearFilter = uiState.selectedYearFilter,
                        countryFilter = uiState.selectedCountryFilter,
                        onQuickChipClick = { prompt ->
                            focusManager.clearFocus()
                            viewModel.performSearch(queryOverride = prompt, saveToHistory = true)
                        }
                    )
                }

                // Recent Searches Strip (Persisted in Room)
                if (recentSearches.isNotEmpty()) {
                    item(span = { GridItemSpan(columns) }) {
                        RecentSearchesRow(
                            searches = recentSearches,
                            onSelect = { q ->
                                focusManager.clearFocus()
                                viewModel.performSearch(queryOverride = q, saveToHistory = true)
                            },
                            onRemove = viewModel::removeRecentSearch
                        )
                    }
                }

                // Search State Handling
                when (val state = uiState.searchState) {
                    SearchUiState.Loading -> {
                        item(span = { GridItemSpan(columns) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 56.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.primary,
                                        strokeWidth = 3.dp
                                    )
                                    Text(
                                        text = "Aggregating YouTube, Dailymotion, Vimeo & Open Audio…",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    is SearchUiState.Error -> {
                        item(span = { GridItemSpan(columns) }) {
                            ErrorStateCard(
                                message = state.message,
                                onRetry = { viewModel.performSearch(saveToHistory = false) }
                            )
                        }
                    }

                    is SearchUiState.Success -> {
                        val visible = uiState.filteredResults
                        if (visible.isEmpty()) {
                            item(span = { GridItemSpan(columns) }) {
                                EmptyFilterStateCard(
                                    selectedTab = uiState.selectedPlatformTab,
                                    hasFilters = uiState.selectedYearFilter != ReleaseYearFilter.ALL ||
                                        uiState.selectedCountryFilter != CountryFilter.GLOBAL ||
                                        uiState.selectedPlatformTab != PlatformFilterTab.ALL,
                                    onResetFilters = viewModel::resetFilters,
                                    onOpenSettings = { viewModel.setSettingsOpen(true) }
                                )
                            }
                        } else {
                            items(visible, key = { it.id }) { media ->
                                MediaResultCard(
                                    media = media,
                                    activeDownloadProgress = activeProgressByMediaId[media.id],
                                    preferredDefaultQualityLabel = preferences.defaultQualityLabel,
                                    onOneTapDownload = viewModel::startDownload,
                                    onOpenQualityPicker = viewModel::openQualitySheet,
                                    onOpenSource = { openSourceUrl(it.sourceWebUrl) }
                                )
                            }
                        }
                    }
                }
            }

            // Persistent Floating Download Manager Button (bottom-end)
            FloatingDownloadFab(
                activeCount = activeDownloads.count {
                    it.status == DownloadStatus.DOWNLOADING.name ||
                        it.status == DownloadStatus.QUEUED.name ||
                        it.status == DownloadStatus.RESOLVING.name ||
                        it.status == DownloadStatus.PAUSED.name
                },
                completedCount = completedVideos.size + completedAudio.size,
                totalSpeedBps = totalSpeed,
                aggregateProgress = aggregateProgress,
                onClick = { viewModel.setDownloadDrawerOpen(true) },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 14.dp)
            )
        }
    }

    // Quality Picker Bottom Sheet (144p–4K & MP3 128/320kbps)
    uiState.selectedMediaForQuality?.let { media ->
        QualityPickerSheet(
            media = media,
            onSelectQuality = viewModel::startDownload,
            onDismiss = viewModel::closeQualitySheet
        )
    }

    // Download Manager Drawer (Active, Video, Audio)
    if (uiState.isDownloadDrawerOpen) {
        DownloadManagerDrawer(
            activeTasks = activeDownloads,
            completedVideos = completedVideos,
            completedAudio = completedAudio,
            liveSpeeds = liveSpeeds,
            totalSpeedBps = totalSpeed,
            onPause = viewModel::pauseDownload,
            onResume = viewModel::resumeDownload,
            onRetry = viewModel::retryDownload,
            onDelete = viewModel::deleteDownload,
            onPlayCompleted = playCompletedMedia,
            onShareCompleted = shareCompletedMedia,
            onOpenSource = openSourceUrl,
            onDismiss = { viewModel.setDownloadDrawerOpen(false) }
        )
    }

    // Aggregator & Storage Settings Sheet
    if (uiState.isSettingsOpen) {
        SettingsSheet(
            preferences = preferences,
            backendTestMessage = uiState.backendTestMessage,
            isTestingBackend = uiState.isTestingBackend,
            onThemeSelected = viewModel::setThemeMode,
            onDefaultQualitySelected = viewModel::setDefaultQuality,
            onSaveBackendUrl = viewModel::saveCustomBackendUrl,
            onTestBackendUrl = viewModel::testCustomBackend,
            onDismiss = { viewModel.setSettingsOpen(false) }
        )
    }
}

@Composable
private fun HeroDiscoveryCard(
    queryUsed: String,
    totalResults: Int,
    yearFilter: ReleaseYearFilter,
    countryFilter: CountryFilter,
    onQuickChipClick: (String) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
    ) {
        Image(
            painter = painterResource(R.drawable.img_hero_media_wave),
            contentDescription = stringResource(R.string.cd_hero_banner),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp)
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            Color(0xE00B0D13),
                            Color(0xB80B0D13),
                            Color(0x660B0D13)
                        )
                    )
                )
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Explore,
                    contentDescription = null,
                    tint = PulseCyan,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = "LIVE AGGREGATION • ${countryFilter.label.uppercase()} • ${yearFilter.label.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = PulseCyan
                )
            }
            Text(
                text = if (totalResults > 0) {
                    "$totalResults versions found for \"$queryUsed\""
                } else {
                    "Compare & save from every platform in 1 tap"
                },
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                maxLines = 1
            )

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(quickDiscoveryPrompts) { prompt ->
                    Surface(
                        onClick = { onQuickChipClick(prompt) },
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentSearchesRow(
    searches: List<String>,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        item {
            Icon(
                imageVector = Icons.Filled.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
        items(searches, key = { it }) { item ->
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .clickable { onSelect(item) }
                        .padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Remove $item",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(14.dp)
                            .clickable { onRemove(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyFilterStateCard(
    selectedTab: PlatformFilterTab,
    hasFilters: Boolean,
    onResetFilters: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Image(
                painter = painterResource(R.drawable.img_empty_vault),
                contentDescription = stringResource(R.string.cd_empty_vault),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 160.dp, height = 115.dp)
                    .clip(RoundedCornerShape(14.dp))
            )
            Text(
                text = "No ${selectedTab.label} matches for these filters",
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Try switching to All Sources, broadening the Release Year, or connecting your FastAPI yt-dlp engine in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AnimatedVisibility(visible = hasFilters) {
                    Button(onClick = onResetFilters) {
                        Icon(
                            imageVector = Icons.Filled.FilterAltOff,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reset Filters")
                    }
                }
                Surface(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = "Backend Settings",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ErrorStateCard(
    message: String,
    onRetry: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.WifiOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = "Multi-Platform Search Interrupted",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(onClick = onRetry) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Retry Search")
            }
        }
    }
}
