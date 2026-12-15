package com.savegram.app.ui.result

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.savegram.app.R
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Quality
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.copy
import com.savegram.app.ui.common.date
import com.savegram.app.ui.common.duration
import com.savegram.app.ui.common.openLink
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.toastQueued

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(go: Navigator, vm: ResultViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val done by vm.downloaded.collectAsStateWithLifecycle()
    val event by vm.event.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val gate = rememberDownloadGate()

    LaunchedEffect(event) {
        when (val e = event) {
            null -> return@LaunchedEffect
            is ResultEvent.OpenProfile -> go.profile(e.platform, e.username, replace = true)
            is ResultEvent.Queued -> {
                context.toastQueued(e.count)
                go.back()
            }
        }
        vm.event.value = null
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.result_title)) },
                navigationIcon = { BackButton(go::back) },
                actions = {
                    if (ui.posts.isNotEmpty()) {
                        val all = ui.posts.all { p -> p.media.all { it.key in ui.selected } }
                        TextButton({ vm.selectAll(!all) }) {
                            Text(stringResource(if (all) R.string.select_none else R.string.select_all))
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (ui.posts.isNotEmpty()) {
                Surface(shadowElevation = 8.dp) {
                    Button(
                        { gate(vm::download) }, enabled = ui.selected.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).height(52.dp),
                    ) {
                        Icon(Icons.Default.Download, null)
                        Text(stringResource(R.string.download_selected, ui.selected.size), Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = false, onRefresh = vm::load, modifier = Modifier.padding(padding)) {
            LazyVerticalGrid(
                GridCells.Fixed(3), Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (ui.noLink) full { ErrorView(com.savegram.app.domain.model.ErrorKind.BAD_LINK) }
                ui.posts.forEach { post -> post(post, ui, done, vm, go) }
                items(ui.profiles, span = { GridItemSpan(maxLineSpan) }) { profile ->
                    ListItem(
                        headlineContent = { Text("@${profile.username}") },
                        supportingContent = { Text(profile.platform.label) },
                        leadingContent = { Icon(Icons.Default.PersonSearch, null) },
                        modifier = Modifier.clickable { go.profile(profile.platform, profile.username) },
                    )
                }
                items(ui.failures, span = { GridItemSpan(maxLineSpan) }) { failure ->
                    Column {
                        ErrorView(
                            failure.kind, retryAt = failure.retryAt, onRetry = { vm.retry(failure) },
                            onLogin = { go.login(platformOf(failure.input)) },
                        )
                        Text(
                            failure.input, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodySmall,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // A single story or post may fail while the rest of the page is fine.
                        owner(failure.input)?.let { (platform, name) -> ScanButton(name) { go.profile(platform, name) } }
                    }
                }
                if (ui.remaining > 0) {
                    full {
                        Text(
                            pluralStringResource(R.plurals.analysing, ui.remaining, ui.remaining), Modifier.padding(16.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(6) { Box(Modifier.aspectRatio(1f).skeleton()) }
                }
            }
        }
    }
}

private fun platformOf(input: String) = when {
    "tiktok" in input -> Platform.TIKTOK
    "facebook" in input || "fb." in input -> Platform.FACEBOOK
    else -> Platform.INSTAGRAM
}

private fun owner(input: String): Pair<Platform, String>? = when (val t = LinkParser.parse(input)) {
    is LinkTarget.Post -> t.username?.let { t.platform to it }
    is LinkTarget.Story -> (t.platform to t.username).takeIf { t.platform != Platform.FACEBOOK } // only knows a number there
    else -> null
}

private fun LazyGridScope.full(content: @Composable () -> Unit) = item(span = { GridItemSpan(maxLineSpan) }) { content() }

private fun LazyGridScope.post(post: MediaPost, ui: ResultUi, done: Set<String>, vm: ResultViewModel, go: Navigator) {
    full { PostHeader(post, go) }
    val single = post.items.size == 1
    items(post.media, key = { it.key }, span = { GridItemSpan(if (single) maxLineSpan else 1) }) { choice ->
        MediaCell(choice, single, choice.key in ui.selected, choice.key in done, { vm.toggle(choice.key) }) {
            // A look is enough before downloading; the original is fetched only by the download.
            choice.item.pick(Quality.HD720, watermark = false)?.let { go.viewer(it.url, choice.item.type) }
        }
    }
    full {
        Column(Modifier.padding(bottom = 16.dp)) {
            post.items.filter { it.variants.size > 1 && it.type == MediaType.VIDEO }.forEach { item ->
                VariantPicker(item, ui.variants[item.key], post.items.size > 1) { vm.choose(item, it) }
            }
            post.sounds.forEach { choice ->
                val label = if (choice.extractAudio) R.string.audio_only else R.string.audio_music
                Row(
                    Modifier.fillMaxWidth().clickable { vm.toggle(choice.key) }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(choice.key in ui.selected, { vm.toggle(choice.key) })
                    Text(stringResource(label) + if (choice.extractAudio && post.items.size > 1) " #${choice.item.index + 1}" else "")
                }
            }
        }
    }
}

@Composable
private fun PostHeader(post: MediaPost, go: Navigator) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("@${post.username}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            listOfNotNull(post.platform.label, post.displayName.ifBlank { null }, date(post.takenAt)).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (post.caption.isNotBlank()) {
            Text(
                post.caption, Modifier.clickable { expanded = !expanded },
                maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (post.caption.isNotBlank()) AssistChip({ context.copy(post.caption) }, { Text(stringResource(R.string.copy_caption)) })
            if (post.hashtags.isNotEmpty()) {
                AssistChip({ context.copy(post.hashtags.joinToString(" ")) }, { Text(stringResource(R.string.copy_hashtags)) })
            }
            AssistChip({ context.openLink(post.sourceUrl) }, { Text(stringResource(R.string.open_source)) })
        }
        ScanButton(post.username) { go.profile(post.platform, post.username) }
    }
}

@Composable
private fun ScanButton(username: String, onClick: () -> Unit) {
    FilledTonalButton(onClick, Modifier.fillMaxWidth()) {
        Icon(Icons.Default.PersonSearch, null)
        Text(stringResource(R.string.scan_profile, username), Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MediaCell(choice: Choice, single: Boolean, selected: Boolean, done: Boolean, onToggle: () -> Unit, onOpen: () -> Unit) {
    val item = choice.item
    Box(
        Modifier.then(if (single) Modifier.padding(horizontal = 16.dp).aspectRatio(1f).clip(RoundedCornerShape(16.dp)) else Modifier.aspectRatio(1f))
            .pressable(onOpen),
    ) {
        MediaThumb(item.thumbnailUrl ?: item.variants.firstOrNull()?.url, item.type, Modifier.fillMaxSize(), duration(item.durationSec))
        Surface(Modifier.align(Alignment.TopEnd).padding(4.dp), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f)) {
            Checkbox(selected, { onToggle() })
        }
        if (done) DoneBadge(Modifier.align(Alignment.TopStart))
    }
}

@Composable
fun DoneBadge(modifier: Modifier = Modifier) = Icon(
    Icons.Default.CheckCircle, stringResource(R.string.already_saved), modifier.padding(6.dp), tint = MaterialTheme.colorScheme.primary,
)

@Composable
private fun VariantPicker(item: MediaItem, chosen: MediaVariant?, numbered: Boolean, onChoose: (MediaVariant) -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val marked = stringResource(R.string.with_watermark)
    fun label(v: MediaVariant) = listOfNotNull(
        if (v.width > 0) "${v.width}×${v.height}" else null,
        if (v.sizeBytes > 0) context.size(v.sizeBytes) else null,
        marked.takeIf { v.watermark },
    ).joinToString(" · ").ifEmpty { "${item.variants.indexOf(v) + 1}" }
    Box(Modifier.padding(horizontal = 16.dp)) {
        AssistChip(
            { open = true },
            {
                Text(
                    stringResource(R.string.quality) + (if (numbered) " #${item.index + 1}" else "") + ": " +
                        (chosen?.let(::label) ?: stringResource(R.string.quality_default)),
                )
            },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
        )
        DropdownMenu(open, { open = false }) {
            item.variants.forEach { v -> DropdownMenuItem({ Text(label(v)) }, { open = false; onChoose(v) }) }
        }
    }
}
