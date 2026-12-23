package com.savegram.app.ui.viewer

import android.content.Context
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward5
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Replay5
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import com.savegram.app.R
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.data.download.isNoSpace
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Origin
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.ConfirmDelete
import com.savegram.app.ui.common.FittingText
import com.savegram.app.ui.common.LocalSharedMedia
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.QuietButton
import com.savegram.app.ui.common.canTakeBack
import com.savegram.app.ui.common.copy
import com.savegram.app.ui.common.date
import com.savegram.app.ui.common.editElsewhere
import com.savegram.app.ui.common.openLink
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.repost
import com.savegram.app.ui.common.setAsWallpaper
import com.savegram.app.ui.common.shareFile
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.common.toastQueued
import com.savegram.app.ui.theme.Brand
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** A page of the viewer. [request] is set for what is not downloaded yet, [mime] for what is. */
data class Preview(
    val uri: String,
    val type: MediaType,
    /** The picture shown where the viewer opens from. It stands in until the file itself is there. */
    val thumbnail: String = uri,
    /** For a video: what is shown until it plays. */
    val poster: String = thumbnail,
    val mime: String? = null,
    val request: DownloadRequest? = null,
)

@HiltViewModel
class ViewerViewModel @Inject constructor(
    val client: OkHttpClient,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
    private val saver: MediaSaver,
) : ViewModel() {
    val downloaded = downloads.downloadedKeys.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Number of files just queued; the screen shows it and sets it back to null. */
    val queued = MutableStateFlow<Int?>(null)

    fun download(request: DownloadRequest) {
        viewModelScope.launch {
            val config = settings.settings.first()
            val variant = request.variant ?: request.item.pick(config.quality, config.watermark)
            queued.value = downloads.enqueue(listOf(request.copy(variant = variant)), skipExisting = false)
        }
    }

    /** A sentence to show once. */
    val message = MutableStateFlow<Int?>(null)

    /** The file that was just deleted; the screen takes it out and sets this back to null. */
    val deleted = MutableStateFlow<String?>(null)
    private var saving: Job? = null

    fun delete(uri: String) {
        viewModelScope.launch {
            if (downloads.throwAway(listOf(uri)).isEmpty()) deleted.value = uri else message.value = R.string.delete_failed_one
        }
    }

    val favourites = downloads.favourites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    fun like(uri: String, on: Boolean) {
        viewModelScope.launch { downloads.favour(uri, on) }
    }

    /** What is being made of the file at the moment, as a string resource. */
    val working = MutableStateFlow<Int?>(null)

    fun saveFrame(uri: String, positionMs: Long) = make(null, R.string.frame_saved, R.string.frame_failed) { saver.saveFrame(uri.toUri(), positionMs) }

    fun saveSilent(uri: String) = make(R.string.silent_saving, R.string.silent_saved, R.string.silent_failed) { saver.saveSilent(uri.toUri()) }

    fun saveSound(uri: String) = make(R.string.sound_saving, R.string.sound_saved, R.string.sound_failed) { saver.saveSound(uri.toUri()) }

    /** Says [doing] meanwhile, and in the end how it went. */
    private fun make(doing: Int?, done: Int, failed: Int, block: suspend () -> Unit) {
        if (saving?.isActive == true) return // a second tap would save the same again
        saving = viewModelScope.launch {
            working.value = doing
            message.value = try {
                block()
                done
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.d("viewer", "nothing saved", e)
                when {
                    isNoSpace(e) -> R.string.error_no_space
                    e is AppException && e.kind == ErrorKind.NO_AUDIO -> R.string.error_no_audio
                    else -> failed
                }
            } finally {
                working.value = null
            }
        }
    }

    suspend fun details(uri: String) = Details(saver.find(uri.toUri()), downloads.find(uri))

    /** Which post each saved file is from. Null until it is known. */
    val origins = MutableStateFlow<Map<String, Origin>?>(null)
    fun loadOrigins() {
        viewModelScope.launch { origins.value = downloads.origins() }
    }

    /** The feed goes on by itself. */
    val auto = settings.settings.map { it.feedAuto }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    fun setAuto(on: Boolean) {
        viewModelScope.launch { settings.update { it.copy(feedAuto = on) } }
    }
}

/** What is known about a saved file, from the gallery and from its download. Either may be gone. */
data class Details(val file: LibraryFile?, val task: DownloadTask?)

/** Hands the files on with the words of their post. */
internal suspend fun ViewerViewModel.repost(context: Context, files: List<Preview>) {
    val details = details(files[0].uri)
    context.repost(files.map { it.uri.toUri() to (it.mime ?: "*/*") }, details.task?.caption.orEmpty(), details.task?.username ?: details.file?.username.orEmpty())
}

/** Something that can be done with the file on screen. */
private class Act(val icon: ImageVector, val label: Int, val tint: Color = Color.White, val run: () -> Unit)

/** Full screen view of saved files or, before downloading, of their remote addresses. A file that gets deleted is taken out of [files]. */
@Composable
fun ViewerScreen(files: SnapshotStateList<Preview>, start: Int, go: Navigator, vm: ViewerViewModel = hiltViewModel()) {
    if (files.isEmpty()) {
        // Everything was deleted in another viewer that this one had led to.
        LaunchedEffect(Unit) { go.leave("viewer") }
        return
    }
    val downloaded by vm.downloaded.collectAsStateWithLifecycle()
    val queued by vm.queued.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val gate = rememberDownloadGate()
    val pager = rememberPagerState(start) { files.size }
    val current = files[pager.settledPage.coerceAtMost(files.lastIndex)]
    var showChrome by remember { mutableStateOf(true) }
    var backdropAlpha by remember { mutableFloatStateOf(1f) }
    var closing by remember { mutableStateOf(false) }
    val pull = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    fun close() {
        // Still on screen while it shrinks: a second tap must not leave the screen below as well.
        if (closing) return
        closing = true
        go.leave("viewer")
    }
    LaunchedEffect(queued) {
        queued?.let { context.toastQueued(it) }
        vm.queued.value = null
    }
    val message by vm.message.collectAsStateWithLifecycle()
    LaunchedEffect(message) {
        message?.let { context.toast(it) }
        vm.message.value = null
    }
    val deleted by vm.deleted.collectAsStateWithLifecycle()
    LaunchedEffect(deleted) {
        val uri = deleted ?: return@LaunchedEffect
        vm.deleted.value = null
        if (!canTakeBack) context.toast(R.string.deleted) // otherwise the offer to undo it says so
        val last = files.size == 1
        go.gone(uri, files)
        if (last) close() else files.removeAll { it.uri == uri }
    }
    var player by remember { mutableStateOf<Player?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var asking by remember { mutableStateOf<String?>(null) }
    var tools by remember { mutableStateOf<Preview?>(null) }
    var playOn by remember { mutableStateOf(false) }
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    val working by vm.working.collectAsStateWithLifecycle()
    PredictiveBackHandler(!closing) { gesture ->
        try {
            gesture.collect { pull.snapTo(it.progress) }
            close()
        } finally {
            scope.launch { pull.animateTo(0f, Motion.snappy) }
        }
    }
    val request = current.request
    val acts = when {
        request == null -> listOfNotNull(
            if (current.uri in favourites) Act(Icons.Default.Favorite, R.string.liked, Brand.heart) { vm.like(current.uri, false) }
            else Act(Icons.Default.FavoriteBorder, R.string.like) { vm.like(current.uri, true) },
            Act(Icons.Default.Share, R.string.share) { context.shareFile(current.uri.toUri(), current.mime ?: "*/*") },
            Act(Icons.Default.AutoFixHigh, R.string.tools) {
                playOn = player?.playWhenReady == true
                player?.pause() // on the picture somebody may want to keep
                tools = current
            }.takeIf { current.type != MediaType.AUDIO },
            Act(Icons.Default.Info, R.string.info) { info = current.uri },
            Act(Icons.Default.Delete, R.string.delete) { if (canTakeBack) vm.delete(current.uri) else asking = current.uri },
        )
        request.item.key in downloaded -> listOf(Act(Icons.Default.CheckCircle, R.string.already_saved) { context.toast(R.string.already_saved) })
        else -> listOf(Act(Icons.Default.Download, R.string.download) { gate { vm.download(request) } })
    }
    // On a phone held sideways a bar below would take the room the picture needs.
    val low = LocalConfiguration.current.screenHeightDp < 480
    LaunchedEffect(pager.settledPage) { showChrome = true }
    val shared = LocalSharedMedia.current
    val moving = shared != null && (shared.transition.isTransitionActive || shared.screen.transition.run { currentState != targetState })

    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = backdropAlpha * (1f - 0.4f * pull.value)) }) {
        HorizontalPager(
            pager,
            // Closing shrinks into the thumbnail of the page that is open by then.
            Modifier.fillMaxSize().sharedMedia(current.uri, fullScreen = true).graphicsLayer {
                scaleX = 1f - 0.1f * pull.value
                scaleY = scaleX
                // Springing back it passes zero for a moment, and a negative corner is an error.
                shape = RoundedCornerShape(32.dp * pull.value.coerceAtLeast(0f))
                clip = pull.value > 0f
            }.drawBehind { if (pull.value > 0f) drawRect(Color.Black, alpha = backdropAlpha) },
            // The neighbours are ready before the finger gets there.
            beyondViewportPageCount = if (moving) 0 else 1,
            key = { files[it].uri },
        ) { index ->
            Page(
                files[index], active = index == pager.settledPage, moving, vm.client, showChrome, room = if (low) 0.dp else BAR,
                onChrome = { showChrome = it ?: !showChrome }, onBackdropAlpha = { backdropAlpha = it }, onDismiss = ::close, onPlayer = { player = it },
            )
        }
        AnimatedVisibility(
            visible = showChrome,
            enter = Motion.swapIn,
            exit = Motion.swapOut,
            modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().safeDrawingPadding().padding(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundButton(Icons.Default.Close, R.string.close, ::close)
                Spacer(Modifier.weight(1f))
                if (low) acts.forEach { RoundButton(it.icon, it.label, it.run, tint = it.tint) }
                if (files.size > 1) {
                    Text(
                        "${pager.settledPage.coerceAtMost(files.lastIndex) + 1} / ${files.size}",
                        Modifier.clip(CircleShape).background(Scrim).padding(horizontal = 14.dp, vertical = 6.dp),
                        color = Color.White, style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
        working?.let { Working(stringResource(it), Modifier.align(Alignment.Center)) }
        if (!low) AnimatedVisibility(
            visible = showChrome, enter = Motion.swapIn, exit = Motion.swapOut,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)))),
        ) {
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).height(BAR).padding(horizontal = 16.dp), Alignment.Center) {
                val only = acts.singleOrNull()
                if (only != null) MainButton(stringResource(only.label), only.icon, only.run, color = Color.White, onColor = Color.Black)
                else Row(Modifier.widthIn(max = 480.dp)) { acts.forEach { ActButton(it, Modifier.weight(1f)) } }
            }
        }
    }

    tools?.let { file ->
        fun then(act: () -> Unit) {
            tools = null
            act()
        }
        ToolSheet({ then { if (playOn) player?.play() } }) {
            if (file.type == MediaType.VIDEO) {
                Tool(Icons.Default.ContentCut, R.string.cut_title, R.string.cut_about) { then { go.cut(file.uri) } }
                Tool(Icons.Default.MusicNote, R.string.sound_title, R.string.sound_about) { then { gate { vm.saveSound(file.uri) } } }
                Tool(Icons.AutoMirrored.Filled.VolumeOff, R.string.silent_title, R.string.silent_about) { then { gate { vm.saveSilent(file.uri) } } }
                Tool(Icons.Default.Screenshot, R.string.save_frame, R.string.save_frame_about) {
                    then { player?.let { p -> gate { vm.saveFrame(file.uri, p.currentPosition) } } ?: context.toast(R.string.frame_failed) }
                }
            } else {
                Tool(Icons.Default.Wallpaper, R.string.wallpaper, R.string.wallpaper_about) { then { context.setAsWallpaper(file.uri.toUri(), file.mime ?: "image/*") } }
            }
            Tool(Icons.Default.Repeat, R.string.repost, R.string.repost_about) { then { scope.launch { vm.repost(context, listOf(file)) } } }
            Tool(Icons.Default.Edit, R.string.edit_other, R.string.edit_other_about) { then { context.editElsewhere(file.uri.toUri(), file.mime ?: "*/*") } }
        }
    }
    asking?.let { uri ->
        val size by produceState(0L, uri) { value = vm.details(uri).file?.size ?: 0 }
        ConfirmDelete(1, size, forgiving = false, { asking = null }) { vm.delete(uri) }
    }
    info?.let { uri -> InfoSheet(uri, vm, go) { info = null } }
}

/** Height of the row of buttons below the picture. */
private val BAR = 76.dp

@Composable
private fun ActButton(act: Act, modifier: Modifier) = Column(
    modifier.clip(MaterialTheme.shapes.medium).clickable(role = Role.Button, onClick = act.run).heightIn(min = 56.dp).padding(horizontal = 2.dp, vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
) {
    Icon(act.icon, null, tint = act.tint)
    // Five of them share the width. With very large fonts each would shrink by itself, and no two would be of the same size.
    val size = MaterialTheme.typography.labelMedium.fontSize * (1.2f / LocalDensity.current.fontScale).coerceAtMost(1f)
    CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.labelMedium.copy(color = Color.White, fontSize = size)) { FittingText(stringResource(act.label)) }
}

/** What can be made of a file. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolSheet(onClose: () -> Unit, tools: @Composable () -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
            Text(stringResource(R.string.tools), Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp), style = MaterialTheme.typography.headlineSmall)
            tools()
        }
    }

@Composable
private fun Tool(icon: ImageVector, title: Int, about: Int, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
    Column {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Working(text: String, modifier: Modifier) = Row(
    modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.8f)).padding(horizontal = 20.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    CircularProgressIndicator(Modifier.size(20.dp), Color.White, 2.dp)
    Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InfoSheet(uri: String, vm: ViewerViewModel, go: Navigator, onClose: () -> Unit) {
    val context = LocalContext.current
    val details by produceState<Details?>(null, uri) { value = vm.details(uri) }
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            val (file, task) = details ?: return@Column
            Text(task?.let { "@${it.username}" } ?: file?.username?.let { "@$it" } ?: stringResource(R.string.info), style = MaterialTheme.typography.headlineSmall)
            Fact(R.string.info_name, file?.name ?: task?.fileName)
            Fact(R.string.info_size, (file?.size ?: task?.totalBytes)?.takeIf { it > 0 }?.let(context::size))
            Fact(R.string.info_shape, file?.takeIf { it.width > 0 && it.height > 0 }?.run { "$width × $height" })
            Fact(R.string.info_saved, date(file?.addedAt ?: ((task?.finishedAt ?: 0) / 1000)))
            Fact(R.string.info_posted, date(task?.takenAt ?: 0))
            Fact(R.string.info_caption, task?.caption?.ifBlank { null })
            if (task != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietButton(stringResource(R.string.open_source), Icons.AutoMirrored.Filled.OpenInNew, { context.openLink(task.sourceUrl) })
                if (task.caption.isNotBlank()) QuietButton(stringResource(R.string.copy_caption), Icons.Default.ContentCopy, { context.copy(task.caption) })
                QuietButton(stringResource(R.string.open_page), Icons.Default.AccountCircle, { onClose(); go.profile(task.platform, task.username) })
            }
        }
    }
}

@Composable
private fun Fact(label: Int, value: String?) {
    if (value == null) return
    Column {
        Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

internal val Scrim = Color.Black.copy(alpha = 0.5f)

@Composable
internal fun RoundButton(icon: ImageVector, label: Int, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Color.White) =
    IconButton(onClick, modifier.size(48.dp).clip(CircleShape).background(Scrim)) { Icon(icon, stringResource(label), tint = tint) }

/**
 * [onChrome] shows or hides the buttons around the file; null switches. [chrome] says whether they are there, and [room] is what those below need. While
 * [moving], a video is replaced by its picture: a video surface cannot take part in a transition, it would flash black.
 */
@Composable
private fun Page(
    preview: Preview, active: Boolean, moving: Boolean, client: OkHttpClient, chrome: Boolean, room: Dp,
    onChrome: (Boolean?) -> Unit, onBackdropAlpha: (Float) -> Unit, onDismiss: () -> Unit, onPlayer: (Player?) -> Unit,
) {
    var failed by remember { mutableStateOf(false) }
    when {
        failed -> Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.Default.BrokenImage, null, Modifier.size(48.dp), tint = Color.White)
            Text(
                stringResource(if (preview.request == null) R.string.viewer_gone else R.string.viewer_failed),
                color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
            )
            FilledTonalButton({ failed = false }) { Text(stringResource(R.string.retry)) }
        }
        preview.type == MediaType.IMAGE ->
            ZoomableImage(preview, active, { onChrome(null) }, onBackdropAlpha, onDismiss, onFail = { failed = true })
        active && !moving -> VideoPage(preview, client, chrome, room, onChrome, onBackdropAlpha, onDismiss, onPlayer) { failed = true }
        else -> Poster(preview)
    }
}

/** A video, or a sound, and everything that moves it. */
@Composable
private fun VideoPage(
    preview: Preview, client: OkHttpClient, chrome: Boolean, room: Dp,
    onChrome: (Boolean?) -> Unit, onBackdropAlpha: (Float) -> Unit, onDismiss: () -> Unit, onPlayer: (Player?) -> Unit, onFail: () -> Unit,
) {
    val sound = preview.type == MediaType.AUDIO
    var player by remember { mutableStateOf<Player?>(null) }
    val clock = rememberClock(player)
    var fast by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    var muted by remember { mutableStateOf(false) }
    // Taps that follow each other quickly add up.
    var skipped by remember { mutableIntStateOf(0) }
    LaunchedEffect(skipped) {
        delay(800)
        skipped = 0
    }
    fun skip(seconds: Int) {
        val now = player ?: return
        skipped = if (skipped * seconds > 0) skipped + seconds else seconds
        now.seekTo((now.currentPosition + seconds * 1000).coerceIn(0, now.duration.coerceAtLeast(0)))
    }
    fun toggle() = player?.run {
        if (playbackState == Player.STATE_ENDED) seekTo(0)
        if (playWhenReady && playbackState != Player.STATE_ENDED) pause() else play()
    }
    // Once it plays, nothing should lie on the picture. A sound has none.
    LaunchedEffect(chrome, clock.playing, held) {
        if (!chrome || !clock.playing || held || sound) return@LaunchedEffect
        delay(3_500)
        onChrome(false)
    }
    val play = stringResource(R.string.play_pause)
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().pullToClose(onBackdropAlpha, onDismiss)) {
            VideoPlayer(preview.uri, client, { player = it; onPlayer(it) }, onFail, Modifier.fillMaxSize(), loop = !sound) { if (!sound) Poster(preview) }
            if (sound) SoundPicture(clock.playing)
            Spacer(
                Modifier.fillMaxSize().semantics { onClick(play) { toggle(); true } }.watch(
                    player, { fast = it },
                    { at, size -> if (at.x < size.width * 0.35f) skip(-5) else if (at.x > size.width * 0.65f) skip(5) else toggle() },
                    { speed },
                ) { onChrome(null) },
            )
        }
        val edge = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
        AnimatedVisibility(skipped != 0, Modifier.align(if (skipped < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 32.dp), Motion.iconIn, Motion.iconOut) {
            Note(stringResource(R.string.skipped, skipped))
        }
        AnimatedVisibility(fast, Modifier.align(Alignment.TopCenter).then(edge).padding(top = 72.dp), Motion.swapIn, Motion.swapOut) { Note(stringResource(R.string.feed_fast)) }
        AnimatedVisibility(chrome && !held && skipped == 0, Modifier.align(Alignment.Center), Motion.swapIn, Motion.swapOut) {
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton(Icons.Default.Replay5, R.string.skip_back, { skip(-5) })
                IconButton({ toggle() }, Modifier.size(76.dp).clip(CircleShape).background(Scrim)) {
                    AnimatedContent(clock.playing, transitionSpec = { Motion.iconIn togetherWith Motion.iconOut }, label = "play") { on ->
                        Icon(if (on) Icons.Default.Pause else Icons.Default.PlayArrow, stringResource(if (on) R.string.pause else R.string.play), Modifier.size(44.dp), Color.White)
                    }
                }
                RoundButton(Icons.Default.Forward5, R.string.skip_on, { skip(5) })
            }
        }
        AnimatedVisibility(
            chrome, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)).padding(bottom = room),
            enter = Motion.swapIn, exit = Motion.swapOut,
        ) {
            Column(Modifier.widthIn(max = 720.dp).padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val passed by remember(clock) { derivedStateOf { time(clock.position) } }
                    val length by remember(clock) { derivedStateOf { time(clock.length) } }
                    Text("$passed / $length", Modifier.weight(1f), Color.White, style = MaterialTheme.typography.labelLarge)
                    val shown = "%s×".format(if (speed % 1f == 0f) "${speed.toInt()}" else "$speed")
                    val name = stringResource(R.string.speed, shown)
                    TextButton({
                        speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
                        player?.setPlaybackSpeed(speed)
                    }, Modifier.semantics { contentDescription = name }) { Text(shown, color = Color.White, style = MaterialTheme.typography.titleSmall) }
                    if (!sound) IconButton({
                        muted = !muted
                        player?.volume = if (muted) 0f else 1f
                    }) { Icon(if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, stringResource(if (muted) R.string.unmute else R.string.mute), tint = Color.White) }
                }
                SeekBar(clock, player, always = true) { held = it }
            }
        }
    }
}

private val SPEEDS = listOf(1f, 1.5f, 2f, 0.5f)

@Composable
internal fun Poster(preview: Preview) {
    val context = LocalContext.current
    if (preview.type == MediaType.AUDIO) MediaThumb(null, preview.type, Modifier.fillMaxSize())
    else AsyncImage(
        remember(preview) { ImageRequest.Builder(context).data(preview.poster).placeholderMemoryCacheKey(preview.thumbnail).build() },
        null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
    )
}

@Composable
private fun ZoomableImage(
    preview: Preview,
    active: Boolean,
    onTap: () -> Unit,
    onBackdropAlpha: (Float) -> Unit,
    onDismiss: () -> Unit,
    onFail: () -> Unit,
) {
    val zoom = remember { Zoom() }
    var dismissY by remember { mutableFloatStateOf(0f) }
    var sharp by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var settling by remember { mutableStateOf<Job?>(null) }
    fun dismissBy(y: Float) {
        dismissY = y
        onBackdropAlpha((1f - y / zoom.view.height.coerceAtLeast(1f) * 1.6f).coerceIn(0.3f, 1f))
    }

    val transform = rememberTransformableState { centroid, factor, pan, _ ->
        settling?.cancel()
        if (!zoom.enlarged && factor == 1f && (pan.y > 0f || dismissY != 0f)) {
            dismissBy((dismissY + pan.y).coerceAtLeast(0f))
        } else {
            zoom.by(centroid, factor, pan)
            if (zoom.scale > 1.3f) sharp = true
        }
    }
    LaunchedEffect(transform.isTransformInProgress) {
        if (transform.isTransformInProgress || dismissY == 0f) return@LaunchedEffect
        if (dismissY > zoom.view.height * 0.1f) onDismiss()
        else animate(dismissY, 0f, animationSpec = Motion.snappy) { y, _ -> dismissBy(y.coerceAtLeast(0f)) }
    }
    // Whoever comes back to a picture finds it whole.
    LaunchedEffect(active) {
        if (active) return@LaunchedEffect
        settling?.cancel()
        zoom.to(1f, Offset.Zero)
    }

    val context = LocalContext.current
    AsyncImage(
        remember(preview, sharp) {
            ImageRequest.Builder(context).data(preview.uri).run {
                // First only as large as the screen, which is quick. All of it is loaded once somebody looks closer.
                if (sharp) placeholderMemoryCacheKey(preview.uri).size(MAX_PIXELS).precision(Precision.INEXACT)
                else placeholderMemoryCacheKey(preview.thumbnail)
            }.build()
        },
        null,
        Modifier
            .fillMaxSize()
            .onSizeChanged { zoom.view = it.toSize() }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { point ->
                        settling?.cancel()
                        val scale = zoom.scale
                        val offset = zoom.offset
                        val next = if (zoom.enlarged) 1f else 2.5f
                        val target = zoom.around(point, next)
                        if (next > 1f) sharp = true
                        settling = scope.launch {
                            animate(0f, 1f, animationSpec = Motion.snappy) { part, _ ->
                                zoom.to(scale + (next - scale) * part, offset + (target - offset) * part)
                            }
                        }
                    },
                )
            }
            .transformable(transform, canPan = zoom::takes)
            .graphicsLayer {
                scaleX = zoom.scale * (1f - (dismissY / size.height * 0.5f).coerceIn(0f, 0.2f))
                scaleY = scaleX
                translationX = zoom.offset.x
                translationY = zoom.offset.y + dismissY
            },
        onSuccess = { zoom.picture = it.painter.intrinsicSize },
        onError = { onFail() },
        contentScale = ContentScale.Fit,
    )
}

/** Side of the largest picture that every phone can draw. */
private const val MAX_PIXELS = 4096
