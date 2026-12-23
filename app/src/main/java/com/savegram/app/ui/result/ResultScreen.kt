package com.savegram.app.ui.result

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.QuietButton
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.copy
import com.savegram.app.ui.common.date
import com.savegram.app.ui.common.duration
import com.savegram.app.ui.common.openLink
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.previews
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.shareFiles
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.toast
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

    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    LifecycleStartEffect(vm) {
        vm.away = false
        onStopOrDispose { vm.away = true }
    }
    LaunchedEffect(Unit) {
        val platform = go.loggedIn ?: return@LaunchedEffect
        if (vm.ui.value.failures.any { platformOf(it.input) == platform }) go.loggedIn = null
        vm.afterLogin(platform)
    }
    LaunchedEffect(event) {
        val e = event ?: return@LaunchedEffect
        // Whoever comes back later would be sent away again.
        if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
        vm.event.value = null // before anything else, as that can already lead to the next one
        when (e) {
            is ResultEvent.OpenProfile -> go.profile(e.platform, e.username, replace = true)
            ResultEvent.Ready -> gate { vm.download(leave = true) }
            is ResultEvent.Queued -> {
                context.toastQueued(e.count)
                go.leave("result")
                if (e.leave) activity?.moveTaskToBack(true)
            }
            ResultEvent.AlreadySaved -> {
                context.toast(R.string.known_title)
                go.leave("result")
                activity?.moveTaskToBack(true)
            }
        }
    }

    val entrance = rememberEntrance()
    val previews = remember(ui.posts, ui.variants) {
        ui.posts.flatMap { post -> post.media.mapNotNull { it.preview(ui.variants[it.item.key], post.items.size == 1)?.let { preview -> it.key to preview } } }.toMap()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.result_title), style = MaterialTheme.typography.titleLarge) },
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
                val bytes by vm.bytes.collectAsStateWithLifecycle()
                val count = ui.selected.size
                Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                    HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
                    val saved = count == 0 && remember(ui.posts, done) { ui.posts.all { it.savedIn(done) } }
                    MainButton(
                        if (saved) stringResource(R.string.already_saved) else if (count > 0 && bytes > 0) stringResource(R.string.download_selected_size, count, context.size(bytes)) else stringResource(R.string.download_selected, count),
                        Icons.Default.Download, { gate { vm.download() } }, Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp), enabled = count > 0,
                    )
                }
            }
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = false, onRefresh = vm::load, modifier = Modifier.padding(padding)) {
            LazyVerticalGrid(
                GridCells.Adaptive(102.dp), // three on a phone
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (ui.noLink) full("noLink") { ErrorView(com.savegram.app.domain.model.ErrorKind.BAD_LINK) }
                var before = 0
                ui.posts.forEach { post ->
                    post(post, ui, done, vm, go, dark, previews, entrance, before)
                    before += post.items.size
                }
                items(ui.known, key = { "k${it.target.id}" }, span = { GridItemSpan(maxLineSpan) }) { known ->
                    KnownCard(known, go, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) { vm.again(known) }
                }
                items(ui.profiles, key = { "p${it.platform}${it.username}" }, span = { GridItemSpan(maxLineSpan) }) { profile ->
                    Surface(
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).fillMaxWidth().padding(vertical = 4.dp).clickable { go.profile(profile.platform, profile.username) },
                        shape = MaterialTheme.shapes.large,
                        color = Brand.field(profile.platform, dark).base, contentColor = Color.White,
                    ) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Icon(platformIcon(profile.platform), profile.platform.label)
                            Text("@${profile.username}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null)
                        }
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
                                QuietButton(stringResource(R.string.scan_profile, name), Icons.Default.PersonSearch, { go.profile(platform, name) })
                            }
                        }
                    }
                }
                if (ui.remaining > 0) {
                    full("analysing") {
                        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(pluralStringResource(R.plurals.analysing, ui.remaining, ui.remaining), Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium)
                            Box(Modifier.fillMaxWidth().height(84.dp).skeleton(MaterialTheme.shapes.large))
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

/** What is on the phone already, without a question to the site. */
@Composable
private fun KnownCard(known: Known, go: Navigator, modifier: Modifier, onAgain: () -> Unit) {
    val context = LocalContext.current
    val previews = remember(known) { known.files.previews() }
    Surface(modifier.fillMaxWidth().padding(vertical = 4.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Column(Modifier.padding(vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Text(stringResource(R.string.known_title), style = MaterialTheme.typography.titleLarge)
                val first = known.files.first()
                Text(listOfNotNull("@${first.username}", pluralStringResource(R.plurals.files, known.files.size, known.files.size), date(first.finishedAt / 1000)).joinToString(", "), style = MaterialTheme.typography.bodyMedium)
            }
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(previews, key = { it.uri }) { file ->
                    MediaThumb(
                        file.uri, file.type,
                        Modifier.sharedMedia(file.uri).size(96.dp, 132.dp).clip(RoundedCornerShape(ThumbCorner)).pressable { go.viewer(previews, file.uri) }.semantics { contentDescription = "@${known.files.first().username}" },
                    )
                }
            }
            FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ go.viewer(previews, previews[0].uri) }) { Text(stringResource(R.string.view)) }
                TextButton({ context.shareFiles(previews.map { it.uri.toUri() to (it.mime ?: "*/*") }) }) { Text(stringResource(R.string.share)) }
                TextButton(onAgain) { Text(stringResource(R.string.known_more)) }
            }
        }
    }
}

internal fun platformOf(input: String) = when {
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
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    post.items.filter { it.variants.size > 1 && it.type == MediaType.VIDEO }.forEach { item ->
                        VariantPicker(item, ui.variants[item.key], post.items.size > 1) { vm.choose(item, it) }
                    }
                    post.sounds.forEach { choice ->
                        val label = if (choice.extractAudio) R.string.audio_only else R.string.audio_music
                        val on = choice.key in ui.selected
                        Row(
                            Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { vm.toggle(choice.key) }.padding(horizontal = 8.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(on, null, Modifier.padding(12.dp))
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

/** Of a file that has the width to itself. Not higher, so that what can be chosen below it is seen as well. */
private val MediaItem.shape: Float
    get() = variants.firstOrNull { it.width > 0 && it.height > 0 }?.let { (it.width.toFloat() / it.height).coerceIn(0.8f, 1.8f) } ?: 1f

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

    Column(Modifier.padding(top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(Brand.field(post.platform, dark).base).padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(platformIcon(post.platform), post.platform.label, Modifier.size(26.dp), tint = Color.White)
            Column(Modifier.weight(1f)) {
                Text("@${post.username}", color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val about = listOfNotNull(post.displayName.ifBlank { null }, date(post.takenAt)).joinToString(", ")
                if (about.isNotEmpty()) Text(about, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button({ go.profile(post.platform, post.username) }, colors = ButtonDefaults.buttonColors(Brand.field(post.platform, dark).quiet, Color.White), contentPadding = PaddingValues(horizontal = 16.dp)) {
                Text(stringResource(R.string.whole_page))
            }
        }
        if (post.caption.isNotBlank()) {
            Text(
                post.caption,
                Modifier.padding(horizontal = 8.dp).animateContentSize(Motion.sizeGentle).clickable { expanded = !expanded },
                maxLines = if (expanded) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (post.caption.isNotBlank()) QuietButton(stringResource(R.string.info_caption), Icons.Default.ContentCopy, { context.copy(post.caption) })
            if (post.hashtags.isNotEmpty()) QuietButton(stringResource(R.string.hashtags), Icons.Default.Tag, { context.copy(post.hashtags.joinToString(" ")) })
            QuietButton(stringResource(R.string.source), Icons.AutoMirrored.Filled.OpenInNew, { context.openLink(post.sourceUrl) })
        }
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
    val corner = ThumbCorner
    val shape = RoundedCornerShape(corner)
    val name = item.words()

    Box(
        modifier
            // On a wide screen a single picture would be larger than the screen is high.
            .wrapContentWidth().widthIn(max = 480.dp)
            .aspectRatio(if (single) item.shape else 1f)
            .sharedMedia(preview, corner)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .then(if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .semantics { contentDescription = name }
            .pressable(onClick = onOpen),
    ) {
        MediaThumb(picture ?: item.thumbnail, item.type, Modifier.fillMaxSize(), duration(item.durationSec))
        Box(
            Modifier
                .align(Alignment.TopEnd)
                // Larger than what is seen of it, so that a finger finds it.
                .size(48.dp)
                .toggleable(selected, remember { MutableInteractionSource() }, null, role = Role.Checkbox) {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggle()
                }
                .semantics { contentDescription = name }
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 14.dp)
                .clip(CircleShape)
                .background(if (selected) MaterialTheme.colorScheme.surface else Color.Black.copy(alpha = 0.35f)),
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

/** "Photo 2", for whoever cannot see it. */
@Composable
internal fun MediaItem.words(): String = stringResource(
    when (type) {
        MediaType.IMAGE -> R.string.post_photo
        MediaType.VIDEO -> R.string.post_video
        MediaType.AUDIO -> R.string.post_sound
    },
    index + 1,
)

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
