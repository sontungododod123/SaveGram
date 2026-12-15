package com.savegram.app.ui.home

import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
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
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.TaskActions
import com.savegram.app.ui.common.TaskRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(private val downloads: DownloadRepository, accounts: AccountRepository) : ViewModel() {
    val accounts = accounts.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recent = downloads.recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val queue = downloads.queue
    val actions = TaskActions(viewModelScope, downloads)

    /** When the last clip that was looked at had been copied. Android announces every read, so each clip is read once. */
    var seenClipAt = 0L

    fun pauseAll() = viewModelScope.launch { downloads.pauseAll() }
    fun resumeAll() = viewModelScope.launch { downloads.resumeAll() }
}

private fun link(platform: Platform, name: String) =
    if (platform == Platform.TIKTOK) "https://www.tiktok.com/@$name" else "https://www.instagram.com/$name/"

@Composable
fun HomeScreen(go: Navigator, vm: HomeViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val recent by vm.recent.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf("") }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var clip by remember { mutableStateOf<String?>(null) }
    var askPlatform by remember { mutableStateOf<List<String>?>(null) }

    val clipboard = context.getSystemService(ClipboardManager::class.java)
    fun clipText(): String = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()

    fun submit(input: String) {
        val links = LinkParser.findAll(input)
        invalid = links.isEmpty()
        if (links.isEmpty()) return
        if (links.any { LinkParser.parse(it) is LinkTarget.Handle }) askPlatform = links
        else go.result(links.joinToString("\n"))
    }

    // Android only lets the app in front read the clipboard, and it is in front once its window has focus.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        val copiedAt = clipboard.primaryClipDescription?.timestamp
        if (!focused || copiedAt == null || copiedAt == vm.seenClipAt) return@LaunchedEffect
        vm.seenClipAt = copiedAt
        clip = LinkParser.findLinks(clipText()).joinToString("\n").ifEmpty { null }
    }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.home_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Platform.entries.forEach { platform ->
                        val account = accounts.find { it.platform == platform && it.active }
                        AssistChip(
                            onClick = { if (account == null) go.login(platform) else go.settings() },
                            label = {
                                Text(
                                    if (account == null) stringResource(R.string.login_to, platform.label)
                                    else stringResource(R.string.logged_in_as, platform.label, account.username),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            },
                            leadingIcon = { Icon(if (account == null) Icons.Default.AccountCircle else Icons.Default.CheckCircle, null) },
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; invalid = false },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3, maxLines = 6,
                    placeholder = { Text(stringResource(R.string.input_placeholder)) },
                    isError = invalid,
                    supportingText = if (invalid) ({ Text(stringResource(R.string.error_bad_link)) }) else null,
                    trailingIcon = if (text.isEmpty()) null else ({
                        IconButton({ text = "" }) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
                    }),
                    shape = RoundedCornerShape(20.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton({ text = clipText(); invalid = false }, Modifier.weight(1f).height(52.dp)) {
                        Icon(Icons.Default.ContentPaste, null)
                        Text(stringResource(R.string.paste), Modifier.padding(start = 8.dp))
                    }
                    Button({ submit(text) }, Modifier.weight(1f).height(52.dp), enabled = text.isNotBlank()) {
                        Icon(Icons.Default.Download, null)
                        Text(stringResource(R.string.download), Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
        clip?.let { found ->
            item {
                Card(
                    Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
                        Text(stringResource(R.string.clip_question), fontWeight = FontWeight.SemiBold)
                        Text(found, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        Row(Modifier.align(Alignment.End)) {
                            TextButton({ clip = null }) { Text(stringResource(R.string.no)) }
                            TextButton({ clip = null; submit(found) }) { Text(stringResource(R.string.download)) }
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.recent), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (recent.any { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED }) {
                    TextButton({ vm.pauseAll() }) { Text(stringResource(R.string.pause_all)) }
                } else if (recent.any { it.status == DownloadStatus.PAUSED }) {
                    TextButton({ vm.resumeAll() }) { Text(stringResource(R.string.resume_all)) }
                }
            }
        }
        if (recent.isEmpty()) item { EmptyView(R.string.recent_empty) }
        items(recent, key = { it.id }) { TaskRow(it, queue.progress[it.id], vm.actions, go, Modifier.animateItem()) }
    }

    askPlatform?.let { links ->
        fun choose(platform: Platform) {
            askPlatform = null
            go.result(
                links.joinToString("\n") { raw ->
                    (LinkParser.parse(raw) as? LinkTarget.Handle)?.let { link(platform, it.username) } ?: raw
                },
            )
        }
        AlertDialog(
            onDismissRequest = { askPlatform = null },
            title = { Text(stringResource(R.string.which_platform)) },
            text = { Text(links.filter { LinkParser.parse(it) is LinkTarget.Handle }.joinToString(", ") { "@" + it.removePrefix("@") }) },
            confirmButton = { TextButton({ choose(Platform.INSTAGRAM) }) { Text(Platform.INSTAGRAM.label) } },
            dismissButton = { TextButton({ choose(Platform.TIKTOK) }) { Text(Platform.TIKTOK.label) } },
        )
    }
}
