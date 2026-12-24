package com.savegram.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.HistoryToggleOff
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.savegram.app.BuildConfig
import com.savegram.app.R
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.Account
import com.savegram.app.domain.model.ChangeKind
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.HOPELESS
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Waiting
import com.savegram.app.ui.LocalDockRoom
import com.savegram.app.ui.LocalFlights
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.ClipReader
import com.savegram.app.ui.common.ConfirmPlan
import com.savegram.app.ui.common.CountBadge
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.LocalCurtain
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
import com.savegram.app.ui.common.clock
import com.savegram.app.ui.common.colorField
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.previews
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.ring
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.text
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.common.toastQueued
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.Field
import com.savegram.app.ui.theme.fieldOf
import com.savegram.app.ui.theme.isDark
import kotlinx.coroutines.delay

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
    val curtain = LocalCurtain.current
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
        go.open(links)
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

    // A finished file leaves the list, joins the pictures and flies into the library. That is felt as well, but not when the screen opens.
    val flights = LocalFlights.current
    val places = remember { HashMap<Long, Rect>() }
    var felt by remember { mutableLongStateOf(Long.MAX_VALUE) }
    LaunchedEffect(saved) {
        val files = saved ?: return@LaunchedEffect
        val new = files.filter { it.finishedAt > felt }
        if (new.isNotEmpty()) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        new.forEach { task -> places.remove(task.id)?.let { flights?.start(task.id, task.thumbnailUrl ?: task.outputUri, it) } }
        felt = maxOf(files.firstOrNull()?.finishedAt ?: 0, felt.takeIf { it != Long.MAX_VALUE } ?: 0)
    }

    CheckOutcome(vm)
    val changes by vm.changes.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vm) {
        curtain.opened()
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { vm.watch() }
    }
    val plan by vm.plan.collectAsStateWithLifecycle()
    val incomplete by vm.incomplete.collectAsStateWithLifecycle()
    plan?.let { ConfirmPlan(it, vm::dismissPlan, incomplete) { again -> gate { vm.confirmPlan(again) } } }
    val queued by vm.queued.collectAsStateWithLifecycle()
    LaunchedEffect(queued) {
        queued?.let { context.toastQueued(it) }
        vm.queued.value = null
    }
    val found = remember(text) { find(text) }
    val field = fieldOf(found?.platform)
    SideEffect {
        curtain.field = field
        curtain.caught = found != null
    }
    val list = rememberLazyListState()
    val entrance = rememberEntrance()
    // The finished ones have their own place, as pictures.
    val open = recent.orEmpty()
    val left by vm.filesLeft.collectAsStateWithLifecycle()
    val news by vm.news.collectAsStateWithLifecycle()
    val resting by vm.resting.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = LocalDockRoom.current + 16.dp)) {
            item("hero") {
                // Scrolled away or left, there is nothing for the colour to fold into.
                DisposableEffect(curtain) { onDispose { curtain.bottom = 0f } }
                Hero(
                    text, { vm.text = it; vm.fromClip = false; invalid = false }, found, invalid, vm.fromClip, accounts, resting, changes.size, go,
                    Modifier.onGloballyPositioned { curtain.bottom = curtain.place(it).y + it.size.height }
                        .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).colorField(field, caught = found != null, share = queue.share(left)),
                    field,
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

            if (news) item("news") { News(vm::newsRead, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
            if (open.isNotEmpty()) {
                item("open") { OpenTitle(open, vm, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
                itemsIndexed(open, key = { _, task -> task.id }) { index, task ->
                    TaskRow(
                        task, queue.progress[task.id], vm.actions, {},
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index),
                        onPlace = { places[task.id] = it },
                    )
                }
            }
            if (accounts.any { it.platform == Platform.INSTAGRAM && it.active && !it.expired }) {
                item("instagram") { Instagram(go, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
            }
            if (pages.isNotEmpty()) {
                item("pages") { Pages(pages, changes, vm, go, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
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
    text: String, onText: (String) -> Unit, found: Found?, invalid: Boolean, fromClip: Boolean, accounts: List<Account>, resting: Map<Platform, Long>, news: Int, go: Navigator,
    modifier: Modifier, field: Field, onPaste: () -> Unit, onSubmit: () -> Unit,
) {
    val low = LocalConfiguration.current.screenHeightDp < LOW
    // Not see-through: the lines of the mark would run through what is written there. Read while drawing only, as it changes with every frame.
    val pane = animateColorAsState(field.quiet, Motion.light, label = "pane")
    val ink = field.base
    Column(
        modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val curtain = LocalCurtain.current
            Text(
                stringResource(R.string.app_name), Modifier.weight(1f).onGloballyPositioned { curtain.name = curtain.place(it) },
                color = Color.White, autoSize = TextAutoSize.StepBased(12.sp, MaterialTheme.typography.titleLarge.fontSize, 1.sp), maxLines = 1, softWrap = false,
                style = MaterialTheme.typography.titleLarge,
            )
            Bell(news, { pane.value }, go::changes)
            Platform.entries.forEach { AccountButton(it, accounts.find { account -> account.platform == it && account.active }, resting[it] ?: 0, { pane.value }, go) }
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
                    color = Color.White, style = MaterialTheme.typography.bodySmall, minLines = if (low) 1 else 2,
                )
            }
        }
        val entry: @Composable (Modifier) -> Unit = {
            Column(it, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinkField(text, onText, invalid, field.quiet, onSubmit)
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

/**
 * Leads to the login, or to the settings once somebody is logged in. A dot tells the two apart, and its colour whether the login still counts. While the
 * platform wants to be left alone until [rest], a ring runs out around it.
 */
@Composable
private fun AccountButton(platform: Platform, account: Account?, rest: Long, pane: () -> Color, go: Navigator) {
    val context = LocalContext.current
    val now by produceState(System.currentTimeMillis(), rest) {
        while (value < rest) {
            delay(5_000)
            value = System.currentTimeMillis()
        }
    }
    val resting = rest > now
    val label = when {
        resting -> stringResource(R.string.account_resting, platform.label, context.clock(rest))
        account == null -> stringResource(R.string.login_to, platform.label)
        account.expired -> stringResource(R.string.logged_out_of, platform.label)
        else -> stringResource(R.string.logged_in_as, platform.label, account.username)
    }
    IconButton({
        if (resting) context.toast(label)
        if (account == null || account.expired) go.login(platform) else if (!resting) go.settings()
    }) {
        Box(Modifier.size(38.dp).drawBehind {
            drawCircle(pane())
            if (!resting) return@drawBehind
            // Half an hour is the longest rest there is.
            val line = 2.5.dp.toPx()
            drawArc(
                Brand.expired, -90f, 360f * ((rest - now) / 1_800_000f).coerceIn(0.03f, 1f), false, Offset(line / 2, line / 2), Size(size.width - line, size.height - line),
                style = Stroke(line, cap = StrokeCap.Round),
            )
        }, contentAlignment = Alignment.Center) {
            Icon(platformIcon(platform), label, Modifier.size(19.dp), tint = Color.White.copy(alpha = if (resting) 0.7f else 1f))
            if (account != null && !resting) Box(
                Modifier.align(Alignment.TopEnd).padding(3.dp).size(11.dp).drawBehind {
                    drawCircle(pane())
                    drawCircle(if (account.expired) Brand.expired else Brand.online, size.minDimension / 2 - 1.5.dp.toPx())
                },
            )
        }
    }
}

/** What is different on the pinned pages. It swings when there is more of it. */
@Composable
private fun Bell(count: Int, pane: () -> Color, onClick: () -> Unit) {
    val curtain = LocalCurtain.current
    val swing = remember { Animatable(0f) }
    LaunchedEffect(count) {
        if (count == 0) return@LaunchedEffect
        curtain.opened()
        swing.animateTo(0f, Motion.swing)
    }
    val label = if (count > 0) stringResource(R.string.changes_new, count) else stringResource(R.string.changes)
    Box(Modifier.clearAndSetSemantics { contentDescription = label; role = Role.Button; onClick { onClick(); true } }) {
        IconButton(onClick) {
            Box(Modifier.size(38.dp).drawBehind { drawCircle(pane()) }, Alignment.Center) {
                Icon(
                    if (count > 0) Icons.Default.NotificationsActive else Icons.Default.Notifications, null,
                    Modifier.size(19.dp).graphicsLayer { rotationZ = swing.value; transformOrigin = TransformOrigin(0.5f, 0f) }, tint = Color.White,
                )
            }
        }
        CountBadge(count, Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp))
    }
}

/** The way to what the logged-in person sees on Instagram itself. */
@Composable
private fun Instagram(go: Navigator, modifier: Modifier) {
    val field = Brand.field(Platform.INSTAGRAM, MaterialTheme.colorScheme.isDark)
    Column(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp).clip(MaterialTheme.shapes.large)
            .background(Brush.linearGradient(listOf(field.base, field.second))).pressable(onClick = go::instagram).padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 12.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.insta), color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.insta_hint), color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(false to R.string.stat_following, true to R.string.stat_followers).forEach { (followers, label) ->
                FilledTonalButton({ go.people(followers) }, colors = ButtonDefaults.filledTonalButtonColors(Color.White.copy(alpha = 0.2f), Color.White)) { Text(stringResource(label)) }
            }
        }
    }
}

@Composable
private fun OpenTitle(open: List<DownloadTask>, vm: HomeViewModel, modifier: Modifier) {
    val context = LocalContext.current
    val left by vm.filesLeft.collectAsStateWithLifecycle()
    val waiting by vm.waiting.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    val going = open.any { it.status == DownloadStatus.RUNNING || it.status == DownloadStatus.QUEUED }
    val speed = queue.bytesPerSecond
    val reason = waiting.takeIf { going && speed == 0L }
    // Only while nothing else is loading either: files of other platforms go on.
    val rest = queue.resting.entries.firstOrNull { going && queue.progress.isEmpty() && it.value > System.currentTimeMillis() }
    val count = left.coerceAtLeast(1)
    Column(modifier) {
        PartTitle(
            stringResource(if (going) R.string.part_running else R.string.part_stopped),
            note = when {
                reason == Waiting.WIFI -> stringResource(R.string.waiting_wifi)
                reason == Waiting.NETWORK -> stringResource(R.string.waiting_network)
                rest != null -> stringResource(R.string.waiting_rest, rest.key.label, context.clock(rest.value))
                !going -> null
                speed > 0 -> pluralStringResource(R.plurals.files_left_speed, count, count, context.size(speed))
                else -> pluralStringResource(R.plurals.files_left, count, count)
            },
            noteColor = if (reason == null && rest == null) MaterialTheme.colorScheme.onSurfaceVariant else Brand.warningColor(MaterialTheme.colorScheme.isDark),
        ) {
            val paused = open.any { it.status == DownloadStatus.PAUSED }
            when {
                going -> TextButton({ vm.pauseAll() }) { Text(stringResource(R.string.pause_all)) }
                paused -> {
                    TextButton({ asking = true }) { Text(stringResource(R.string.cancel_all), color = MaterialTheme.colorScheme.error) }
                    TextButton({ vm.resumeAll() }) { Text(stringResource(R.string.resume_all)) }
                }
                open.any { it.status == DownloadStatus.FAILED && it.error !in HOPELESS } -> TextButton({ vm.retryFailed() }) { Text(stringResource(R.string.retry_failed)) }
            }
        }
        if (going) QueueBar(queue.share(left) ?: 0f, moving = speed > 0, Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 10.dp))
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.cancel_all_title)) }, text = { Text(stringResource(R.string.cancel_all_text)) },
        confirmButton = { TextButton({ asking = false; vm.cancelPaused() }) { Text(stringResource(R.string.cancel_all), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ asking = false }) { Text(stringResource(R.string.close)) } },
    )
}

/** How far the whole queue is. It makes waves while something comes in, and lies flat while it waits. */
@Composable
private fun QueueBar(share: Float, moving: Boolean, modifier: Modifier) {
    val shown = animateFloatAsState(share, Motion.progress, label = "queue")
    val wave = animateFloatAsState(if (moving) 1f else 0f, Motion.gentle, label = "wave")
    LinearWavyProgressIndicator(
        { shown.value }, modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest, amplitude = { wave.value },
    )
}

/** What this version brought, until somebody has read it. */
@Composable
private fun News(onClose: () -> Unit, modifier: Modifier) = Surface(
    modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp), shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
) {
    Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.news_title, BuildConfig.VERSION_NAME), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        NEWS.forEach { (icon, text) ->
            Row(Modifier.padding(end = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(icon, null, Modifier.size(22.dp))
                Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
            }
        }
        TextButton(onClose, Modifier.align(Alignment.End), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
            Text(stringResource(R.string.news_ok), style = MaterialTheme.typography.titleSmall)
        }
    }
}

private val NEWS = listOf(
    Icons.Default.NotificationsActive to R.string.news_1,
    Icons.Default.PhotoCamera to R.string.news_2,
)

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
private fun Pages(pages: List<PinnedPage>, changes: List<PageChange>, vm: HomeViewModel, go: Navigator, modifier: Modifier) = Column(modifier) {
    val checking by vm.checking.collectAsStateWithLifecycle()
    val checked by vm.checked.collectAsStateWithLifecycle()
    val stories by vm.checkStories.collectAsStateWithLifecycle()
    val problem = checked?.problem?.takeIf { checked?.minor == false }
    PartTitle(
        stringResource(R.string.pages),
        note = checking?.let { (page, of) -> stringResource(R.string.pages_checking, page, of) } ?: problem?.let { stringResource(it.text) },
        noteColor = if (checking == null && problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        TextButton(vm::toggleCheck) { Text(stringResource(if (checking == null) R.string.pages_check else R.string.stop)) }
    }
    // Posts and stories are counted with the page, until it is opened.
    val others = remember(changes) {
        changes.filter { it.kind != ChangeKind.POST && it.kind != ChangeKind.STORY }.groupingBy { it.platform to it.username.lowercase() }.eachCount()
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
        items(pages, key = { "${it.platform}${it.username}" }) { page ->
            PageButton(page, page.fresh + page.freshStories + (others[page.platform to page.username.lowercase()] ?: 0), Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) { go.profile(page.platform, page.username) }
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
private fun PageButton(page: PinnedPage, fresh: Int, modifier: Modifier, onOpen: () -> Unit) {
    val dark = MaterialTheme.colorScheme.isDark
    // Some pages on Facebook only have a number.
    val name = if (page.username.all(Char::isDigit) && page.name.isNotBlank()) page.name else "@${page.username}"
    val label = if (fresh > 0) pluralStringResource(R.plurals.page_fresh, fresh, name, fresh) else "$name, ${page.platform.label}"
    Column(
        modifier.pressable(onClick = onOpen).padding(horizontal = 6.dp, vertical = 4.dp).width(76.dp).clearAndSetSemantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Avatar(
                page.avatarUrl, page.username,
                Modifier.size(72.dp).ring(Brand.field(page.platform, dark), Brand.platformColor(page.platform, dark), page.freshStories > 0, page.freshStories).padding(5.dp),
            )
            CountBadge(fresh, Modifier.align(Alignment.TopEnd))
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
        if (result.problem != null && !result.minor) return@LaunchedEffect // stands beside the pages, as it is long and says what to do
        when {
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
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
