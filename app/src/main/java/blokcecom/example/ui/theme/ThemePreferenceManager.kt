package com.example.ui.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class AppThemeMode(
    val storageKey: String,
    val label: String,
    val description: String
) {
    SYSTEM(
        storageKey = "SYSTEM",
        label = "Ikuti Sistem",
        description = "Otomatis mengikuti pengaturan tema perangkat"
    ),
    LIGHT(
        storageKey = "LIGHT",
        label = "Mode Terang",
        description = "Selalu gunakan palet Navy Cobalt terang"
    ),
    DARK(
        storageKey = "DARK",
        label = "Mode Gelap",
        description = "Selalu gunakan palet Navy Cobalt gelap"
    );

    companion object {
        fun fromKey(raw: String?): AppThemeMode {
            return entries.firstOrNull { it.storageKey.equals(raw, ignoreCase = true) } ?: SYSTEM
        }
    }
}

private val Context.themeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "blokce_theme_prefs"
)

class ThemePreferenceManager(private val context: Context) {

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("app_theme_mode")
    }

    val themeModeFlow: Flow<AppThemeMode> = context.applicationContext.themeDataStore.data
        .catch { err ->
            if (err is IOException) {
                emit(emptyPreferences())
            } else {
                throw err
            }
        }
        .map { prefs ->
            AppThemeMode.fromKey(prefs[KEY_THEME_MODE])
        }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.applicationContext.themeDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.storageKey
        }
    }
}
