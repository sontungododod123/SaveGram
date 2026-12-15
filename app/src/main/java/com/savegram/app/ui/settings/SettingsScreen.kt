package com.savegram.app.ui.settings

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.os.LocaleListCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import com.savegram.app.BuildConfig
import com.savegram.app.R
import com.savegram.app.data.extractor.FallbackUpdater
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.update.AppUpdater
import com.savegram.app.data.update.CheckResult
import com.savegram.app.domain.FileNamer
import com.savegram.app.domain.model.Account
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Quality
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.shareFile
import com.savegram.app.ui.common.toast
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: SettingsRepository,
    private val accountStore: AccountRepository,
    private val downloads: DownloadRepository,
    private val fallback: FallbackUpdater,
    private val updater: AppUpdater,
) : ViewModel() {
    val settings = store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    val accounts = accountStore.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** String resource, or finished text, for a toast. */
    val message = MutableStateFlow<Any?>(null)
    val updating = MutableStateFlow(false)
    val checking = MutableStateFlow(false)

    fun update(change: (AppSettings) -> AppSettings) = run { store.update(change) }
    fun activate(account: Account) = run { accountStore.activate(account) }
    fun logout(account: Account) = run { accountStore.logout(account) }

    fun clearHistory() = run {
        downloads.clearHistory()
        message.value = R.string.done
    }

    fun clearCache() = run {
        withContext(Dispatchers.IO) {
            SingletonImageLoader.get(context).run {
                memoryCache?.clear()
                diskCache?.clear()
            }
            AppLog.clear()
        }
        message.value = R.string.done
    }

    fun updateFallback() {
        if (updating.value) return
        updating.value = true
        run {
            message.value = try {
                "yt-dlp " + fallback.update().orEmpty()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.d("yt-dlp", "update failed", e)
                R.string.error_network
            } finally {
                updating.value = false
            }
        }
    }

    fun checkUpdate() {
        if (checking.value) return
        checking.value = true
        run {
            try {
                message.value = when (updater.checkNow()) {
                    CheckResult.NEWER -> null // the update screen takes over
                    CheckResult.CURRENT -> R.string.update_current
                    CheckResult.FAILED -> R.string.error_network
                    CheckResult.OFF -> R.string.update_off
                }
            } finally {
                checking.value = false
            }
        }
    }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }
}

@Composable
fun SettingsScreen(go: Navigator, vm: SettingsViewModel = hiltViewModel()) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val updating by vm.updating.collectAsStateWithLifecycle()
    val checking by vm.checking.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(message) {
        message?.let { if (it is Int) context.toast(it) else context.toast(it.toString()) }
        vm.message.value = null
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding()) {
        Text(
            stringResource(R.string.tab_settings), Modifier.padding(16.dp),
            style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
        )

        Section(R.string.section_accounts) {
            Platform.entries.forEach { platform ->
                accounts.filter { it.platform == platform }.forEach { account ->
                    ListItem(
                        headlineContent = { Text(account.username) },
                        supportingContent = { Text(platform.label) },
                        leadingContent = { RadioButton(account.active, { vm.activate(account) }) },
                        trailingContent = { TextButton({ vm.logout(account) }) { Text(stringResource(R.string.logout)) } },
                    )
                }
                Item(stringResource(R.string.login_to, platform.label), null) { go.login(platform) }
            }
            Toggle(R.string.guest_only, R.string.guest_only_hint, s.instagramGuestOnly) { v -> vm.update { it.copy(instagramGuestOnly = v) } }
            SliderSetting(R.string.cool_down, s.coolDownMinutes, 1..30, R.string.cool_down_hint) { v -> vm.update { it.copy(coolDownMinutes = v) } }
        }

        Section(R.string.section_downloads) {
            TextSetting(R.string.folder, s.folder, stringResource(R.string.folder_hint, s.folder)) { v -> vm.update { it.copy(folder = v) } }
            TextSetting(
                R.string.name_template, s.nameTemplate,
                FileNamer.name(s.nameTemplate, Platform.TIKTOK, "username", 1_760_000_000, "7301234567890123456", 0) + ".mp4",
            ) { v -> vm.update { it.copy(nameTemplate = v) } }
            SliderSetting(R.string.parallel, s.parallel, 1..5) { v -> vm.update { it.copy(parallel = v) } }
            ChoiceSetting(
                R.string.quality, s.quality,
                listOf(Quality.BEST to R.string.quality_best, Quality.HD720 to R.string.quality_720, Quality.SMALLEST to R.string.quality_small),
            ) { v -> vm.update { it.copy(quality = v) } }
            Toggle(R.string.watermark, R.string.watermark_hint, s.watermark) { v -> vm.update { it.copy(watermark = v) } }
            Toggle(R.string.wifi_only, null, s.wifiOnly) { v -> vm.update { it.copy(wifiOnly = v) } }
            Toggle(R.string.auto_share, R.string.auto_share_hint, s.autoDownloadOnShare) { v -> vm.update { it.copy(autoDownloadOnShare = v) } }
        }

        Section(R.string.section_look) {
            ChoiceSetting(
                R.string.theme, s.theme,
                listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark),
            ) { v -> vm.update { it.copy(theme = v) } }
            val language = if (AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("en")) "en" else "vi"
            ChoiceSetting(R.string.language, language, listOf("vi" to R.string.lang_vi, "en" to R.string.lang_en)) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it))
            }
        }

        Section(R.string.section_data) {
            Item(stringResource(R.string.clear_cache), null) { vm.clearCache() }
            Confirmed(R.string.clear_history, R.string.clear_history_hint) { vm.clearHistory() }
            Item(stringResource(R.string.update_ytdlp), stringResource(if (updating) R.string.updating else R.string.update_ytdlp_hint)) { vm.updateFallback() }
            Toggle(R.string.debug_log, R.string.debug_log_hint, s.debugLog) { v -> vm.update { it.copy(debugLog = v) } }
            Item(stringResource(R.string.share_log), null) {
                val log = AppLog.file()
                if (log == null) context.toast(R.string.no_log)
                else context.shareFile(FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", log), "text/plain")
            }
        }

        Section(R.string.section_about) {
            Item(
                stringResource(R.string.update_check),
                if (checking) stringResource(R.string.update_checking) else stringResource(R.string.update_version, BuildConfig.VERSION_NAME),
            ) { vm.checkUpdate() }
            Text(
                stringResource(R.string.about_text), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) = Column {
    Text(
        stringResource(title), Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
    )
    content()
    HorizontalDivider(Modifier.padding(top = 8.dp))
}

@Composable
private fun Item(title: String, hint: String?, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(title) }, supportingContent = hint?.let { { Text(it) } }, modifier = Modifier.clickable(onClick = onClick),
)

@Composable
private fun Toggle(title: Int, hint: Int?, value: Boolean, onChange: (Boolean) -> Unit) = ListItem(
    headlineContent = { Text(stringResource(title)) },
    supportingContent = hint?.let { { Text(stringResource(it)) } },
    trailingContent = { Switch(value, onChange) },
    modifier = Modifier.clickable { onChange(!value) },
)

@Composable
private fun SliderSetting(title: Int, value: Int, range: IntRange, hint: Int? = null, onChange: (Int) -> Unit) {
    var live by remember(value) { mutableFloatStateOf(value.toFloat()) }
    ListItem(
        headlineContent = { Text(stringResource(title, live.roundToInt())) },
        supportingContent = {
            Column {
                if (hint != null) Text(stringResource(hint))
                // Saved on release only: every change of the parallel downloads restarts the download worker.
                Slider(
                    live, { live = it }, valueRange = range.first.toFloat()..range.last.toFloat(), steps = range.last - range.first - 1,
                    onValueChangeFinished = { onChange(live.roundToInt()) },
                )
            }
        },
    )
}

@Composable
private fun TextSetting(title: Int, value: String, hint: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Item(stringResource(title), hint) { open = true }
    if (!open) return
    var text by remember { mutableStateOf(value) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
                supportingText = if (title == R.string.name_template) ({ Text("{platform} {username} {date} {id} {index}") }) else null,
            )
        },
        confirmButton = { TextButton({ open = false; onChange(text) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun <T> ChoiceSetting(title: Int, value: T, options: List<Pair<T, Int>>, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Item(stringResource(title), stringResource(options.first { it.first == value }.second)) { open = true }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(title)) },
        text = {
            Column {
                options.forEach { (option, label) ->
                    ListItem(
                        headlineContent = { Text(stringResource(label)) },
                        leadingContent = { RadioButton(option == value, null) },
                        modifier = Modifier.clickable { open = false; onChange(option) },
                    )
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Confirmed(title: Int, hint: Int, action: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Item(stringResource(title), stringResource(hint)) { open = true }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(hint)) },
        confirmButton = { TextButton({ open = false; action() }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
