package com.savegram.app.data.settings

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.savegram.app.domain.FileNamer
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.Quality
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A damaged file is replaced, or the app could never be started again. */
private val Context.store by preferencesDataStore("settings", ReplaceFileCorruptionHandler { emptyPreferences() })

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val context: Context) : SettingsRepository {
    override val settings: Flow<AppSettings> = context.store.data.map(::read).distinctUntilChanged()

    override suspend fun update(change: (AppSettings) -> AppSettings) {
        context.store.edit { prefs ->
            val s = change(read(prefs))
            prefs[FOLDER] = FileNamer.sanitize(s.folder).ifEmpty { AppSettings().folder }
            prefs[TEMPLATE] = s.nameTemplate.ifBlank { FileNamer.DEFAULT_TEMPLATE }
            prefs[PARALLEL] = s.parallel.coerceIn(1, 5)
            prefs[QUALITY] = s.quality.name
            prefs[WATERMARK] = s.watermark
            prefs[WIFI_ONLY] = s.wifiOnly
            prefs[AUTO_SHARE] = s.autoDownloadOnShare
            prefs[THEME] = s.theme.name
            prefs[DEBUG_LOG] = s.debugLog
            prefs[GUEST_ONLY] = s.guestOnly
            prefs[COOL_DOWN] = s.coolDownMinutes.coerceIn(1, 30)
            prefs[CHECK_STORIES] = s.checkStories
            prefs[SEARCHES] = s.searches.joinToString("\n")
        }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            folder = p[FOLDER] ?: d.folder,
            nameTemplate = p[TEMPLATE] ?: d.nameTemplate,
            parallel = p[PARALLEL] ?: d.parallel,
            quality = Quality.entries.find { it.name == p[QUALITY] } ?: d.quality,
            watermark = p[WATERMARK] ?: d.watermark,
            wifiOnly = p[WIFI_ONLY] ?: d.wifiOnly,
            autoDownloadOnShare = p[AUTO_SHARE] ?: d.autoDownloadOnShare,
            theme = ThemeMode.entries.find { it.name == p[THEME] } ?: d.theme,
            debugLog = p[DEBUG_LOG] ?: d.debugLog,
            guestOnly = p[GUEST_ONLY] ?: d.guestOnly,
            coolDownMinutes = p[COOL_DOWN] ?: d.coolDownMinutes,
            checkStories = p[CHECK_STORIES] ?: d.checkStories,
            // Versions up to 1.0.12 cut Facebook links short; those lead nowhere.
            searches = p[SEARCHES].orEmpty().lines().filter { LinkParser.parse(it) != null },
        )
    }

    private companion object {
        val FOLDER = stringPreferencesKey("folder")
        val TEMPLATE = stringPreferencesKey("template")
        val PARALLEL = intPreferencesKey("parallel")
        val QUALITY = stringPreferencesKey("quality")
        val WATERMARK = booleanPreferencesKey("watermark")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val AUTO_SHARE = booleanPreferencesKey("auto_share")
        val THEME = stringPreferencesKey("theme")
        val DEBUG_LOG = booleanPreferencesKey("debug_log")
        val GUEST_ONLY = booleanPreferencesKey("instagram_guest_only")
        val COOL_DOWN = intPreferencesKey("cool_down")
        val CHECK_STORIES = booleanPreferencesKey("check_stories")
        val SEARCHES = stringPreferencesKey("searches")
    }
}
