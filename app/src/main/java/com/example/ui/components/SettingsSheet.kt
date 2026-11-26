package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.UserPreferences
import com.example.ui.theme.PulseCyan
import com.example.ui.theme.PulseEmerald
import com.example.ui.theme.ThemeMode

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsSheet(
    preferences: UserPreferences,
    backendTestMessage: String?,
    isTestingBackend: Boolean,
    onThemeSelected: (ThemeMode) -> Unit,
    onDefaultQualitySelected: (String) -> Unit,
    onSaveBackendUrl: (String) -> Unit,
    onTestBackendUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var backendDraft by remember(preferences.customBackendUrl) {
        mutableStateOf(preferences.customBackendUrl)
    }

    val qualityPresets = listOf("4K UHD", "1080p FHD", "720p HD", "480p SD", "MP3 320kbps", "MP3 128kbps")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_title),
                style = MaterialTheme.typography.headlineSmall
            )

            // Theme Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(icon = Icons.Filled.Palette, title = "Appearance")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.themeMode == mode,
                            onClick = { onThemeSelected(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                        )
                    }
                }
            }

            // Default One-Tap Quality
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel(icon = Icons.Filled.Speed, title = "Default One-Tap Quality")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    qualityPresets.forEach { label ->
                        FilterChip(
                            selected = preferences.defaultQualityLabel == label,
                            onClick = { onDefaultQualitySelected(label) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("default_quality_${label.replace(" ", "_").lowercase()}")
                        )
                    }
                }
            }

            // Custom yt-dlp / FastAPI Backend Engine
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionLabel(
                        icon = Icons.Filled.CloudQueue,
                        title = "FastAPI / yt-dlp Aggregator Server (Optional)"
                    )
                    Text(
                        text = "Built-in multi-platform discovery runs zero-config. Connect your own FastAPI or Node.js yt-dlp server for unrestricted 4K YouTube, Dailymotion, SoundCloud & Vimeo extraction.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = backendDraft,
                        onValueChange = { backendDraft = it },
                        label = { Text(stringResource(R.string.backend_url_label)) },
                        placeholder = { Text(stringResource(R.string.backend_url_hint)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backend_url_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onTestBackendUrl(backendDraft) },
                            enabled = !isTestingBackend && backendDraft.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_backend_button")
                        ) {
                            if (isTestingBackend) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Text("Test /health")
                            }
                        }

                        Button(
                            onClick = { onSaveBackendUrl(backendDraft) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_backend_button")
                        ) {
                            Text(stringResource(R.string.action_save))
                        }
                    }

                    backendTestMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (msg.startsWith("Connected") || msg.startsWith("Saved") || msg.startsWith("Cleared")) {
                                PulseEmerald
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }

                    Text(
                        text = "API Contract: GET /health • GET /api/search?q=&year=&country= • GET /api/streams?url=&quality=&type=",
                        style = MaterialTheme.typography.labelSmall,
                        color = PulseCyan
                    )
                }
            }

            // Android Scoped Storage Destinations
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SectionLabel(
                        icon = Icons.Filled.FolderSpecial,
                        title = "Android Scoped Storage (Zero-Permission)"
                    )
                    Text(
                        text = "• Videos -> ${stringResource(R.string.scoped_storage_video_path)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "• Audio -> ${stringResource(R.string.scoped_storage_audio_path)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "Downloaded files are automatically indexed into your device Gallery and Music Player via Android MediaStore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
