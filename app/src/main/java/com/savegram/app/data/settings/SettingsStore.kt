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
import com.savegram.app.domain.model.Accent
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
            val before = read(prefs)
            val s = change(before)
            val folder = FileNamer.sanitize(s.folder).ifEmpty { AppSettings().folder }
            prefs[FOLDER] = folder
            prefs[EARLIER_FOLDERS] = (s.earlierFolders + before.folder).distinct().filter { it != folder }.joinToString("\n")
            prefs[TEMPLATE] = s.nameTemplate.ifBlank { FileNamer.DEFAULT_TEMPLATE }
            prefs[PARALLEL] = s.parallel.coerceIn(1, 5)
            prefs[QUALITY] = s.quality.name
            prefs[WATERMARK] = s.watermark
            prefs[WIFI_ONLY] = s.wifiOnly
            prefs[AUTO_SHARE] = s.autoDownloadOnShare
            prefs[THEME] = s.theme.name
            prefs[ACCENT] = s.accent.name
            prefs[DEBUG_LOG] = s.debugLog
            prefs[GUEST_ONLY] = s.guestOnly
            prefs[COOL_DOWN] = s.coolDownMinutes.coerceIn(1, 30)
            prefs[CHECK_STORIES] = s.checkStories
            prefs[WATCH_HOURS] = s.watchHours
            prefs[CURTAIN] = s.curtain
            prefs[LOCKED] = s.locked
            prefs[CELLS] = s.cells
            prefs[FEED_AUTO] = s.feedAuto
            prefs[NEWS_SEEN] = s.newsSeen
            prefs[RECAP_SEEN] = s.recapSeen
            prefs[SEARCHES] = s.searches.joinToString("\n")
        }
    }

    private fun read(p: Preferences): AppSettings {
        val d = AppSettings()
        return AppSettings(
            folder = p[FOLDER] ?: d.folder,
            earlierFolders = p[EARLIER_FOLDERS].orEmpty().lines().filter { it.isNotEmpty() },
            nameTemplate = p[TEMPLATE] ?: d.nameTemplate,
            parallel = p[PARALLEL] ?: d.parallel,
            quality = Quality.entries.find { it.name == p[QUALITY] } ?: d.quality,
            watermark = p[WATERMARK] ?: d.watermark,
            wifiOnly = p[WIFI_ONLY] ?: d.wifiOnly,
            autoDownloadOnShare = p[AUTO_SHARE] ?: d.autoDownloadOnShare,
            theme = ThemeMode.entries.find { it.name == p[THEME] } ?: d.theme,
            accent = Accent.entries.find { it.name == p[ACCENT] } ?: d.accent,
            debugLog = p[DEBUG_LOG] ?: d.debugLog,
            guestOnly = p[GUEST_ONLY] ?: d.guestOnly,
            coolDownMinutes = p[COOL_DOWN] ?: d.coolDownMinutes,
            checkStories = p[CHECK_STORIES] ?: d.checkStories,
            watchHours = p[WATCH_HOURS]?.takeIf { it in AppSettings.WATCH_HOURS } ?: d.watchHours,
            curtain = p[CURTAIN] ?: d.curtain,
            locked = p[LOCKED] ?: d.locked,
            cells = p[CELLS] ?: d.cells,
            feedAuto = p[FEED_AUTO] ?: d.feedAuto,
            newsSeen = p[NEWS_SEEN] ?: d.newsSeen,
            recapSeen = p[RECAP_SEEN] ?: d.recapSeen,
            // Versions up to 1.0.12 cut Facebook links short; those lead nowhere.
            searches = p[SEARCHES].orEmpty().lines().filter { LinkParser.parse(it) != null },
        )
    }

    private companion object {
        val FOLDER = stringPreferencesKey("folder")
        val EARLIER_FOLDERS = stringPreferencesKey("earlier_folders")
        val TEMPLATE = stringPreferencesKey("template")
        val PARALLEL = intPreferencesKey("parallel")
        val QUALITY = stringPreferencesKey("quality")
        val WATERMARK = booleanPreferencesKey("watermark")
        val WIFI_ONLY = booleanPreferencesKey("wifi_only")
        val AUTO_SHARE = booleanPreferencesKey("auto_share")
        val THEME = stringPreferencesKey("theme")
        val ACCENT = stringPreferencesKey("accent")
        val DEBUG_LOG = booleanPreferencesKey("debug_log")
        val GUEST_ONLY = booleanPreferencesKey("instagram_guest_only")
        val COOL_DOWN = intPreferencesKey("cool_down")
        val CHECK_STORIES = booleanPreferencesKey("check_stories")
        val WATCH_HOURS = intPreferencesKey("watch_hours")
        val CURTAIN = booleanPreferencesKey("curtain")
        val LOCKED = booleanPreferencesKey("locked")
        val CELLS = intPreferencesKey("cells")
        val FEED_AUTO = booleanPreferencesKey("feed_auto")
        val NEWS_SEEN = intPreferencesKey("news_seen")
        val RECAP_SEEN = stringPreferencesKey("recap_seen")
        val SEARCHES = stringPreferencesKey("searches")
    }
}
