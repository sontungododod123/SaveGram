package com.savegram.app.ui.home

import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.savegram.app.R
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.HOPELESS
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Waiting
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.BrandLogoBadge
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.TaskActions
import com.savegram.app.ui.common.TaskRow
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.previews
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.size
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
    accounts: AccountRepository,
) : ViewModel() {
    val searches = settings.settings.map { it.searches }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val accounts = accounts.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recent = downloads.recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val queue = downloads.queue
    val waiting = downloads.waiting.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val actions = TaskActions(viewModelScope, downloads)

    /** When the last clip that was looked at had been copied. Android announces every read, so each clip is read once. */
    var seenClipAt = 0L

    fun pauseAll() = viewModelScope.launch { downloads.pauseAll() }
    fun resumeAll() = viewModelScope.launch { downloads.resumeAll() }
    fun retryFailed() = viewModelScope.launch { downloads.retryFailed() }
    fun remember(links: List<String>) = viewModelScope.launch { settings.update { it.withSearches(links) } }
    fun forget(link: String) = viewModelScope.launch { settings.update { it.copy(searches = it.searches - link) } }
    fun forgetAll() = viewModelScope.launch { settings.update { it.copy(searches = emptyList()) } }
}

private fun link(platform: Platform, name: String) = when (platform) {
    Platform.TIKTOK -> "https://www.tiktok.com/@$name"
    Platform.INSTAGRAM -> "https://www.instagram.com/$name/"
    Platform.FACEBOOK -> "https://www.facebook.com/$name"
}

private fun label(link: String): String = when (val target = LinkParser.parse(link)) {
    is LinkTarget.Profile -> "@${target.username} · ${target.platform.label}"
    is LinkTarget.Story -> if (target.platform == Platform.FACEBOOK) "Story · Facebook" else "Story @${target.username}"
    is LinkTarget.Highlight -> "Highlight ${target.id}"
    is LinkTarget.Post -> "${target.platform.label} · ${target.username?.let { "@$it" } ?: target.id}"
    else -> link.substringAfter("://")
}

@Composable
private fun Searches(links: List<String>, onOpen: (String) -> Unit, onForget: (String) -> Unit, onClear: () -> Unit, modifier: Modifier) {
    val dark = MaterialTheme.colorScheme.isDark
    Column(modifier) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.searches), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClear) { Text(stringResource(R.string.searches_clear)) }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(links, key = { it }) { link ->
                val target = LinkParser.parse(link)
                val profile = target is LinkTarget.Profile
                val tint = when (target) {
                    is LinkTarget.Profile -> Brand.platformColor(target.platform, dark)
                    is LinkTarget.Post -> Brand.platformColor(target.platform, dark)
                    is LinkTarget.Story -> Brand.platformColor(target.platform, dark)
                    else -> MaterialTheme.colorScheme.primary
                }
                InputChip(
                    selected = false,
                    onClick = { onOpen(link) },
                    shape = CircleShape,
                    colors = InputChipDefaults.inputChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ),
                    border = InputChipDefaults.inputChipBorder(
                        enabled = true,
                        selected = false,
                        borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
                    label = { Text(label(link), Modifier.widthIn(max = 220.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut),
                    leadingIcon = { Icon(if (profile) Icons.Default.AccountCircle else Icons.Default.Link, null, Modifier.size(18.dp), tint = tint) },
                    trailingIcon = {
                        IconButton({ onForget(link) }, Modifier.size(28.dp)) {
                            Icon(Icons.Default.Clear, stringResource(R.string.searches_forget), Modifier.size(16.dp))
                        }
                    },
                )
            }
        }
    }
}

@Composable
fun HomeScreen(go: Navigator, vm: HomeViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val dark = MaterialTheme.colorScheme.isDark
    val recent by vm.recent.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val waiting by vm.waiting.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val searches by vm.searches.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var focusedInput by remember { mutableStateOf(false) }
    var clip by remember { mutableStateOf<String?>(null) }
    var askPlatform by remember { mutableStateOf<List<String>?>(null) }

    val clipboard = context.getSystemService(ClipboardManager::class.java)
    fun clipText(): String = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()

    fun open(links: List<String>) {
        vm.remember(links)
        // A profile needs no analysing, so the screen in between is skipped.
        val only = links.singleOrNull()?.let(LinkParser::parse)
        if (only is LinkTarget.Profile) go.profile(only.platform, only.username) else go.result(links.joinToString("\n"))
    }

    fun submit(input: String) {
        val links = LinkParser.findAll(input)
        invalid = links.isEmpty()
        if (links.isEmpty()) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (links.any { LinkParser.parse(it) is LinkTarget.Handle }) askPlatform = links
        else open(links)
    }

    // Android only lets the app in front read the clipboard, and it is in front once its window has focus.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        val copiedAt = clipboard.primaryClipDescription?.timestamp
        if (!focused || copiedAt == null || copiedAt == vm.seenClipAt) return@LaunchedEffect
        vm.seenClipAt = copiedAt
        clip = LinkParser.findLinks(clipText()).joinToString("\n").ifEmpty { null }
    }

    val cardBorder by animateColorAsState(
        when {
            invalid -> MaterialTheme.colorScheme.error
            focusedInput -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        },
        label = "inputBorder",
    )
    val runningTasks = recent.any { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED }

    // The button lights up once there is something it can download.
    val ready = remember(text) { LinkParser.findAll(text).isNotEmpty() }
    val scheme = MaterialTheme.colorScheme
    val glow = animateFloatAsState(if (ready) 1f else 0f, Motion.touch, label = "ready")
    val buttonColor by animateColorAsState(if (ready) scheme.primary else scheme.primaryContainer, Motion.light, label = "button")
    val buttonText by animateColorAsState(if (ready) scheme.onPrimary else scheme.onPrimaryContainer, Motion.light, label = "buttonText")
    val entrance = rememberEntrance()

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BrandLogoBadge(42.dp)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
                        Text(
                            stringResource(R.string.home_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Platform.entries.forEach { platform ->
                        val account = accounts.find { it.platform == platform && it.active }
                        val accent = Brand.platformColor(platform, dark)
                        Surface(
                            modifier = Modifier.pressable { if (account == null) go.login(platform) else go.settings() },
                            shape = CircleShape,
                            color = if (account != null) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(
                                1.dp,
                                if (account != null) accent.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            ),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    if (account == null) platformIcon(platform) else Icons.Default.CheckCircle,
                                    null,
                                    Modifier.size(15.dp),
                                    tint = if (account == null) accent else Brand.successColor(dark),
                                )
                                Text(
                                    if (account == null) stringResource(R.string.login_to, platform.label)
                                    else stringResource(R.string.logged_in_as, platform.label, account.username),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (account == null) MaterialTheme.colorScheme.onSurface else accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = if (dark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(if (focusedInput || invalid) 1.5.dp else 1.dp, cardBorder),
                    shadowElevation = if (dark) 0.dp else 2.dp,
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { text = it; invalid = false },
                            modifier = Modifier.fillMaxWidth().onFocusChanged { focusedInput = it.isFocused },
                            minLines = 2,
                            maxLines = 5,
                            placeholder = { Text(stringResource(R.string.input_placeholder)) },
                            isError = invalid,
                            supportingText = if (invalid) ({ Text(stringResource(R.string.error_bad_link)) }) else null,
                            trailingIcon = {
                                AnimatedVisibility(text.isNotEmpty(), enter = Motion.iconIn, exit = Motion.iconOut) {
                                    IconButton({ text = ""; invalid = false }) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f),
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f),
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                errorBorderColor = Color.Transparent,
                            ),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(
                                {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    text = clipText()
                                    invalid = false
                                },
                                Modifier.weight(1f).height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Default.ContentPaste, null, Modifier.size(18.dp))
                                Text(stringResource(R.string.paste), Modifier.padding(start = 8.dp))
                            }
                            Button(
                                { submit(text) },
                                Modifier.weight(1f).height(48.dp).graphicsLayer {
                                    // Swells while it lights up and is back to its size at the end.
                                    scaleX = 1f + 0.2f * glow.value * (1f - glow.value)
                                    scaleY = scaleX
                                    shadowElevation = 6.dp.toPx() * glow.value.coerceAtLeast(0f)
                                    shape = RoundedCornerShape(14.dp)
                                    spotShadowColor = scheme.primary
                                },
                                enabled = text.isNotBlank(),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = buttonColor, contentColor = buttonText),
                            ) {
                                Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                                Text(stringResource(R.string.download), Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                }
            }
        }

        item("clip") {
            AnimatedVisibility(visible = clip != null, enter = Motion.revealIn, exit = Motion.revealOut) {
                clip?.let { found ->
                    Surface(
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    ) {
                        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Default.Link, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.clip_question), style = MaterialTheme.typography.titleSmall)
                                Text(
                                    found,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(Modifier.align(Alignment.End)) {
                                    TextButton({ clip = null }) { Text(stringResource(R.string.no)) }
                                    TextButton({ clip = null; submit(found) }) { Text(stringResource(R.string.download)) }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (searches.isNotEmpty()) {
            item("searches") {
                Searches(searches, { open(listOf(it)) }, vm::forget, vm::forgetAll, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut))
            }
        }

        item("speed") {
            val speed = queue.bytesPerSecond
            AnimatedVisibility(visible = runningTasks && (speed > 0 || waiting != null), enter = Motion.revealIn, exit = Motion.revealOut) {
                Surface(
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ) {
                    Row(
                        Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val reason = waiting.takeIf { speed == 0L }
                        Icon(if (reason == null) Icons.Default.Download else Icons.Default.WifiOff, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(
                            when (reason) {
                                null -> "${context.size(speed)}/s"
                                Waiting.WIFI -> stringResource(R.string.waiting_wifi)
                                Waiting.NETWORK -> stringResource(R.string.waiting_network)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        item("recent") {
            Row(
                Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.recent), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (runningTasks) {
                    TextButton({ vm.pauseAll() }) { Text(stringResource(R.string.pause_all)) }
                } else if (recent.any { it.status == DownloadStatus.PAUSED }) {
                    TextButton({ vm.resumeAll() }) { Text(stringResource(R.string.resume_all)) }
                } else if (recent.any { it.status == DownloadStatus.FAILED && it.error !in HOPELESS }) {
                    TextButton({ vm.retryFailed() }) { Text(stringResource(R.string.retry_failed)) }
                }
            }
        }

        if (recent.isEmpty()) item { EmptyView(R.string.recent_empty, icon = Icons.Outlined.CloudDownload) }
        itemsIndexed(recent, key = { _, task -> task.id }) { index, task ->
            TaskRow(task, queue.progress[task.id], vm.actions, { go.viewer(recent.previews(), it) }, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index))
        }
    }

    askPlatform?.let { links ->
        fun choose(platform: Platform) {
            askPlatform = null
            open(links.map { raw -> (LinkParser.parse(raw) as? LinkTarget.Handle)?.let { link(platform, it.username) } ?: raw })
        }
        AlertDialog(
            onDismissRequest = { askPlatform = null },
            title = { Text(stringResource(R.string.which_platform)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        links.filter { LinkParser.parse(it) is LinkTarget.Handle }.joinToString(", ") { "@" + it.removePrefix("@") },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Platform.entries.forEach { platform ->
                        val accent = Brand.platformColor(platform, dark)
                        Surface(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { choose(platform) },
                            shape = RoundedCornerShape(14.dp),
                            color = accent.copy(alpha = 0.12f),
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Icon(platformIcon(platform), null, Modifier.size(20.dp), tint = accent)
                                Text(platform.label, style = MaterialTheme.typography.titleSmall, color = accent)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton({ askPlatform = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
