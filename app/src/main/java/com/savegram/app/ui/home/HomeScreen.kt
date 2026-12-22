package com.savegram.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HistoryToggleOff
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.savegram.app.R
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.Account
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.HOPELESS
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Waiting
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.ClipReader
import com.savegram.app.ui.common.ConfirmPlan
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.NewsBar
import com.savegram.app.ui.common.PartTitle
import com.savegram.app.ui.common.Pick
import com.savegram.app.ui.common.TaskRow
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.clipText
import com.savegram.app.ui.common.colorField
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.previews
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.text
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.common.toastQueued
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark

private fun link(platform: Platform, name: String) = when (platform) {
    Platform.TIKTOK -> "https://www.tiktok.com/@$name"
    Platform.INSTAGRAM -> "https://www.instagram.com/$name/"
    Platform.FACEBOOK -> "https://www.facebook.com/$name"
}

private fun label(link: String): String = when (val target = LinkParser.parse(link)) {
    is LinkTarget.Profile -> "@${target.username}"
    is LinkTarget.Story -> if (target.platform == Platform.FACEBOOK) "Story" else "Story @${target.username}"
    is LinkTarget.Highlight -> "Highlight ${target.id}"
    is LinkTarget.Post -> target.username?.let { "@$it" } ?: target.id
    else -> link.substringAfter("://")
}

/** Below this height a phone lies on its side, and things have to stand next to each other. */
private const val LOW = 480

@Composable
fun HomeScreen(go: Navigator, vm: HomeViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val gate = rememberDownloadGate()
    val dark = MaterialTheme.colorScheme.isDark
    val recent by vm.recent.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val searches by vm.searches.collectAsStateWithLifecycle()
    val text = vm.text
    var invalid by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(vm) { onDispose { vm.left() } }
    var askPlatform by remember { mutableStateOf<List<String>?>(null) }

    fun open(links: List<String>) {
        vm.remember(links)
        // A profile needs no analysing, so the screen in between is skipped.
        val only = links.singleOrNull()?.let(LinkParser::parse)
        if (only is LinkTarget.Profile) go.profile(only.platform, only.username) else go.result(links.joinToString("\n"))
    }

    fun submit() {
        val links = LinkParser.findAll(vm.text)
        invalid = links.isEmpty()
        if (links.isEmpty()) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (links.any { LinkParser.parse(it) is LinkTarget.Handle }) askPlatform = links
        else open(links)
    }

    // Android only lets the app in front read the clipboard, and it is in front once its window has focus.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(focused) {
        val links = if (focused) ClipReader.fresh(context) else emptyList()
        // What the person has typed stays; what came from the clipboard before makes room.
        if (links.isEmpty() || (vm.text.isNotBlank() && !vm.fromClip)) return@LaunchedEffect
        vm.text = links.joinToString("\n")
        vm.fromClip = true
        invalid = false
    }

    // A finished file leaves the list and joins the pictures. That is felt as well, but not when the screen opens.
    val finishedAt = saved?.firstOrNull()?.finishedAt ?: 0
    var felt by remember { mutableLongStateOf(Long.MAX_VALUE) }
    LaunchedEffect(finishedAt, saved == null) {
        if (finishedAt > felt) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        if (saved != null) felt = finishedAt
    }

    CheckOutcome(vm)
    val plan by vm.plan.collectAsStateWithLifecycle()
    plan?.let { ConfirmPlan(it, vm::dismissPlan) { again -> gate { vm.confirmPlan(again) } } }
    val queued by vm.queued.collectAsStateWithLifecycle()
    LaunchedEffect(queued) {
        queued?.let { context.toastQueued(it) }
        vm.queued.value = null
    }
    val found = remember(text) { find(text) }
    val field = Brand.field(found?.platform, dark)
    val list = rememberLazyListState()
    val entrance = rememberEntrance()
    // The finished ones have their own place, as pictures.
    val open = remember(recent) { recent.orEmpty().filter { it.status != DownloadStatus.DONE } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item("hero") {
                Hero(
                    text, { vm.text = it; vm.fromClip = false; invalid = false }, found, invalid, vm.fromClip, accounts, go,
                    Modifier.clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).colorField(field, caught = found != null),
                    field.base,
                    onPaste = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        val copied = context.clipText().trim()
                        vm.text = copied
                        vm.fromClip = false
                        invalid = copied.isNotEmpty() && find(copied) == null
                        if (copied.isEmpty()) context.toast(R.string.paste_none)
                    },
                    onSubmit = ::submit,
                )
            }

            if (open.isNotEmpty()) {
                item("open") { OpenTitle(open, vm, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
                itemsIndexed(open, key = { _, task -> task.id }) { index, task ->
                    TaskRow(
                        task, queue.progress[task.id], vm.actions, {},
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index),
                    )
                }
            }
            if (pages.isNotEmpty()) {
                item("pages") { Pages(pages, vm, go, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
            }
            if (!saved.isNullOrEmpty()) {
                item("saved") { Saved(saved.orEmpty(), go, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
            }
            if (searches.isNotEmpty()) {
                item("searches") {
                    Searches(searches, { open(listOf(it)) }, vm::forget, vm::forgetAll, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut))
                }
            }
            if (recent?.isEmpty() == true && saved?.isEmpty() == true) {
                item("empty") { EmptyView(R.string.recent_empty, icon = Icons.Outlined.CloudDownload, subtitle = R.string.home_empty_hint) }
            }
        }
        // The clock stays readable on the same colour when the block has scrolled away.
        val scrolled by remember { derivedStateOf { list.canScrollBackward } }
        if (scrolled) Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(field.base))
    }

    askPlatform?.let { links ->
        AskPlatform(links, { askPlatform = null }) { platform ->
            askPlatform = null
            open(links.map { raw -> (LinkParser.parse(raw) as? LinkTarget.Handle)?.let { link(platform, it.username) } ?: raw })
        }
    }
}

@Composable
private fun Hero(
    text: String, onText: (String) -> Unit, found: Found?, invalid: Boolean, fromClip: Boolean, accounts: List<Account>, go: Navigator,
    modifier: Modifier, ink: Color, onPaste: () -> Unit, onSubmit: () -> Unit,
) {
    val low = LocalConfiguration.current.screenHeightDp < LOW
    // Not see-through: the lines of the mark would run through what is written there.
    val pane by animateColorAsState(lerp(ink, Color.White, 0.2f), Motion.light, label = "pane")
    Column(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.app_name), Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleLarge)
            Platform.entries.forEach { AccountButton(it, accounts.find { account -> account.platform == it && account.active }, pane, go) }
        }
        val words: @Composable (Modifier) -> Unit = {
            Column(it, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AnimatedContent(
                    found?.words() ?: stringResource(R.string.home_title),
                    transitionSpec = { Motion.swapIn togetherWith Motion.swapOut }, label = "words",
                ) { title ->
                    // In proportion to the letters, which shrink when a name is long.
                    val style = MaterialTheme.typography.displaySmall.copy(lineHeight = 1.24.em)
                    Text(
                        title, Modifier.fillMaxWidth().height(if (low) 76.dp else 88.dp).semantics { heading() }, Color.White,
                        TextAutoSize.StepBased(16.sp, if (low) 28.sp else style.fontSize, 1.sp), style = style, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    stringResource(if (found == null) R.string.home_intro else if (fromClip) R.string.home_from_clip else R.string.home_ready),
                    color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodySmall, minLines = if (low) 1 else 2,
                )
            }
        }
        val entry: @Composable (Modifier) -> Unit = {
            Column(it, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinkField(text, onText, invalid, pane, onSubmit)
                if (text.isBlank()) MainButton(stringResource(R.string.paste), Icons.Default.ContentPaste, onPaste, color = Color.White, onColor = ink)
                else MainButton(stringResource(R.string.download), Icons.Default.Download, onSubmit, color = Color.White, onColor = ink)
            }
        }
        if (low) {
            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                words(Modifier.weight(1f))
                entry(Modifier.weight(1.2f))
            }
        } else {
            words(Modifier.fillMaxWidth(0.72f).padding(top = 20.dp))
            entry(Modifier.padding(top = 16.dp))
        }
    }
}

@Composable
private fun LinkField(text: String, onText: (String) -> Unit, invalid: Boolean, pane: Color, onSubmit: () -> Unit) {
    val faint = Color.White.copy(alpha = 0.85f)
    TextField(
        value = text,
        onValueChange = onText,
        modifier = Modifier.fillMaxWidth(),
        maxLines = 4,
        placeholder = { Text(stringResource(R.string.input_label)) },
        // Not marked as an error for the field: its red could not be read on the coloured block.
        supportingText = if (invalid) ({
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ErrorOutline, null, Modifier.size(16.dp))
                Text(stringResource(R.string.error_bad_link))
            }
        }) else null,
        trailingIcon = {
            AnimatedVisibility(text.isNotEmpty(), enter = Motion.iconIn, exit = Motion.iconOut) {
                IconButton({ onText("") }) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
            }
        },
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onSubmit() }),
        shape = MaterialTheme.shapes.medium,
        colors = TextFieldDefaults.colors(
            focusedTextColor = Color.White, unfocusedTextColor = Color.White, cursorColor = Color.White,
            focusedContainerColor = pane, unfocusedContainerColor = pane,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            focusedPlaceholderColor = faint, unfocusedPlaceholderColor = faint,
            focusedTrailingIconColor = Color.White, unfocusedTrailingIconColor = Color.White,
            focusedSupportingTextColor = Color.White, unfocusedSupportingTextColor = Color.White,
        ),
    )
}

/** Leads to the login, or to the settings once somebody is logged in. A dot tells the two apart, and its colour whether the login still counts. */
@Composable
private fun AccountButton(platform: Platform, account: Account?, pane: Color, go: Navigator) {
    val label = when {
        account == null -> stringResource(R.string.login_to, platform.label)
        account.expired -> stringResource(R.string.logged_out_of, platform.label)
        else -> stringResource(R.string.logged_in_as, platform.label, account.username)
    }
    IconButton({ if (account == null || account.expired) go.login(platform) else go.settings() }) {
        Box(Modifier.size(38.dp).background(pane, CircleShape), contentAlignment = Alignment.Center) {
            Icon(platformIcon(platform), label, Modifier.size(19.dp), tint = Color.White)
            if (account != null) Box(Modifier.align(Alignment.TopEnd).padding(3.dp).size(11.dp).background(pane, CircleShape).padding(1.5.dp).background(if (account.expired) Brand.expired else Brand.online, CircleShape))
        }
    }
}

@Composable
private fun OpenTitle(open: List<DownloadTask>, vm: HomeViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val left by vm.filesLeft.collectAsStateWithLifecycle()
    val waiting by vm.waiting.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val going = open.any { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED }
    val speed = queue.bytesPerSecond
    val reason = waiting.takeIf { going && speed == 0L }
    val count = left.coerceAtLeast(1)
    PartTitle(
        stringResource(if (going) R.string.part_running else R.string.part_stopped), modifier,
        note = when {
            reason == Waiting.WIFI -> stringResource(R.string.waiting_wifi)
            reason == Waiting.NETWORK -> stringResource(R.string.waiting_network)
            !going -> null
            speed > 0 -> pluralStringResource(R.plurals.files_left_speed, count, count, context.size(speed))
            else -> pluralStringResource(R.plurals.files_left, count, count)
        },
        noteColor = if (reason == null) MaterialTheme.colorScheme.onSurfaceVariant else Brand.warningColor(MaterialTheme.colorScheme.isDark),
    ) {
        when {
            going -> TextButton({ vm.pauseAll() }) { Text(stringResource(R.string.pause_all)) }
            open.any { it.status == DownloadStatus.PAUSED } -> TextButton({ vm.resumeAll() }) { Text(stringResource(R.string.resume_all)) }
            open.any { it.status == DownloadStatus.FAILED && it.error !in HOPELESS } -> TextButton({ vm.retryFailed() }) { Text(stringResource(R.string.retry_failed)) }
        }
    }
}

@Composable
private fun Saved(saved: List<DownloadTask>, go: Navigator, modifier: Modifier) = Column(modifier) {
    val previews = remember(saved) { saved.previews() }
    PartTitle(stringResource(R.string.part_saved)) { TextButton(go::library) { Text(stringResource(R.string.see_all)) } }
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(saved, key = { it.id }) { task ->
            val uri = task.outputUri ?: return@items
            MediaThumb(
                uri, task.type,
                Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)
                    .sharedMedia(uri).size(132.dp, 184.dp).clip(RoundedCornerShape(ThumbCorner))
                    .pressable { go.viewer(previews, uri) }.semantics { contentDescription = "@${task.username}" },
            )
        }
    }
}

@Composable
private fun Pages(pages: List<PinnedPage>, vm: HomeViewModel, go: Navigator, modifier: Modifier) = Column(modifier) {
    val checking by vm.checking.collectAsStateWithLifecycle()
    val stories by vm.checkStories.collectAsStateWithLifecycle()
    PartTitle(
        stringResource(R.string.pages),
        note = checking?.let { (page, of) -> stringResource(R.string.pages_checking, page, of) },
    ) {
        TextButton(vm::toggleCheck) { Text(stringResource(if (checking == null) R.string.pages_check else R.string.stop)) }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
        items(pages, key = { "${it.platform}${it.username}" }) { page ->
            PageButton(page, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) { go.profile(page.platform, page.username) }
        }
    }
    val news = news(pages.sumOf { it.fresh }, pages.sumOf { it.freshStories })
    // While it folds away there is nothing new to be named any more.
    var last by remember { mutableStateOf(news) }
    if (news.isNotEmpty()) last = news
    AnimatedVisibility(news.isNotEmpty() && checking == null, enter = Motion.revealIn, exit = Motion.revealOut) {
        NewsBar(last, stringResource(R.string.download_all), vm::planNews, Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp))
    }
    Box(Modifier.padding(start = 20.dp, top = 8.dp)) { Pick(stories, stringResource(R.string.pages_stories), Icons.Default.HistoryToggleOff) { vm.setCheckStories(!stories) } }
}

/** "3 new posts, 2 new stories", or nothing. */
@Composable
private fun news(posts: Int, stories: Int): String = listOfNotNull(
    if (posts > 0) pluralStringResource(R.plurals.news_posts, posts, posts) else null,
    if (stories > 0) pluralStringResource(R.plurals.news_stories, stories, stories) else null,
).joinToString(", ")

@Composable
private fun PageButton(page: PinnedPage, modifier: Modifier, onOpen: () -> Unit) {
    // Some pages on Facebook only have a number.
    val name = if (page.username.all(Char::isDigit) && page.name.isNotBlank()) page.name else "@${page.username}"
    val fresh = page.fresh + page.freshStories
    val label = if (fresh > 0) pluralStringResource(R.plurals.page_fresh, fresh, name, fresh) else "$name, ${page.platform.label}"
    Column(
        modifier.pressable(onClick = onOpen).padding(horizontal = 6.dp, vertical = 4.dp).width(76.dp).clearAndSetSemantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Avatar(
                page.avatarUrl, page.username,
                Modifier.size(72.dp).border(2.5.dp, Brand.platformColor(page.platform, MaterialTheme.colorScheme.isDark), CircleShape).padding(5.dp),
            )
            if (fresh > 0) {
                // The check only reads the first page of a list, so large numbers would not be true.
                Text(
                    if (fresh > 9) "9+" else "$fresh",
                    Modifier.align(Alignment.TopEnd).clip(CircleShape).background(MaterialTheme.colorScheme.surface).padding(2.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiaryContainer).widthIn(min = 22.dp).padding(horizontal = 5.dp, vertical = 3.dp),
                    MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                )
            }
        }
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
    }
}

/** Says how looking for new posts ended. */
@Composable
private fun CheckOutcome(vm: HomeViewModel) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val checked by vm.checked.collectAsStateWithLifecycle()
    LaunchedEffect(checked) {
        val result = checked ?: return@LaunchedEffect
        // Without a login only the stories are missing. What was found matters more then.
        val minor = result.pages > 0 && (result.problem == ErrorKind.LOGIN_REQUIRED || result.problem == ErrorKind.LOGGED_OUT)
        when {
            result.problem != null && !minor -> context.toast(result.problem.text)
            result.pages == 0 -> context.toast(R.string.pages_none_new)
            else -> context.toast(resources.getQuantityString(R.plurals.pages_new, result.pages, result.pages))
        }
        vm.checked.value = null
    }
}

@Composable
private fun Searches(links: List<String>, onOpen: (String) -> Unit, onForget: (String) -> Unit, onClear: () -> Unit, modifier: Modifier) {
    val dark = MaterialTheme.colorScheme.isDark
    Column(modifier) {
        PartTitle(stringResource(R.string.searches)) { TextButton(onClear) { Text(stringResource(R.string.searches_clear)) } }
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(links, key = { it }) { link ->
                val target = remember(link) { LinkParser.parse(link) }
                val platform = target?.site
                InputChip(
                    selected = false,
                    onClick = { onOpen(link) },
                    shape = CircleShape,
                    colors = InputChipDefaults.inputChipColors(containerColor = MaterialTheme.colorScheme.secondaryContainer, labelColor = MaterialTheme.colorScheme.onSurface),
                    border = null,
                    label = { Text(label(link), Modifier.widthIn(max = 220.dp), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut),
                    leadingIcon = {
                        Icon(
                            if (platform != null) platformIcon(platform) else if (target is LinkTarget.Handle) Icons.Default.AccountCircle else Icons.Default.Link,
                            platform?.label, Modifier.size(18.dp), tint = platform?.let { Brand.platformColor(it, dark) } ?: MaterialTheme.colorScheme.primary,
                        )
                    },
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
private fun AskPlatform(links: List<String>, onClose: () -> Unit, onChoose: (Platform) -> Unit) {
    val dark = MaterialTheme.colorScheme.isDark
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.which_platform)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    links.filter { LinkParser.parse(it) is LinkTarget.Handle }.joinToString(", ") { "@" + it.removePrefix("@") },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Platform.entries.forEach { platform ->
                    Surface(shape = CircleShape, color = Brand.field(platform, dark).base, contentColor = Color.White) {
                        Row(
                            Modifier.fillMaxWidth().clickable { onChoose(platform) }.padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(platformIcon(platform), null, Modifier.size(20.dp))
                            Text(platform.label, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
