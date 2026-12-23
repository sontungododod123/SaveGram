package com.savegram.app.ui.library

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.savegram.app.R
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.ConfirmDelete
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.canTakeBack
import com.savegram.app.ui.common.date
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import com.savegram.app.ui.viewer.Preview
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.InputStream
import java.security.MessageDigest
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which files are gone through. */
enum class Pile { HEAVY, TWINS, OLD }

/** Of each group of [files] with the same content all but the first. [same] tells contents apart, and is only asked about files of the same size. */
internal suspend fun twins(files: List<LibraryFile>, same: suspend (LibraryFile) -> String?): List<LibraryFile> =
    files.filter { it.size > 0 }.groupBy { it.type to it.size }.values.filter { it.size > 1 }.flatMap { group ->
        val known = group.map { it to same(it) }.filter { (_, content) -> content != null }
        known.groupBy { (_, content) -> content }.values.flatMap { alike -> alike.map { (file) -> file }.sortedBy { it.addedAt }.drop(1) }
    }

@HiltViewModel
class CleanViewModel @Inject constructor(@param:ApplicationContext private val context: Context, private val saver: MediaSaver, private val downloads: DownloadRepository) : ViewModel() {
    val piles = MutableStateFlow<Map<Pile, List<LibraryFile>>?>(null)
    val pile = MutableStateFlow<Pile?>(null)

    /** What was decided so far, in the order of the pile: true to delete. */
    val decided = MutableStateFlow<List<Boolean>>(emptyList())

    /** Taken out of the heap again at the end. */
    val rescued = MutableStateFlow<Set<Uri>>(emptySet())

    /** Bytes that became free; the screen says so and leaves. */
    val freed = MutableStateFlow<Long?>(null)

    init {
        viewModelScope.launch {
            val files = saver.library()
            piles.value = mapOf(
                Pile.HEAVY to files.sortedByDescending { it.size }.take(MOST),
                Pile.TWINS to withContext(Dispatchers.IO) { twins(files, ::fingerprint) },
                Pile.OLD to files.sortedBy { it.addedAt }.take(MOST),
            )
        }
    }

    /** The two ends of files that are as long as each other tell enough. Reading whole videos would take minutes. */
    private fun fingerprint(file: LibraryFile): String? = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        context.contentResolver.openInputStream(file.uri)!!.use { input ->
            digest.update(input.upTo(PIECE))
            var between = file.size - 2 * PIECE
            while (between > 0) between -= input.skip(between).also { if (it <= 0) return null }
            digest.update(input.upTo(PIECE))
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    private fun InputStream.upTo(count: Int): ByteArray {
        val bytes = ByteArray(count)
        var have = 0
        while (have < count) {
            val read = read(bytes, have, count - have)
            if (read < 0) return bytes.copyOf(have)
            have += read
        }
        return bytes
    }

    fun open(pile: Pile?) {
        this.pile.value = pile
        decided.value = emptyList()
        rescued.value = emptySet()
    }

    fun decide(delete: Boolean) = decided.update { it + delete }
    fun undo() = decided.update { it.dropLast(1) }
    fun rescue(uri: Uri) = rescued.update { if (uri in it) it - uri else it + uri }

    fun delete(files: List<LibraryFile>) {
        viewModelScope.launch {
            val refused = downloads.throwAway(files.map { it.uri.toString() })
            freed.value = files.filter { it.uri.toString() !in refused }.sumOf { it.size }
        }
    }

    private companion object {
        const val MOST = 200
        const val PIECE = 64 * 1024
    }
}

private val Pile.label: Int
    get() = when (this) {
        Pile.HEAVY -> R.string.clean_heavy
        Pile.TWINS -> R.string.clean_twins
        Pile.OLD -> R.string.clean_old
    }

/** Goes through a pile of files card by card: to the right stays, to the left goes. Nothing is deleted before the end. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CleanScreen(go: Navigator, vm: CleanViewModel = hiltViewModel()) {
    val piles by vm.piles.collectAsStateWithLifecycle()
    val pile by vm.pile.collectAsStateWithLifecycle()
    val decided by vm.decided.collectAsStateWithLifecycle()
    val freed by vm.freed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val files = pile?.let { piles?.get(it) }.orEmpty()
    val left = files.size - decided.size
    LaunchedEffect(freed) {
        val bytes = freed ?: return@LaunchedEffect
        vm.freed.value = null
        // Where there is a trash, the offer to take it back says enough.
        if (!canTakeBack) context.toast(resources.getString(R.string.clean_done, context.size(bytes)))
        go.leave("clean")
    }
    BackHandler(pile != null) { if (decided.isEmpty()) vm.open(null) else vm.undo() }

    Scaffold(
        topBar = {
            TopAppBar(
                { Text(stringResource(pile?.label ?: R.string.clean), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { BackButton { if (pile == null) go.back() else vm.open(null) } },
                actions = {
                    if (decided.isNotEmpty() && left > 0) TextButton({ vm.decided.value = decided + List(left) { false } }) { Text(stringResource(R.string.clean_finish)) }
                },
            )
        },
    ) { padding ->
        AnimatedContent(
            if (pile == null) 0 else if (left > 0) 1 else 2, Modifier.padding(padding).fillMaxSize(), { Motion.swapIn togetherWith Motion.swapOut }, label = "clean",
        ) { now ->
            when (now) {
                0 -> Piles(piles, vm::open)
                1 -> Deck(files, decided, vm, go)
                else -> Heap(files, decided, vm)
            }
        }
    }
}

@Composable
private fun Piles(piles: Map<Pile, List<LibraryFile>>?, onOpen: (Pile) -> Unit) = Column(
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp),
) {
    Text(
        stringResource(if (canTakeBack) R.string.clean_about else R.string.clean_about_old), Modifier.padding(horizontal = 8.dp),
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (piles == null) return@Column Box(Modifier.fillMaxWidth().padding(48.dp), Alignment.Center) { CircularProgressIndicator() }
    PileCard(Pile.HEAVY, Icons.Default.DataUsage, R.string.clean_heavy_about, piles.getValue(Pile.HEAVY), onOpen)
    PileCard(Pile.TWINS, Icons.Default.ContentCopy, R.string.clean_twins_about, piles.getValue(Pile.TWINS), onOpen)
    PileCard(Pile.OLD, Icons.Default.History, R.string.clean_old_about, piles.getValue(Pile.OLD), onOpen)
}

@Composable
private fun PileCard(pile: Pile, icon: ImageVector, about: Int, files: List<LibraryFile>, onOpen: (Pile) -> Unit) {
    val context = LocalContext.current
    val some = files.isNotEmpty()
    Surface(
        Modifier.fillMaxWidth().then(if (some) Modifier.pressable { onOpen(pile) } else Modifier), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) { Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(pile.label), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (some) pluralStringResource(R.plurals.files, files.size, files.size) + ", " + context.size(files.sumOf { it.size }) else stringResource(R.string.clean_none),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(stringResource(about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (some) LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp), userScrollEnabled = false) {
                items(files.take(12), { it.uri.toString() }) { MediaThumb(it.uri, it.type, Modifier.size(76.dp, 90.dp).clip(RoundedCornerShape(ThumbCorner)), badged = false) }
            }
        }
    }
}

/** How far a card has to be moved until letting go decides, as a part of its width. */
private const val FAR = 0.3f

@Composable
private fun Deck(files: List<LibraryFile>, decided: List<Boolean>, vm: CleanViewModel, go: Navigator) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val at = decided.size
    // Which card is on its way, and how far, -1 to 1. Those below it come nearer as it leaves; the next one begins at rest whatever became of this one.
    var way by remember { mutableStateOf(at to 0f) }
    var asked by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    fun ask(delete: Boolean) {
        if (asked?.first != at) asked = at to delete
    }
    val deck = @Composable { modifier: Modifier ->
        Box(modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 40.dp), Alignment.Center) {
            (2 downTo 0).forEach { depth ->
                val file = files.getOrNull(at + depth) ?: return@forEach
                key(file.uri) {
                    Card(
                        file, depth, { if (way.first == at) way.second else 0f }, asked?.takeIf { depth == 0 && it.first == at }?.second, { way = at to it },
                        {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                            vm.decide(it)
                        },
                    ) { go.viewer(listOf(Preview(file.uri.toString(), file.type, mime = file.mime)), file.uri.toString()) }
                }
            }
        }
    }
    fun undo() {
        // It comes back from where it went.
        way = (at - 1) to if (decided.last()) -1f else 1f
        asked = null
        vm.undo()
    }
    if (LocalConfiguration.current.screenHeightDp < 480) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        deck(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Choices(files.getOrNull(at), decided, files.size, ::ask, ::undo) }
    } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        deck(Modifier.weight(1f).fillMaxWidth())
        Choices(files.getOrNull(at), decided, files.size, ::ask, ::undo)
    }
}

/** What is known of the [file] on top, and the same choices as with the finger. */
@Composable
private fun ColumnScope.Choices(file: LibraryFile?, decided: List<Boolean>, all: Int, onAsk: (Boolean) -> Unit, onUndo: () -> Unit) {
    val context = LocalContext.current
    if (file != null) Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("@${file.username}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(listOfNotNull(context.size(file.size), date(file.addedAt)).joinToString(", "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val left = all - decided.size
    Row(Modifier.padding(start = 24.dp, end = 24.dp, top = 10.dp).widthIn(max = 420.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        LinearProgressIndicator({ decided.size / all.toFloat() }, Modifier.weight(1f).clearAndSetSemantics { }, drawStopIndicator = { })
        Text(pluralStringResource(R.plurals.clean_left, left, left), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Row(Modifier.padding(vertical = 16.dp), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
        Choice(Icons.Default.Delete, R.string.delete, MaterialTheme.colorScheme.error, 64) { onAsk(true) }
        Choice(Icons.AutoMirrored.Filled.Undo, R.string.undo, MaterialTheme.colorScheme.onSurfaceVariant, 48, enabled = decided.isNotEmpty(), onUndo)
        Choice(Icons.Default.Check, R.string.keep, Brand.successColor(MaterialTheme.colorScheme.isDark), 64) { onAsk(false) }
    }
}

@Composable
private fun Choice(icon: ImageVector, label: Int, color: Color, size: Int, enabled: Boolean = true, onClick: () -> Unit) {
    val ink = color.copy(alpha = if (enabled) 1f else 0.3f)
    IconButton(onClick, Modifier.size(size.dp).border(2.dp, ink, CircleShape), enabled) { Icon(icon, stringResource(label), Modifier.size((size * 0.45f).dp), ink) }
}

/**
 * [depth] is how many cards lie on top of this one; the uppermost has gone as far as [way] tells. [asked] sends it off as if a finger had done it: true to delete.
 * [onDecide] is called once it is out of sight.
 */
@Composable
private fun Card(file: LibraryFile, depth: Int, way: () -> Float, asked: Boolean?, onWay: (Float) -> Unit, onDecide: (Boolean) -> Unit, onOpen: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val screen = LocalWindowInfo.current.containerSize.width
    // One that was taken back begins outside.
    val offset = remember { Animatable(if (depth == 0) Offset(way() * screen, 0f) else Offset.Zero, Offset.VectorConverter) }
    val decide by rememberUpdatedState(onDecide)
    var width by remember { mutableFloatStateOf(1f) }
    var low by remember { mutableStateOf(false) }
    suspend fun leave(delete: Boolean) {
        offset.animateTo(Offset(width * if (delete) -1.6f else 1.6f, offset.value.y), Motion.throwOut) { onWay((value.x / width).coerceIn(-1f, 1f)) }
        decide(delete)
    }
    suspend fun comeBack() {
        offset.animateTo(Offset.Zero, Motion.offsetSnappy) { onWay((value.x / width).coerceIn(-1f, 1f)) }
    }
    // Without black bars beside it, whatever its shape.
    val shape = if (file.type == MediaType.AUDIO) 1f else if (file.width > 0 && file.height > 0) (file.width.toFloat() / file.height).coerceIn(0.45f, 2.2f) else 0.75f
    LaunchedEffect(asked) { if (asked != null) leave(asked) else if (offset.value != Offset.Zero) comeBack() }
    Box(
        Modifier.widthIn(max = 420.dp).aspectRatio(shape).graphicsLayer {
            width = size.width.coerceAtLeast(1f)
            val back = (depth - abs(way())).coerceAtLeast(0f)
            scaleX = 1f - 0.05f * back
            scaleY = scaleX
            translationX = offset.value.x
            // Its lower edge looks out from under the one above.
            translationY = offset.value.y * 0.4f + back * 14.dp.toPx() + size.height * (1f - scaleX) / 2
            // Held at its lower half, a card turns the other way.
            rotationZ = (if (low) -1 else 1) * 16f * (offset.value.x / width).coerceIn(-1f, 1f)
        }.then(
            if (depth > 0) Modifier else Modifier.pointerInput(Unit) {
                val far = size.width * FAR
                var side = 0
                detectDragGestures(
                    onDragStart = { low = it.y > size.height / 2 },
                    onDragEnd = { scope.launch { if (abs(offset.value.x) > far) leave(offset.value.x < 0) else comeBack() } },
                    onDragCancel = { scope.launch { comeBack() } },
                ) { change, by ->
                    change.consume()
                    val to = offset.value + by
                    val now = if (to.x > far) 1 else if (to.x < -far) -1 else 0
                    if (now != side && now != 0) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                    side = now
                    onWay((to.x / size.width).coerceIn(-1f, 1f))
                    scope.launch { offset.snapTo(to) }
                }
            },
        ),
        Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh).semantics { contentDescription = file.name }.clickable(onClick = onOpen)) {
            if (file.type == MediaType.AUDIO) MediaThumb(null, file.type, Modifier.fillMaxSize())
            else AsyncImage(file.uri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            if (file.type != MediaType.IMAGE) Box(Modifier.align(Alignment.Center).size(72.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape), Alignment.Center) {
                Icon(Icons.Default.PlayArrow, stringResource(R.string.play), Modifier.size(40.dp), Color.White)
            }
            Stamp(stringResource(R.string.delete), Brand.failure.base, Modifier.align(Alignment.TopEnd)) { -offset.value.x / width }
            Stamp(stringResource(R.string.keep), Brand.successColor(dark = false), Modifier.align(Alignment.TopStart)) { offset.value.x / width }
        }
    }
}

/** Says what letting go would do, the clearer the nearer it is. */
@Composable
private fun Stamp(text: String, color: Color, modifier: Modifier, share: () -> Float) = Text(
    text, modifier.padding(20.dp).graphicsLayer { alpha = (share() / FAR).coerceIn(0f, 1f) }.background(color, CircleShape).padding(horizontal = 20.dp, vertical = 10.dp),
    Color.White, style = MaterialTheme.typography.titleLarge,
)

/** Everything that is about to be deleted. A tap takes a file out again. */
@Composable
private fun Heap(files: List<LibraryFile>, decided: List<Boolean>, vm: CleanViewModel) {
    val context = LocalContext.current
    val rescued by vm.rescued.collectAsStateWithLifecycle()
    val heap = remember(files, decided) { files.filterIndexed { index, _ -> decided.getOrNull(index) == true } }
    val gone = heap.filter { it.uri !in rescued }
    val bytes = gone.sumOf { it.size }
    var asking by remember { mutableStateOf(false) }
    if (asking) ConfirmDelete(gone.size, bytes, forgiving = false, { asking = false }) { vm.delete(gone) }
    Column(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (heap.isEmpty()) EmptyView(R.string.clean_nothing, icon = Icons.Outlined.CheckCircle)
                else Text(stringResource(R.string.clean_review), Modifier.padding(8.dp), style = MaterialTheme.typography.bodyLarge)
            }
            items(heap, key = { it.uri.toString() }) { file ->
                val out = file.uri in rescued
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(ThumbCorner)).semantics { contentDescription = file.name }.pressable { vm.rescue(file.uri) }) {
                    MediaThumb(file.uri, file.type, Modifier.fillMaxSize().graphicsLayer { alpha = if (out) 0.35f else 1f }, badged = false)
                    Icon(
                        if (out) Icons.Default.Check else Icons.Default.Delete, stringResource(if (out) R.string.keep else R.string.delete),
                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(26.dp).background(if (out) Brand.successColor(dark = false) else Brand.failure.base, CircleShape).padding(5.dp), Color.White,
                    )
                }
            }
        }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (gone.isEmpty()) MainButton(stringResource(R.string.close), Icons.Default.Check, { vm.open(null) })
            else MainButton(
                pluralStringResource(R.plurals.clean_delete, gone.size, gone.size, context.size(bytes)), Icons.Default.Delete, { if (canTakeBack) vm.delete(gone) else asking = true },
                color = MaterialTheme.colorScheme.error, onColor = MaterialTheme.colorScheme.onError,
            )
        }
    }
}
