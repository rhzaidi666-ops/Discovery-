package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "streampulse_prefs")

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val defaultQualityLabel: String = "720p HD",
    val customBackendUrl: String = ""
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DEFAULT_QUALITY = stringPreferencesKey("default_quality")
        val CUSTOM_BACKEND_URL = stringPreferencesKey("custom_backend_url")
    }

    val preferencesFlow: Flow<UserPreferences> = context.dataStore.data.map { prefs ->
        val mode = prefs[Keys.THEME_MODE]?.let { raw ->
            ThemeMode.entries.firstOrNull { it.name == raw }
        } ?: ThemeMode.DARK
        UserPreferences(
            themeMode = mode,
            defaultQualityLabel = prefs[Keys.DEFAULT_QUALITY] ?: "720p HD",
            customBackendUrl = prefs[Keys.CUSTOM_BACKEND_URL].orEmpty()
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDefaultQuality(label: String) {
        context.dataStore.edit { it[Keys.DEFAULT_QUALITY] = label }
    }

    suspend fun setCustomBackendUrl(url: String) {
        context.dataStore.edit { it[Keys.CUSTOM_BACKEND_URL] = url.trim().trimEnd('/') }
    }
}
