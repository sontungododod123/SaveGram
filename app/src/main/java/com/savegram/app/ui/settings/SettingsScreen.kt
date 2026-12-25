package com.savegram.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddBox
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.savegram.app.data.Backup
import com.savegram.app.data.NeedsPassword
import com.savegram.app.data.Restored
import com.savegram.app.data.extractor.FallbackUpdater
import com.savegram.app.data.extractor.YtDlpFallbackExtractor
import com.savegram.app.data.log.AppLog
import com.savegram.app.data.update.AppUpdater
import com.savegram.app.data.update.CheckResult
import com.savegram.app.domain.FileNamer
import com.savegram.app.domain.model.Accent
import com.savegram.app.domain.model.Account
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Quality
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.offerTile
import com.savegram.app.ui.LocalDockRoom
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.BrandLogoBadge
import com.savegram.app.ui.common.LocalFlood
import com.savegram.app.ui.common.PartTitle
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.shareFile
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.lock.AppLock
import com.savegram.app.ui.lock.rememberOwnerCheck
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.available
import com.savegram.app.ui.theme.field
import com.savegram.app.ui.theme.isDark
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val store: SettingsRepository,
    private val accountStore: AccountRepository,
    private val downloads: DownloadRepository,
    private val fallback: FallbackUpdater,
    private val updater: AppUpdater,
    private val backup: Backup,
    private val lock: AppLock,
) : ViewModel() {
    val settings = store.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())
    val accounts = accountStore.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** String resource, finished text or how much was restored, for a toast. */
    val message = MutableStateFlow<Any?>(null)
    val updating = MutableStateFlow(false)
    val checking = MutableStateFlow(false)

    fun update(change: (AppSettings) -> AppSettings) = run { store.update(change) }
    val canLock get() = lock.possible

    /** Whoever turns the lock on is already inside. */
    fun switchLock() = run {
        lock.open()
        store.update { it.copy(locked = !it.locked) }
    }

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
            YtDlpFallbackExtractor.cleanupOrphanedCookieFiles(context.cacheDir)
        }
        message.value = R.string.done
    }

    /** For the logins in the backup that is being saved. Only kept until then. */
    var password: String? = null

    /** The backup whose logins need a password, and whether the last one was wrong. */
    val locked = MutableStateFlow<Pair<Uri, Boolean>?>(null)

    fun backUp(to: Uri, withAccounts: Boolean) = run {
        message.value = try {
            val secret = password.also { password = null }
            // Android ended the app while the person chose a place. A backup without the logins would come as a surprise later.
            if (withAccounts && secret == null) throw IOException("password is gone")
            withContext(Dispatchers.IO) {
                // "t" cuts off what a longer file of the same name had left.
                val file = context.contentResolver.openOutputStream(to, "wt") ?: throw IOException("cannot write")
                file.use { backup.write(it, secret) }
            }
            R.string.backup_done
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("backup", "not written", e)
            R.string.backup_failed
        }
    }

    fun restore(from: Uri, password: String? = null, withAccounts: Boolean = true) = run {
        message.value = try {
            withContext(Dispatchers.IO) {
                val file = context.contentResolver.openInputStream(from) ?: throw IOException("cannot read")
                file.use { backup.read(it, password, withAccounts) }
            }
        } catch (e: NeedsPassword) {
            locked.value = from to e.wrong
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.d("backup", "not read", e)
            R.string.restore_failed
        }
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
    val resources = LocalResources.current
    val dark = MaterialTheme.colorScheme.isDark
    LaunchedEffect(message) {
        when (val it = message) {
            null -> Unit
            is Int -> context.toast(it)
            is Restored -> context.toast(resources.getString(R.string.restore_done, it.pages, it.files, it.accounts))
            else -> context.toast(it.toString())
        }
        vm.message.value = null
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().padding(bottom = LocalDockRoom.current)) {
        Text(
            stringResource(R.string.tab_settings),
            Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp),
            style = MaterialTheme.typography.headlineMedium,
        )

        Section(R.string.section_accounts) {
            Platform.entries.forEach { platform ->
                val accent = Brand.platformColor(platform, dark)
                accounts.filter { it.platform == platform }.forEach { account ->
                    ListItem(
                        headlineContent = { Text(account.username, fontWeight = FontWeight.Medium) },
                        supportingContent = {
                            if (account.expired) Text(stringResource(R.string.session_over), color = MaterialTheme.colorScheme.error) else Text(platform.label)
                        },
                        leadingContent = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RadioButton(account.active, { vm.activate(account) }, Modifier.semantics { contentDescription = account.username })
                                RowIcon(platformIcon(platform), accent)
                            }
                        },
                        trailingContent = { TextButton({ vm.logout(account) }) { Text(stringResource(R.string.logout)) } },
                        modifier = if (account.expired) Modifier.clickable { go.login(platform) } else Modifier,
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
                Item(stringResource(R.string.login_to, platform.label), null, Icons.Default.PersonAdd, accent) { go.login(platform) }
            }
            Toggle(R.string.guest_only, R.string.guest_only_hint, s.guestOnly, Icons.Default.Shield) { v -> vm.update { it.copy(guestOnly = v) } }
            SliderSetting(R.string.cool_down, s.coolDownMinutes, 1..30, R.string.cool_down_hint, Icons.Default.Timer) { v ->
                vm.update { it.copy(coolDownMinutes = v) }
            }
        }

        Section(R.string.section_lock) {
            val check = rememberOwnerCheck { if (it) vm.switchLock() }
            Toggle(R.string.lock, R.string.lock_hint, s.locked, Icons.Default.Fingerprint) { on ->
                if (vm.canLock) check() else if (on) context.toast(R.string.lock_none) else vm.switchLock()
            }
        }

        Section(R.string.pages) {
            ChoiceSetting(
                R.string.watch,
                s.watchHours,
                listOf(0 to R.string.watch_off, 1 to R.string.watch_1, 3 to R.string.watch_3, 6 to R.string.watch_6, 12 to R.string.watch_12),
                Icons.Default.NotificationsActive,
            ) { v -> vm.update { it.copy(watchHours = v) } }
        }

        Section(R.string.section_downloads) {
            TextSetting(R.string.folder, s.folder, stringResource(R.string.folder_hint, s.folder), Icons.Default.Folder) { v ->
                vm.update { it.copy(folder = v) }
            }
            TextSetting(
                R.string.name_template,
                s.nameTemplate,
                FileNamer.name(s.nameTemplate, Platform.TIKTOK, "username", 1_760_000_000, "7301234567890123456", 0) + ".mp4",
                Icons.Default.TextFields,
            ) { v -> vm.update { it.copy(nameTemplate = v) } }
            SliderSetting(R.string.parallel, s.parallel, 1..5, icon = Icons.Default.Speed) { v -> vm.update { it.copy(parallel = v) } }
            ChoiceSetting(
                R.string.quality,
                s.quality,
                listOf(Quality.BEST to R.string.quality_best, Quality.HD720 to R.string.quality_720, Quality.SMALLEST to R.string.quality_small),
                Icons.Default.HighQuality,
            ) { v -> vm.update { it.copy(quality = v) } }
            Toggle(R.string.watermark, R.string.watermark_hint, s.watermark, Icons.Default.WaterDrop) { v -> vm.update { it.copy(watermark = v) } }
            Toggle(R.string.wifi_only, null, s.wifiOnly, Icons.Default.Wifi) { v -> vm.update { it.copy(wifiOnly = v) } }
            Toggle(R.string.auto_share, R.string.auto_share_hint, s.autoDownloadOnShare, Icons.Default.Share) { v ->
                vm.update { it.copy(autoDownloadOnShare = v) }
            }
            // Older versions only let the person add it by hand, in the quick settings themselves.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Item(stringResource(R.string.tile_add), stringResource(R.string.tile_add_hint), Icons.Default.AddBox) { context.offerTile() }
            }
        }

        Section(R.string.section_look) {
            AccentSetting(s.accent) { v -> vm.update { it.copy(accent = v) } }
            ChoiceSetting(
                R.string.theme,
                s.theme,
                listOf(ThemeMode.SYSTEM to R.string.theme_system, ThemeMode.LIGHT to R.string.theme_light, ThemeMode.DARK to R.string.theme_dark),
                Icons.Default.Palette,
            ) { v -> vm.update { it.copy(theme = v) } }
            Toggle(R.string.curtain, R.string.curtain_hint, s.curtain, Icons.Default.AutoAwesome) { v -> vm.update { it.copy(curtain = v) } }
            val language = if (AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("en")) "en" else "vi"
            ChoiceSetting(R.string.language, language, listOf("vi" to R.string.lang_vi, "en" to R.string.lang_en), Icons.Default.Language) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(it))
            }
        }

        Section(R.string.section_data) {
            // Where the file goes is up to the person; Android's own picker needs no permission.
            var withAccounts by rememberSaveable { mutableStateOf(false) }
            var asking by remember { mutableStateOf(false) }
            val write = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { to ->
                if (to != null) vm.backUp(to, withAccounts) else vm.password = null
            }
            val read = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { from -> if (from != null) vm.restore(from) }
            fun pick(launch: () -> Unit) = try { launch() } catch (_: ActivityNotFoundException) { context.toast(R.string.no_app) }
            fun save(password: String?) {
                withAccounts = password != null
                vm.password = password
                pick { write.launch("SaveGram-${LocalDate.now()}.json") }
            }
            Item(stringResource(R.string.backup), stringResource(R.string.backup_hint), Icons.Default.Save) { if (accounts.isEmpty()) save(null) else asking = true }
            if (asking) BackupDialog({ asking = false }) { asking = false; save(it) }
            val locked by vm.locked.collectAsStateWithLifecycle()
            locked?.let { (from, wrong) ->
                RestoreDialog(wrong, { vm.locked.value = null }) { password ->
                    vm.locked.value = null
                    vm.restore(from, password, withAccounts = password != null)
                }
            }
            Item(stringResource(R.string.restore), stringResource(R.string.restore_hint), Icons.Default.Restore) { pick { read.launch(arrayOf("*/*")) } }
            Item(stringResource(R.string.clear_cache), null, Icons.Default.CleaningServices) { vm.clearCache() }
            Confirmed(R.string.clear_history, R.string.clear_history_hint, Icons.Default.DeleteSweep) { vm.clearHistory() }
            Item(
                stringResource(R.string.update_ytdlp),
                stringResource(if (updating) R.string.updating else R.string.update_ytdlp_hint),
                Icons.Default.Update,
            ) { vm.updateFallback() }
            Toggle(R.string.debug_log, R.string.debug_log_hint, s.debugLog, Icons.Default.BugReport) { v -> vm.update { it.copy(debugLog = v) } }
            Item(stringResource(R.string.share_log), null, Icons.AutoMirrored.Filled.Send) {
                val log = AppLog.file()
                if (log == null) context.toast(R.string.no_log)
                else context.shareFile(FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.files", log), "text/plain")
            }
        }

        Section(R.string.section_about) {
            Item(
                stringResource(R.string.update_check),
                if (checking) stringResource(R.string.update_checking) else stringResource(R.string.update_version, BuildConfig.VERSION_NAME),
                Icons.Default.SystemUpdate,
            ) { vm.checkUpdate() }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                BrandLogoBadge(36.dp)
                Text(
                    stringResource(R.string.about_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}

/** A symbol on a round ground, in the colour of the app or of the platform it stands for. */
@Composable
private fun RowIcon(icon: ImageVector, tint: Color = Color.Unspecified) {
    val own = tint == Color.Unspecified
    val ground = if (own) MaterialTheme.colorScheme.primaryContainer else tint.copy(alpha = 0.12f)
    Box(Modifier.size(40.dp).background(ground, CircleShape), Alignment.Center) { Icon(icon, null, Modifier.size(21.dp), if (own) MaterialTheme.colorScheme.onPrimaryContainer else tint) }
}

@Composable
private fun Section(title: Int, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.padding(bottom = 4.dp)) {
    PartTitle(stringResource(title))
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) { Column(Modifier.padding(vertical = 6.dp), content = content) }
}

/** Every colour as it will look: the block, and at its edges the two that belong to it. */
@Composable
private fun AccentSetting(value: Accent, onChange: (Accent) -> Unit) {
    val context = LocalContext.current
    val flood = LocalFlood.current
    Column(Modifier.padding(top = 10.dp, bottom = 6.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RowIcon(Icons.Default.Colorize)
            Column {
                Text(stringResource(R.string.accent), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(value.label), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(
            Modifier.selectableGroup().horizontalScroll(rememberScrollState()).padding(start = 66.dp, end = 12.dp, top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Accent.entries.filter { it.available }.forEach { accent ->
                val field = remember(accent, context) { accent.field(context) }
                val name = stringResource(accent.label)
                val on = accent == value
                var place by remember { mutableStateOf(Offset.Zero) }
                val size = animateDpAsState(if (on) 40.dp else 32.dp, label = "accent")
                Box(
                    Modifier.size(52.dp).onGloballyPositioned { place = it.boundsInRoot().center }.clip(CircleShape)
                        .selectable(on, role = Role.RadioButton) { if (!on) flood.start(place, field) { onChange(accent) } }.semantics { contentDescription = name }
                        .drawBehind {
                            val radius = size.value.toPx() / 2
                            val shift = Offset(3.dp.toPx(), 1.2.dp.toPx())
                            drawCircle(field.first, radius, center - shift)
                            drawCircle(field.second, radius, center + shift)
                            drawCircle(field.base, radius)
                        },
                    Alignment.Center,
                ) {
                    if (on) Icon(Icons.Default.Check, null, Modifier.size(20.dp), Color.White)
                    else if (accent == Accent.PHONE) Icon(Icons.Default.Wallpaper, null, Modifier.size(16.dp), Color.White)
                }
            }
        }
    }
}

private val Accent.label: Int
    get() = when (this) {
        Accent.VIOLET -> R.string.accent_violet
        Accent.LAGOON -> R.string.accent_lagoon
        Accent.FOREST -> R.string.accent_forest
        Accent.EMBER -> R.string.accent_ember
        Accent.PLUM -> R.string.accent_plum
        Accent.NIGHT -> R.string.accent_night
        Accent.PHONE -> R.string.accent_phone
    }

@Composable
private fun Item(
    title: String,
    hint: String?,
    icon: ImageVector,
    tint: Color = Color.Unspecified,
    onClick: () -> Unit,
) = ListItem(
    headlineContent = { Text(title) },
    supportingContent = hint?.let { { Text(it) } },
    leadingContent = { RowIcon(icon, tint) },
    modifier = Modifier.clickable(onClick = onClick),
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
)

@Composable
private fun Toggle(title: Int, hint: Int?, value: Boolean, icon: ImageVector, onChange: (Boolean) -> Unit) = ListItem(
    headlineContent = { Text(stringResource(title)) },
    supportingContent = hint?.let { { Text(stringResource(it)) } },
    leadingContent = { RowIcon(icon) },
    trailingContent = { Switch(value, null) },
    modifier = Modifier.toggleable(value, role = Role.Switch, onValueChange = onChange),
    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
)

@Composable
private fun SliderSetting(
    title: Int,
    value: Int,
    range: IntRange,
    hint: Int? = null,
    icon: ImageVector,
    onChange: (Int) -> Unit,
) {
    var live by remember(value) { mutableFloatStateOf(value.toFloat()) }
    ListItem(
        headlineContent = { Text(stringResource(title, live.roundToInt())) },
        leadingContent = { RowIcon(icon) },
        supportingContent = {
            Column {
                if (hint != null) Text(stringResource(hint))
                val name = stringResource(title, live.roundToInt())
                // Saved on release only: every change of the parallel downloads restarts the download worker.
                Slider(
                    live, { live = it }, Modifier.semantics { contentDescription = name }, valueRange = range.first.toFloat()..range.last.toFloat(), steps = range.last - range.first - 1,
                    onValueChangeFinished = { onChange(live.roundToInt()) },
                )
            }
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun TextSetting(title: Int, value: String, hint: String, icon: ImageVector, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Item(stringResource(title), hint, icon) { open = true }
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
private fun <T> ChoiceSetting(title: Int, value: T, options: List<Pair<T, Int>>, icon: ImageVector, onChange: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Item(stringResource(title), stringResource(options.first { it.first == value }.second), icon) { open = true }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                options.forEach { (option, label) ->
                    ListItem(
                        headlineContent = { Text(stringResource(label)) },
                        leadingContent = { RadioButton(option == value, null) },
                        modifier = Modifier.selectable(option == value, role = Role.RadioButton) { open = false; onChange(option) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Confirmed(title: Int, hint: Int, icon: ImageVector, action: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Item(stringResource(title), stringResource(hint), icon) { open = true }
    if (!open) return
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(hint)) },
        confirmButton = { TextButton({ open = false; action() }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}
