package com.savegram.app.ui.library

import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.savegram.app.R
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.domain.model.MediaType
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.ConfirmDelete
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.MAX_SHARED
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.Pick
import com.savegram.app.ui.common.SearchField
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.shareFiles
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import com.savegram.app.ui.viewer.Preview

private val KINDS = listOf(MediaType.IMAGE to R.string.filter_photos, MediaType.VIDEO to R.string.filter_videos, MediaType.AUDIO to R.string.filter_audio)

@Composable
fun LibraryScreen(go: Navigator, vm: LibraryViewModel = hiltViewModel()) {
    val files by vm.files.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val refused by vm.refused.collectAsStateWithLifecycle()
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    var type by rememberSaveable { mutableStateOf<MediaType?>(null) }
    var order by rememberSaveable { mutableStateOf(Order.PAGE) }
    var query by rememberSaveable { mutableStateOf("") }
    var liked by rememberSaveable { mutableStateOf(false) }
    /** [Shelf.key] of the page whose files are shown, and their order. Null: all pages. */
    var album by rememberSaveable { mutableStateOf<String?>(null) }
    var inside by rememberSaveable { mutableStateOf(Order.MONTH) }
    // Files may have been deleted in the gallery app meanwhile.
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(refused) {
        refused?.let { context.toast(if (it == 0) resources.getString(R.string.deleted) else resources.getQuantityString(R.plurals.delete_failed, it, it)) }
        vm.refused.value = null
    }
    val selecting = selected.isNotEmpty()
    // The last file of the page was deleted.
    LaunchedEffect(files, album) { if (files?.none { it.album == album } == true) album = null }
    BackHandler(album != null) { album = null }
    BackHandler(selecting) { vm.unselect() }

    fun order(page: String?) = if (page == null) order else inside

    /** Everything of one page, or of all of them. */
    fun files(page: String?) = files.orEmpty().filter { page == null || it.album == page }

    /** The same as it is shown. */
    fun shelves(page: String?) = shelves(files(page).filter { !liked || it.uri.toString() in favourites }, type, query, order(page))

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        AnimatedVisibility(selecting, enter = Motion.revealIn, exit = Motion.revealOut) {
            SelectionBar(files.orEmpty().filter { it.uri in selected }, vm) { vm.select(shelves(album).flatMap { shelf -> shelf.files.map { it.uri } }) }
        }
        // The overview is found again where it was left.
        val places = rememberSaveableStateHolder()
        AnimatedContent(
            album, Modifier.fillMaxSize(),
            { (if (targetState == null) -1 else 1).let { Motion.enter(it) togetherWith Motion.exit(it) } }, label = "album",
        ) { page ->
            places.SaveableStateProvider(page.orEmpty()) {
                val shown = order(page)
                val scope = remember(files, page) { files(page) }
                val shelves = remember(scope, type, query, shown, liked, favourites) { shelves(page) }
                val previews = remember(shelves) { shelves.flatMap { it.files }.map { Preview(it.uri.toString(), it.type, mime = it.mime) } }
                val entrance = rememberEntrance()
                LazyVerticalStaggeredGrid(
                    StaggeredGridCells.Adaptive(if (shown == Order.PAGE) 152.dp else 104.dp), // two pages or three files next to each other on a phone
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (shown == Order.PAGE) 12.dp else 4.dp),
                    verticalItemSpacing = if (shown == Order.PAGE) 12.dp else 4.dp,
                ) {
                    item("head", span = StaggeredGridItemSpan.FullLine) {
                        Column {
                            val some = previews.any { it.type != MediaType.AUDIO }
                            Head(scope, scope.firstOrNull()?.takeIf { page != null }, { album = null }, go, query, { query = it }, if (some) ({ go.feed(previews) }) else null)
                            if (scope.isNotEmpty()) {
                                Kinds(scope, type) { type = it }
                                Orders(shown, page != null, { if (page == null) order = it else inside = it }, liked, liked || favourites.isNotEmpty()) { liked = it }
                            }
                        }
                    }
                    if (files != null && shelves.isEmpty()) {
                        item("empty", span = StaggeredGridItemSpan.FullLine) {
                            // In line with the title, although the list itself has a margin.
                            val shift = Modifier.offset(x = (-12).dp)
                            when {
                                files.isNullOrEmpty() -> EmptyView(R.string.library_empty, shift, icon = Icons.Outlined.PhotoLibrary, subtitle = R.string.library_empty_hint)
                                liked && query.isBlank() && type == null && page == null -> EmptyView(R.string.liked_empty, shift, icon = Icons.Outlined.FavoriteBorder, subtitle = R.string.liked_empty_hint)
                                else -> EmptyView(R.string.library_no_match, shift, icon = Icons.Outlined.SearchOff)
                            }
                        }
                    }
                    if (shown == Order.PAGE) {
                        itemsIndexed(shelves, key = { _, shelf -> "a${shelf.key}" }) { index, shelf ->
                            val whole = remember(shelf) { shelf.files.mapTo(mutableSetOf()) { it.uri } }
                            AlbumCard(
                                shelf, picked = selecting && selected.containsAll(whole), selecting,
                                Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index), { album = shelf.key },
                            ) { vm.toggleAll(whole) }
                        }
                        return@LazyVerticalStaggeredGrid
                    }
                    var before = 0
                    shelves.forEach { shelf ->
                        val first = before
                        before += shelf.files.size
                        if (shelf.title.isNotEmpty()) {
                            item("t${shelf.title}", span = StaggeredGridItemSpan.FullLine) {
                                val whole = remember(shelf) { shelf.files.mapTo(mutableSetOf()) { it.uri } }
                                ShelfTitle(shelf, selecting) { vm.toggleAll(whole) }
                            }
                        }
                        itemsIndexed(shelf.files, key = { _, file -> file.uri.toString() }) { index, file ->
                            FileCell(
                                file, file.uri in selected, selecting, file.uri.toString() in favourites,
                                Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, first + index),
                                { go.viewer(previews, file.uri.toString()) },
                            ) { vm.toggle(file.uri) }
                        }
                    }
                }
            }
        }
    }
}

/** What is shown and how much of it there is. [page] is any file of the page whose files are shown, null for all pages. [onWatch] shows them one after the other. */
@Composable
private fun Head(files: List<LibraryFile>, page: LibraryFile?, onBack: () -> Unit, go: Navigator, query: String, onQuery: (String) -> Unit, onWatch: (() -> Unit)?) {
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(query.isNotEmpty()) }
    val words: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Text(
                if (page == null) stringResource(R.string.tab_library) else "@${page.username}", Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (files.isNotEmpty()) {
                // The room that is left changes along with the files.
                val free = remember(files) { Environment.getDataDirectory().usableSpace }.takeIf { page == null && it > 0 }
                Text(
                    listOfNotNull(
                        context.size(remember(files) { files.sumOf { it.size } }), pluralStringResource(R.plurals.files, files.size, files.size),
                        free?.let { stringResource(R.string.space_left, context.size(it)) },
                    ).joinToString(", "),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    Column(Modifier.padding(start = 8.dp, top = if (page == null) 12.dp else 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Names can be long, so they get a line of their own.
            if (page == null) words(Modifier.weight(1f))
            else Box(Modifier.weight(1f).offset(x = (-14).dp)) { BackButton(onBack) }
            if (page?.platform != null) {
                IconButton({ go.profile(page.platform, page.username) }) { Icon(Icons.Default.AccountCircle, stringResource(R.string.open_page)) }
            }
            if (files.isNotEmpty() && !searching) {
                IconButton({ searching = true }) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
            }
            if (onWatch != null) {
                val hint = stringResource(R.string.feed_hint)
                Button(onWatch, Modifier.padding(start = 4.dp).semantics { contentDescription = hint }, contentPadding = PaddingValues(start = 12.dp, end = 18.dp)) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.padding(end = 4.dp).size(22.dp))
                    Text(stringResource(R.string.feed), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        if (page != null) words(Modifier.padding(top = 4.dp, end = 8.dp))
        AnimatedVisibility(searching, enter = Motion.revealIn, exit = Motion.revealOut) {
            SearchField(query, onQuery, stringResource(R.string.search_library), Modifier.padding(top = 12.dp, end = 8.dp)) { searching = false; onQuery("") }
        }
    }
}

/** How much room each kind takes, and a tap shows only that one. */
@Composable
private fun Kinds(files: List<LibraryFile>, type: MediaType?, onType: (MediaType?) -> Unit) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.isDark
    val used = remember(files) { KINDS.associate { (kind) -> kind to files.filter { it.type == kind }.sumOf { it.size } } }
    Column(Modifier.padding(start = 8.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        UsedBar(used, type, dark)
        // The buttons are wider than what is seen of them; their coloured squares belong under the start of the bar.
        FlowRow(Modifier.offset(x = (-8).dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KINDS.filter { (kind) -> files.any { it.type == kind } }.forEach { (kind, label) ->
                KindButton(stringResource(label), context.size(used.getValue(kind)), Brand.typeColor(kind, dark), type == kind) { onType(if (type == kind) null else kind) }
            }
        }
    }
}

@Composable
private fun Orders(order: Order, inside: Boolean, onOrder: (Order) -> Unit, liked: Boolean, canLike: Boolean, onLiked: (Boolean) -> Unit) =
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Order.PAGE to R.string.order_page, Order.MONTH to R.string.order_month, Order.SIZE to R.string.order_size).drop(if (inside) 1 else 0).forEach { (value, label) ->
            Pick(order == value, stringResource(label)) { onOrder(value) }
        }
        if (canLike) Pick(liked, stringResource(R.string.filter_liked), Icons.Default.Favorite) { onLiked(!liked) }
    }

/** Everything from one page: its latest pictures, whose it is and how much there is. */
@Composable
private fun AlbumCard(shelf: Shelf, picked: Boolean, selecting: Boolean, modifier: Modifier, onOpen: () -> Unit, onPick: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val shrink = animateFloatAsState(if (picked) 0.94f else 1f, Motion.touch, label = "picked")
    val corner = RoundedCornerShape(ThumbCorner)
    Column(
        modifier.graphicsLayer { scaleX = shrink.value; scaleY = shrink.value }.clip(corner).semantics(mergeDescendants = true) { selected = picked }.combinedClickable(
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onPick()
            },
            onClick = if (selecting) onPick else onOpen,
        ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.1f).clip(corner).then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, corner) else Modifier)) {
            val covers = remember(shelf) { shelf.files.filter { it.type != MediaType.AUDIO }.take(3).ifEmpty { shelf.files.take(1) } }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Cover(covers[0], Modifier.weight(2f))
                if (covers.size == 3) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Cover(covers[1], Modifier.weight(1f))
                    Cover(covers[2], Modifier.weight(1f))
                }
            }
            if (picked) Icon(
                Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
                MaterialTheme.colorScheme.primary,
            )
        }
        Column(Modifier.padding(start = 2.dp, end = 2.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                shelf.platform?.let { Icon(platformIcon(it), it.label, Modifier.size(15.dp), Brand.platformColor(it, MaterialTheme.colorScheme.isDark)) }
                Text(shelf.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                pluralStringResource(R.plurals.files, shelf.files.size, shelf.files.size) + ", " + context.size(remember(shelf) { shelf.files.sumOf { it.size } }),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Cover(file: LibraryFile, modifier: Modifier) = MediaThumb(file.uri, file.type, modifier.fillMaxSize(), badged = false)

/** The used storage in parts. The buttons below name them, so the bar itself says nothing to a screen reader. */
@Composable
private fun UsedBar(used: Map<MediaType, Long>, type: MediaType?, dark: Boolean) {
    val total = used.values.sum().coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(end = 8.dp).height(14.dp).clip(RoundedCornerShape(4.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        used.filterValues { it > 0 }.forEach { (kind, bytes) ->
            val shown = animateFloatAsState(if (type == null || type == kind) 1f else 0.25f, Motion.gentle, label = "part")
            // Never so narrow that it cannot be seen.
            Spacer(Modifier.weight((bytes.toFloat() / total).coerceAtLeast(0.02f)).fillMaxHeight().graphicsLayer { alpha = shown.value }.background(Brand.typeColor(kind, dark)))
        }
    }
}

@Composable
private fun KindButton(label: String, size: String, color: Color, on: Boolean, onClick: () -> Unit) {
    Surface(
        on, onClick, Modifier.heightIn(min = 48.dp), shape = MaterialTheme.shapes.small,
        color = if (on) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
    ) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(color))
            Column {
                Text(label, style = MaterialTheme.typography.labelLarge)
                Text(size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ShelfTitle(shelf: Shelf, selecting: Boolean, onPick: () -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp, bottom = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(shelf.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                pluralStringResource(R.plurals.files, shelf.files.size, shelf.files.size) + ", " + context.size(remember(shelf) { shelf.files.sumOf { it.size } }),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(selecting, enter = Motion.iconIn, exit = Motion.iconOut) {
            IconButton(onPick) { Icon(Icons.Default.SelectAll, stringResource(R.string.select_all_of, shelf.title)) }
        }
    }
}

@Composable
private fun SelectionBar(chosen: List<LibraryFile>, vm: LibraryViewModel, onAll: () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var asking by remember { mutableStateOf(false) }
    val bytes = remember(chosen) { chosen.sumOf { it.size } }
    if (asking) ConfirmDelete(chosen.size, bytes, { asking = false }) { vm.delete(chosen.mapTo(mutableSetOf()) { it.uri }) }
    Surface(color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary, shape = MaterialTheme.shapes.large, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(vm::unselect) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
            Text(
                stringResource(R.string.selected_size, chosen.size, context.size(bytes)),
                Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            IconButton(onAll) { Icon(Icons.Default.SelectAll, stringResource(R.string.select_all)) }
            IconButton({
                if (chosen.size > MAX_SHARED) context.toast(resources.getString(R.string.share_limit, MAX_SHARED))
                else context.shareFiles(chosen.map { it.uri to it.mime })
            }) { Icon(Icons.Default.Share, stringResource(R.string.share)) }
            IconButton({ asking = true }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
        }
    }
}

/** A picture in its own shape, within reason: a very long one would push everything else away. */
private val LibraryFile.shape: Float get() = if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.5f, 1.8f) else 1f

@Composable
private fun FileCell(file: LibraryFile, picked: Boolean, selecting: Boolean, liked: Boolean, modifier: Modifier, onOpen: () -> Unit, onPick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val shrink = animateFloatAsState(if (picked) 0.92f else 1f, Motion.touch, label = "picked")
    val corner = RoundedCornerShape(ThumbCorner)
    Box(
        modifier
            .aspectRatio(file.shape)
            .sharedMedia(file.uri.toString())
            .graphicsLayer { scaleX = shrink.value; scaleY = shrink.value }
            .clip(corner)
            .then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, corner) else Modifier)
            .semantics { contentDescription = file.name; selected = picked }
            .combinedClickable(
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onPick()
                },
                onClick = if (selecting) onPick else onOpen,
            ),
    ) {
        MediaThumb(file.uri, file.type, Modifier.fillMaxSize())
        if (file.type == MediaType.AUDIO) {
            Text(
                file.name, Modifier.align(Alignment.BottomStart).padding(8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (liked) Icon(
            Icons.Default.Favorite, stringResource(R.string.liked), Modifier.align(Alignment.TopStart).padding(5.dp).size(22.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(4.dp),
            Brand.heart,
        )
        AnimatedContent(
            picked, Modifier.align(Alignment.TopEnd).padding(6.dp), { Motion.iconIn togetherWith Motion.iconOut }, label = "tick",
        ) { on ->
            if (on) Icon(Icons.Default.CheckCircle, null, Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface), MaterialTheme.colorScheme.primary)
        }
    }
}
