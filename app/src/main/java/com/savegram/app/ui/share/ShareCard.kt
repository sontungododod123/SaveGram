package com.savegram.app.ui.share

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.savegram.app.R
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.date
import com.savegram.app.ui.common.duration
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.shareFiles
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.toastQueued
import com.savegram.app.ui.result.Choice
import com.savegram.app.ui.result.Known
import com.savegram.app.ui.result.ResultEvent
import com.savegram.app.ui.result.ResultUi
import com.savegram.app.ui.result.ResultViewModel
import com.savegram.app.ui.result.media
import com.savegram.app.ui.result.platformOf
import com.savegram.app.ui.result.words
import com.savegram.app.ui.theme.fieldOf
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the good news stays when nobody touches it. */
private const val STAYS_MS = 2_600L

/** What the card is about at the moment. */
private enum class Stage { READING, FOUND, LOADING, DONE, KNOWN, PAGE, FAILED }

/**
 * Found, one tap, saved. [onVerify] gives up a page that asks the person for something, [onOpen] goes on in the app, with one of the downloads or with what
 * was shared.
 */
@Composable
fun ShareCard(vm: ResultViewModel, needsUser: Boolean, onVerify: () -> Unit, onOpen: (file: Long?) -> Unit, onGone: () -> Unit) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val event by vm.event.collectAsStateWithLifecycle()
    val files by vm.files.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val gate = rememberDownloadGate()
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    var started by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf<String?>(null) }
    fun close() {
        shown.targetState = false
    }
    LaunchedEffect(shown.isIdle, shown.currentState) { if (shown.isIdle && !shown.currentState && !shown.targetState) onGone() }
    LaunchedEffect(event) {
        val e = event ?: return@LaunchedEffect
        vm.event.value = null
        when (e) {
            is ResultEvent.OpenProfile -> page = e.username
            ResultEvent.Ready -> gate { vm.download() }
            is ResultEvent.Queued -> if (e.count == 0 && files.isEmpty()) context.toastQueued(0) else started = true
            ResultEvent.AlreadySaved -> Unit // the card says so
        }
    }
    val finished = files.isNotEmpty() && files.all { it.status in ENDED }
    val stage = when {
        started && finished -> Stage.DONE
        started -> Stage.LOADING
        page != null -> Stage.PAGE
        ui.remaining > 0 && ui.posts.isEmpty() -> Stage.READING
        ui.posts.isNotEmpty() -> Stage.FOUND
        ui.known.isNotEmpty() -> Stage.KNOWN
        else -> Stage.FAILED
    }
    val haptics = LocalHapticFeedback.current
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(stage) {
        if (stage != Stage.DONE) return@LaunchedEffect
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        // What went wrong has to be read.
        if (files.any { it.status != DownloadStatus.DONE }) return@LaunchedEffect
        delay(STAYS_MS)
        if (!touched) close()
    }
    BackHandler { if (needsUser) onVerify() else close() }

    if (needsUser) return VerifyBar(onVerify)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(shown, enter = Motion.swapIn, exit = Motion.swapOut) {
            val label = stringResource(R.string.close)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = label, onClick = ::close))
        }
        AnimatedVisibility(shown, Modifier.align(Alignment.BottomCenter), enter = Motion.sheetIn, exit = Motion.sheetOut) {
            Sheet(::close, { touched = true }) {
                val head = ui.posts.firstOrNull()?.run { Triple(platform, username, date(takenAt) ?: displayName) }
                    ?: ui.known.firstOrNull()?.files?.first()?.run { Triple(platform, username, date(finishedAt / 1000).orEmpty()) }
                    ?: ui.profiles.firstOrNull()?.run { Triple(platform, username, platform.label) }
                Head(head?.first ?: guess(ui, vm.inputs), head?.second, head?.third, ::close)
                AnimatedContent(stage, Modifier.fillMaxWidth().animateContentSize(Motion.sizeGentle), { Motion.swapIn togetherWith Motion.swapOut }, label = "stage") { now ->
                    when (now) {
                        Stage.READING -> Reading()
                        Stage.FOUND -> Found(ui, vm, { gate { vm.download() } }) { onOpen(null) }
                        Stage.LOADING -> Loading(files, queue, ::close)
                        Stage.DONE -> Done(files, onOpen)
                        Stage.KNOWN -> Here(ui.known.first(), onOpen) { vm.again(ui.known.first()) }
                        Stage.PAGE -> Box(Modifier.padding(20.dp)) { MainButton(stringResource(R.string.card_page, page.orEmpty()), Icons.AutoMirrored.Filled.OpenInNew, { onOpen(null) }) }
                        Stage.FAILED -> Failed(ui, vm) { onOpen(null) }
                    }
                }
            }
        }
    }
}

private val ENDED = setOf(DownloadStatus.DONE, DownloadStatus.FAILED, DownloadStatus.CANCELED)

/** Before anything is known, the link itself tells whose colours to show. */
private fun guess(ui: ResultUi, inputs: List<String>): Platform? = (ui.failures.firstOrNull()?.input ?: inputs.firstOrNull())?.let(::platformOf)

@Composable
private fun VerifyBar(onVerify: () -> Unit) = Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primaryContainer) {
    Row(Modifier.statusBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.verify_message), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 3)
        TextButton(onVerify) { Text(stringResource(R.string.close)) }
    }
}

/** Comes from below and goes there again, also by being pulled down. */
@Composable
private fun Sheet(onClose: () -> Unit, onTouch: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var height by remember { mutableFloatStateOf(1f) }
    val down = remember { Animatable(0f) }
    val pull = rememberDraggableState { by -> scope.launch { down.snapTo((down.value + by).coerceAtLeast(0f)) } }
    Surface(
        Modifier.widthIn(max = 560.dp).fillMaxWidth().offset { IntOffset(0, down.value.roundToInt()) }.graphicsLayer { height = size.height }
            .draggable(
                pull, Orientation.Vertical,
                onDragStarted = { onTouch() },
                onDragStopped = { speed -> if (down.value > height * 0.25f || speed > 1_800f) onClose() else down.animateTo(0f, Motion.snappy) },
            )
            // Taps between the buttons must not reach what lies behind.
            .clickable(remember { MutableInteractionSource() }, null, onClick = onTouch),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 16.dp,
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) { content() }
    }
}

@Composable
private fun Head(platform: Platform?, name: String?, about: String?, onClose: () -> Unit) {
    val field = fieldOf(platform)
    Row(
        Modifier.fillMaxWidth().background(field.base).padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Icon(platform?.let(::platformIcon) ?: Icons.Default.Download, platform?.label, Modifier.size(26.dp), Color.White)
        Column(Modifier.weight(1f)) {
            Text(if (name == null) stringResource(R.string.app_name) else "@$name", color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!about.isNullOrBlank()) Text(about, color = Color.White, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClose) { Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White) }
    }
}

@Composable
private fun Reading() = Column(Modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
    Row(Modifier.padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { repeat(4) { Box(PICTURE.skeleton(RoundedCornerShape(ThumbCorner))) } }
    Text(stringResource(R.string.card_reading), Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
}

private val PICTURE = Modifier.size(92.dp, 124.dp)

@Composable
private fun Found(ui: ResultUi, vm: ResultViewModel, onDownload: () -> Unit, onDetails: () -> Unit) {
    val context = LocalContext.current
    val bytes by vm.bytes.collectAsStateWithLifecycle()
    val all = remember(ui.posts) { ui.posts.flatMap { it.media } }
    val count = ui.selected.size
    Column(Modifier.padding(top = 20.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(all, key = { it.key }) { choice -> Cell(choice, choice.key in ui.selected) { vm.toggle(choice.key) } }
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            MainButton(
                if (count > 0 && bytes > 0) stringResource(R.string.download_selected_size, count, context.size(bytes)) else stringResource(R.string.download_selected, count),
                Icons.Default.Download, onDownload, enabled = count > 0,
            )
            TextButton(onDetails, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.card_details)) }
        }
    }
}

@Composable
private fun Cell(choice: Choice, on: Boolean, onToggle: () -> Unit) {
    val shrink = animateFloatAsState(if (on) 1f else 0.9f, Motion.touch, label = "picked")
    val shape = RoundedCornerShape(ThumbCorner)
    val name = choice.item.words()
    Box(
        PICTURE.graphicsLayer { scaleX = shrink.value; scaleY = shrink.value }.clip(shape).then(if (on) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .semantics { contentDescription = name }.toggleable(on, role = Role.Checkbox) { onToggle() },
    ) {
        MediaThumb(choice.item.thumbnailUrl ?: choice.item.variants.firstOrNull()?.url, choice.item.type, Modifier.fillMaxSize(), duration(choice.item.durationSec))
        Icon(
            if (on) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked, null,
            Modifier.align(Alignment.TopEnd).padding(5.dp).size(24.dp).background(if (on) MaterialTheme.colorScheme.surface else Color.Black.copy(alpha = 0.35f), CircleShape),
            if (on) MaterialTheme.colorScheme.primary else Color.White,
        )
    }
}

@Composable
private fun Loading(files: List<DownloadTask>, queue: QueueSnapshot, onClose: () -> Unit) {
    val done = files.count { it.status in ENDED }
    val part = if (files.isEmpty()) 0f else (done + files.sumOf { (queue.progress[it.id]?.fraction ?: 0f).toDouble() }.toFloat()) / files.size
    val shown = animateFloatAsState(part.coerceIn(0f, 1f), Motion.progress, label = "share")
    Column(Modifier.padding(horizontal = 20.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.card_loading, (done + 1).coerceAtMost(files.size.coerceAtLeast(1)), files.size.coerceAtLeast(1)), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            Text("${(part * 100).toInt()}%", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
        LinearWavyProgressIndicator({ shown.value }, Modifier.fillMaxWidth())
        TextButton(onClose, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.card_background)) }
    }
}

@Composable
private fun Done(files: List<DownloadTask>, onOpen: (Long?) -> Unit) {
    val saved = files.filter { it.status == DownloadStatus.DONE }
    val failed = files.size - saved.size
    val grown = remember { Animatable(0.4f) }
    LaunchedEffect(Unit) { grown.animateTo(1f, Motion.drop) }
    Column(Modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (saved.isNotEmpty()) Row(Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Box(Modifier.graphicsLayer { scaleX = grown.value; scaleY = grown.value }.size(40.dp).background(MaterialTheme.colorScheme.primary, CircleShape), Alignment.Center) {
                Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.onPrimary)
            }
            Text(pluralStringResource(R.plurals.card_done, saved.size, saved.size), style = MaterialTheme.typography.titleLarge)
        }
        if (failed > 0) Text(
            stringResource(R.string.card_failed, failed), Modifier.padding(horizontal = 20.dp), MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleMedium,
        )
        Pictures(saved, onOpen)
        Actions(saved, onOpen)
    }
}

/** The post is on the phone already. */
@Composable
private fun Here(known: Known, onOpen: (Long?) -> Unit, onAgain: () -> Unit) = Column(Modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(stringResource(R.string.known_title), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleLarge)
    Pictures(known.files, onOpen)
    Actions(known.files, onOpen) { TextButton(onAgain) { Text(stringResource(R.string.known_more)) } }
}

@Composable
private fun Pictures(files: List<DownloadTask>, onOpen: (Long?) -> Unit) = LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    items(files, key = { it.id }) { file ->
        MediaThumb(file.outputUri, file.type, PICTURE.clip(RoundedCornerShape(ThumbCorner)).clickable { onOpen(file.id) }.semantics { contentDescription = "@${file.username}" })
    }
}

@Composable
private fun Actions(files: List<DownloadTask>, onOpen: (Long?) -> Unit, more: @Composable () -> Unit = {}) {
    val context = LocalContext.current
    Row(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        // What failed is explained in the app.
        Button({ onOpen(files.firstOrNull()?.id ?: com.savegram.app.MainActivity.TASK_QUEUE) }) { Text(stringResource(if (files.isEmpty()) R.string.card_open else R.string.view)) }
        if (files.isNotEmpty()) TextButton({ context.share(files) }) { Text(stringResource(R.string.share)) }
        more()
    }
}

private fun Context.share(files: List<DownloadTask>) = shareFiles(files.mapNotNull { file -> file.outputUri?.let { it.toUri() to (file.mime ?: "*/*") } })

@Composable
private fun Failed(ui: ResultUi, vm: ResultViewModel, onOpen: () -> Unit) = Column(Modifier.padding(vertical = 12.dp)) {
    val failure = ui.failures.firstOrNull()
    ErrorView(failure?.kind ?: ErrorKind.BAD_LINK, retryAt = failure?.retryAt ?: 0, onRetry = failure?.let { { vm.retry(it) } }, onLogin = onOpen)
    TextButton(onOpen, Modifier.align(Alignment.CenterHorizontally)) { Text(stringResource(R.string.card_open)) }
}
