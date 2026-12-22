package com.savegram.app.ui.result

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.Entrance
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.PlatformPill
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.copy
import com.savegram.app.ui.common.date
import com.savegram.app.ui.common.duration
import com.savegram.app.ui.common.openLink
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.toastQueued
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import com.savegram.app.ui.viewer.Preview

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(go: Navigator, vm: ResultViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val done by vm.downloaded.collectAsStateWithLifecycle()
    val event by vm.event.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val gate = rememberDownloadGate()
    val dark = MaterialTheme.colorScheme.isDark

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

    val entrance = rememberEntrance()
    val previews = remember(ui.posts, ui.variants) {
        ui.posts.flatMap { post -> post.media.mapNotNull { it.preview(ui.variants[it.item.key], post.items.size == 1)?.let { preview -> it.key to preview } } }.toMap()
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
            AnimatedVisibility(visible = ui.posts.isNotEmpty(), enter = Motion.barIn, exit = Motion.barOut) {
                Surface(
                    shadowElevation = 8.dp,
                    color = if (dark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                    Column {
                        HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Button(
                            { gate(vm::download) },
                            enabled = ui.selected.isNotEmpty(),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp).height(52.dp),
                        ) {
                            Icon(Icons.Default.Download, null, Modifier.size(20.dp))
                            Text(stringResource(R.string.download_selected, ui.selected.size), Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = false, onRefresh = vm::load, modifier = Modifier.padding(padding)) {
            LazyVerticalGrid(
                GridCells.Adaptive(102.dp), // three on a phone
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (ui.noLink) full("noLink") { ErrorView(com.savegram.app.domain.model.ErrorKind.BAD_LINK) }
                var before = 0
                ui.posts.forEach { post ->
                    post(post, ui, done, vm, go, dark, previews, entrance, before)
                    before += post.items.size
                }
                items(ui.profiles, key = { "p${it.platform}${it.username}" }, span = { GridItemSpan(maxLineSpan) }) { profile ->
                    Surface(
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).fillMaxWidth().padding(vertical = 4.dp).clickable { go.profile(profile.platform, profile.username) },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        ListItem(
                            headlineContent = { Text("@${profile.username}", fontWeight = FontWeight.SemiBold) },
                            supportingContent = { Text(profile.platform.label) },
                            leadingContent = { Icon(Icons.Default.PersonSearch, null, tint = MaterialTheme.colorScheme.primary) },
                        )
                    }
                }
                items(ui.failures.size, key = { "f$it" }, span = { GridItemSpan(maxLineSpan) }) { index ->
                    val failure = ui.failures[index]
                    Column(Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ErrorView(
                            failure.kind, retryAt = failure.retryAt, onRetry = { vm.retry(failure) },
                            onLogin = { go.login(platformOf(failure.input)) },
                        )
                        Text(
                            failure.input,
                            Modifier.padding(horizontal = 20.dp),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        // A single story or post may fail while the rest of the page is fine.
                        owner(failure.input)?.let { (platform, name) ->
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                ScanButton(name) { go.profile(platform, name) }
                            }
                        }
                    }
                }
                if (ui.remaining > 0) {
                    full("analysing") {
                        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                pluralStringResource(R.plurals.analysing, ui.remaining, ui.remaining),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Box(Modifier.fillMaxWidth().height(212.dp).skeleton(RoundedCornerShape(20.dp)))
                        }
                    }
                    items(6, key = { "s$it" }) {
                        Box(Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).aspectRatio(1f).skeleton(RoundedCornerShape(ThumbCorner)))
                    }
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

private fun LazyGridScope.full(key: String, content: @Composable () -> Unit) = item(key, { GridItemSpan(maxLineSpan) }) {
    Box(Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) { content() }
}

private fun LazyGridScope.post(
    post: MediaPost,
    ui: ResultUi,
    done: Set<String>,
    vm: ResultViewModel,
    go: Navigator,
    dark: Boolean,
    previews: Map<String, Preview>,
    entrance: Entrance,
    before: Int,
) {
    full("h${post.id}") { PostHeader(post, go, dark) }
    val single = post.items.size == 1
    itemsIndexed(post.media, key = { _, it -> it.key }, span = { _, _ -> GridItemSpan(if (single) maxLineSpan else 1) }) { index, choice ->
        val key = choice.key
        val preview = previews[key]
        MediaCell(
            choice.item, single, preview?.thumbnail, key in ui.selected, key in done, preview?.uri, { vm.toggle(key) },
            Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, before + index),
        ) {
            preview?.let { go.viewer(previews.values.toList(), it.uri) }
        }
    }
    val hasVariants = post.items.any { it.variants.size > 1 && it.type == MediaType.VIDEO }
    val hasSounds = post.sounds.isNotEmpty()
    if (hasVariants || hasSounds) {
        full("o${post.id}") {
            Surface(
                Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp),
                shape = RoundedCornerShape(18.dp),
                color = if (dark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    post.items.filter { it.variants.size > 1 && it.type == MediaType.VIDEO }.forEach { item ->
                        VariantPicker(item, ui.variants[item.key], post.items.size > 1) { vm.choose(item, it) }
                    }
                    post.sounds.forEach { choice ->
                        val label = if (choice.extractAudio) R.string.audio_only else R.string.audio_music
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.toggle(choice.key) }.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(choice.key in ui.selected, { vm.toggle(choice.key) })
                            Icon(Icons.Default.MusicNote, null, Modifier.size(16.dp).padding(end = 2.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(
                                stringResource(label) + if (choice.extractAudio && post.items.size > 1) " #${choice.item.index + 1}" else "",
                                Modifier.padding(start = 6.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }
    }
}

private val MediaItem.thumbnail get() = thumbnailUrl ?: variants.firstOrNull()?.url

/** A look is enough before downloading; the original is fetched only by the download. */
private fun Choice.preview(variant: MediaVariant?, single: Boolean): Preview? = item.pick(Quality.HD720, watermark = false)?.url?.let {
    // Over the whole width the small picture of a grid would be blurred.
    val large = if (item.type == MediaType.IMAGE) it else item.posterUrl ?: item.thumbnail ?: it
    Preview(it, item.type, if (single) large else item.thumbnail ?: it, large, request = DownloadRequest(item, variant))
}

@Composable
private fun PostHeader(post: MediaPost, go: Navigator, dark: Boolean) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val accent = Brand.platformColor(post.platform, dark)

    Surface(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 6.dp),
        shape = RoundedCornerShape(20.dp),
        color = if (dark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        post.username.firstOrNull()?.uppercase() ?: "@",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("@${post.username}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(post.displayName.ifBlank { null }, date(post.takenAt)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                PlatformPill(post.platform)
            }
            if (post.caption.isNotBlank()) {
                Text(
                    post.caption,
                    Modifier.animateContentSize(Motion.sizeGentle).clickable { expanded = !expanded },
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (post.caption.isNotBlank()) {
                    AssistChip(
                        { context.copy(post.caption) },
                        { Text(stringResource(R.string.copy_caption)) },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, null, Modifier.size(16.dp)) },
                        shape = CircleShape,
                    )
                }
                if (post.hashtags.isNotEmpty()) {
                    AssistChip(
                        { context.copy(post.hashtags.joinToString(" ")) },
                        { Text(stringResource(R.string.copy_hashtags)) },
                        leadingIcon = { Icon(Icons.Default.Tag, null, Modifier.size(16.dp)) },
                        shape = CircleShape,
                    )
                }
                AssistChip(
                    { context.openLink(post.sourceUrl) },
                    { Text(stringResource(R.string.open_source)) },
                    leadingIcon = { Icon(Icons.Default.OpenInNew, null, Modifier.size(16.dp)) },
                    shape = CircleShape,
                )
            }
            ScanButton(post.username) { go.profile(post.platform, post.username) }
        }
    }
}

@Composable
private fun ScanButton(username: String, onClick: () -> Unit) {
    FilledTonalButton(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
        Icon(Icons.Default.PersonSearch, null, Modifier.size(18.dp))
        Text(stringResource(R.string.scan_profile, username), Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun MediaCell(
    item: MediaItem,
    single: Boolean,
    picture: String?,
    selected: Boolean,
    done: Boolean,
    preview: String?,
    onToggle: () -> Unit,
    modifier: Modifier,
    onOpen: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scale by animateFloatAsState(if (selected) 0.94f else 1f, Motion.touch, label = "pickScale")
    val corner = if (single) 20.dp else ThumbCorner
    val shape = RoundedCornerShape(corner)

    Box(
        modifier
            // On a wide screen a single picture would be larger than the screen is high.
            .wrapContentWidth().widthIn(max = 480.dp)
            .aspectRatio(1f)
            .sharedMedia(preview, corner)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .then(if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .pressable(onClick = onOpen),
    ) {
        MediaThumb(picture ?: item.thumbnail, item.type, Modifier.fillMaxSize(), duration(item.durationSec))
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(if (selected) MaterialTheme.colorScheme.surface else Color.Black.copy(alpha = 0.35f))
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle()
                },
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(selected, transitionSpec = { Motion.iconIn togetherWith Motion.iconOut }, label = "pick") { on ->
                Icon(
                    if (on) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    null,
                    Modifier.size(22.dp),
                    tint = if (on) MaterialTheme.colorScheme.primary else Color.White,
                )
            }
        }
        if (done) DoneBadge(Modifier.align(Alignment.TopStart))
    }
}

@Composable
fun DoneBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier.padding(6.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
    ) {
        Icon(
            Icons.Default.CheckCircle,
            stringResource(R.string.already_saved),
            Modifier.padding(3.dp).size(16.dp),
            tint = Brand.successColor(MaterialTheme.colorScheme.isDark),
        )
    }
}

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
    Box(Modifier.padding(horizontal = 14.dp)) {
        AssistChip(
            { open = true },
            {
                Text(
                    stringResource(R.string.quality) + (if (numbered) " #${item.index + 1}" else "") + ": " +
                        (chosen?.let(::label) ?: stringResource(R.string.quality_default)),
                )
            },
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
            shape = CircleShape,
        )
        DropdownMenu(open, { open = false }) {
            item.variants.forEach { v -> DropdownMenuItem({ Text(label(v)) }, { open = false; onChoose(v) }) }
        }
    }
}
