package com.savegram.app.ui.library

import android.net.Uri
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.savegram.app.R
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.domain.Period
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.ui.HideDock
import com.savegram.app.ui.LocalDockRoom
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.AnimatedCount
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.BarSymbols
import com.savegram.app.ui.common.ConfirmDelete
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.FastScroller
import com.savegram.app.ui.common.MAX_SHARED
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.Pick
import com.savegram.app.ui.common.Press
import com.savegram.app.ui.common.SearchField
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.colorField
import com.savegram.app.ui.common.pinchCells
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.rememberGridView
import com.savegram.app.ui.common.shareFiles
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.strokeToChoose
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.LocalOwnField
import com.savegram.app.ui.theme.fieldOf
import com.savegram.app.ui.theme.isDark
import java.text.NumberFormat

private val KINDS = listOf(MediaType.IMAGE to R.string.filter_photos, MediaType.VIDEO to R.string.filter_videos, MediaType.AUDIO to R.string.filter_audio)

/** More files than this are only deleted after a question, even where they can come back. */
private const val MANY = 20

/** The margin of the list on both sides. */
private val EDGE = 12.dp

@Composable
fun LibraryScreen(go: Navigator, vm: LibraryViewModel = hiltViewModel()) {
    val choosing by vm.choosing.collectAsStateWithLifecycle()
    val refused by vm.refused.collectAsStateWithLifecycle()
    val album by vm.album.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    // Files may have been deleted in the gallery app meanwhile.
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(refused) {
        val count = refused ?: return@LaunchedEffect
        // Where files can be taken back, that offer says they are gone.
        if (count > 0) context.toast(resources.getQuantityString(R.plurals.delete_failed, count, count)) else if (!vm.forgiving) context.toast(R.string.deleted)
        vm.refused.value = null
    }
    BackHandler(album != null) { vm.album.value = null }
    BackHandler(choosing) { vm.unselect() }
    HideDock(choosing)
    if (album != null) BarSymbols(top = false, bottom = !MaterialTheme.colorScheme.isDark)

    Box(Modifier.fillMaxSize()) {
        // The overview is found again where it was left.
        val places = rememberSaveableStateHolder()
        AnimatedContent(
            album, Modifier.fillMaxSize(),
            { (if (targetState == null) -1 else 1).let { Motion.enter(it) togetherWith Motion.exit(it) } }, label = "album",
        ) { page -> places.SaveableStateProvider(page.orEmpty()) { Page(page, choosing, vm, go) } }
        AnimatedVisibility(choosing, Modifier.align(Alignment.BottomCenter), Motion.barIn, Motion.barOut) { ChoiceBar(vm, album) }
    }
}

/** All pages, or the files of one. */
@Composable
private fun Page(page: String?, choosing: Boolean, vm: LibraryViewModel, go: Navigator) {
    val shown by vm.page(page).collectAsStateWithLifecycle()
    val wish by vm.wish.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    val cells by vm.cells.collectAsStateWithLifecycle()
    val inTrash by vm.inTrash.collectAsStateWithLifecycle()
    val avatars by vm.avatars.collectAsStateWithLifecycle()
    val recap by vm.recap.collectAsStateWithLifecycle()
    val recapSeen by vm.recapSeen.collectAsStateWithLifecycle()
    val now = shown
    val order = now?.order ?: if (page == null) wish.order else wish.inside
    val albums = order == Order.PAGE
    val entrance = rememberEntrance()
    val press = remember { Press() }
    val grid = rememberLazyStaggeredGridState()
    val small = cells >= 2
    // The numbers say in which order files are handed on.
    val numbers = remember(selected) { HashMap<Uri, Int>().apply { selected.forEachIndexed { index, uri -> put(uri, index + 1) } } }
    val keys = remember(now) { now?.uris?.map { it.toString() }.orEmpty() }
    val chosen = remember(selected) { selected.mapTo(LinkedHashSet<Any>()) { it.toString() } }
    val gap = if (albums) 12.dp else if (small) 2.dp else 4.dp

    Box(Modifier.fillMaxSize()) {
        LazyVerticalStaggeredGrid(
            // Two pages beside each other on a phone, or as many files as somebody likes.
            StaggeredGridCells.Adaptive(if (albums) 152.dp else LibraryViewModel.SIZES[cells].dp),
            Modifier.fillMaxSize().then(
                if (albums) Modifier
                else Modifier.pinchCells(vm::resize).strokeToChoose(rememberGridView(grid), keys, chosen, press) { all -> vm.select(all.map { Uri.parse(it as String) }) },
            ),
            grid,
            contentPadding = PaddingValues(start = EDGE, end = EDGE, bottom = LocalDockRoom.current + 16.dp),
            horizontalArrangement = Arrangement.spacedBy(gap), verticalItemSpacing = gap,
        ) {
            item("head", span = StaggeredGridItemSpan.FullLine) {
                Column {
                    val scope = now?.scope.orEmpty()
                    val watch = now?.previews?.takeIf { files -> files.any { it.type != MediaType.AUDIO } }?.let { { go.feed(it) } }
                    if (page == null) Head(scope, now, wish, vm, watch) else AlbumHead(scope, avatars[page], wish, vm, go, watch)
                    if (page == null && !choosing && wish.query.isBlank()) recap?.takeIf { (period) -> recapSeen != null && recapSeen != period.key }?.let { (period, count) ->
                        RecapCard(period, count) {
                            vm.looksBack(period)
                            go.recap(period)
                        }
                    }
                    if (scope.isNotEmpty()) {
                        Kinds(scope, wish.type) { type -> vm.want { it.copy(type = type) } }
                        Orders(order, page != null, wish.liked, wish.liked || favourites.isNotEmpty(), vm)
                    }
                }
            }
            if (now != null && now.shelves.isEmpty()) {
                item("empty", span = StaggeredGridItemSpan.FullLine) {
                    // In line with the title, although the list itself has a margin.
                    val shift = Modifier.offset(x = -EDGE)
                    when {
                        now.scope.isEmpty() -> EmptyView(R.string.library_empty, shift, icon = Icons.Outlined.PhotoLibrary, subtitle = R.string.library_empty_hint)
                        wish.liked && wish.query.isBlank() && wish.type == null && page == null -> EmptyView(R.string.liked_empty, shift, icon = Icons.Outlined.FavoriteBorder, subtitle = R.string.liked_empty_hint)
                        else -> EmptyView(R.string.library_no_match, shift, icon = Icons.Outlined.SearchOff)
                    }
                }
            }
            if (albums) itemsIndexed(now?.shelves.orEmpty(), key = { _, shelf -> "a${shelf.key}" }) { index, shelf ->
                val whole = remember(shelf) { shelf.files.mapTo(LinkedHashSet()) { it.uri } }
                AlbumCard(
                    shelf, avatars[shelf.key], picked = choosing && selected.containsAll(whole), choosing,
                    Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index), { vm.album.value = shelf.key },
                ) { vm.toggleAll(whole) }
            } else {
                var before = 0
                now?.shelves?.forEach { shelf ->
                    val first = before
                    before += shelf.files.size
                    if (shelf.title.isNotEmpty()) {
                        item("t${shelf.title}", span = StaggeredGridItemSpan.FullLine) {
                            val whole = remember(shelf) { shelf.files.mapTo(LinkedHashSet()) { it.uri } }
                            ShelfTitle(shelf, choosing) { vm.toggleAll(whole) }
                        }
                    }
                    itemsIndexed(shelf.files, key = { _, file -> file.uri.toString() }) { index, file ->
                        FileCell(
                            file, numbers[file.uri] ?: 0, choosing, file.uri.toString() in favourites, small,
                            Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, first + index), { vm.toggle(file.uri) },
                        ) {
                            when {
                                press.long -> Unit
                                choosing -> vm.toggle(file.uri)
                                else -> go.viewer(now.previews, file.uri.toString())
                            }
                        }
                    }
                }
            }
            if (page == null && now?.scope?.isNotEmpty() == true) item("clean", span = StaggeredGridItemSpan.FullLine) {
                ToolRow(Icons.Default.CleaningServices, stringResource(R.string.clean), stringResource(R.string.clean_row), Modifier.padding(top = 16.dp), go::clean)
            }
            val again = recap?.takeIf { (period) -> page == null && recapSeen == period.key }
            if (again != null) item("recap", span = StaggeredGridItemSpan.FullLine) {
                val (period, count) = again
                ToolRow(Icons.Default.AutoAwesome, stringResource(R.string.recap, period.words()), stringResource(R.string.recap_card, NumberFormat.getInstance().format(count)), Modifier) { go.recap(period) }
            }
            if (page == null && inTrash > 0) item("trash", span = StaggeredGridItemSpan.FullLine) {
                ToolRow(Icons.Default.RestoreFromTrash, stringResource(R.string.trash), pluralStringResource(R.plurals.trash_files, inTrash, inTrash), Modifier, go::trash)
            }
        }
        // The clock stays readable on the same colour when the block has scrolled away.
        val scrolled by remember { derivedStateOf { grid.canScrollBackward } }
        if (page != null && scrolled) Spacer(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(fieldOf(now?.scope?.firstOrNull()?.platform).base))
        if (!albums && now != null && now.files.isNotEmpty()) {
            val context = LocalContext.current
            // For every cell of the grid what the handle says there.
            val labels = remember(now, context) {
                buildList {
                    add(null)
                    now.shelves.forEach { shelf ->
                        if (shelf.title.isNotEmpty()) add(shelf.title)
                        shelf.files.forEach { add(if (order == Order.SIZE) context.size(it.size) else shelf.title) }
                    }
                }
            }
            FastScroller(
                grid, { index -> labels.getOrNull(index) ?: labels[1].orEmpty() },
                Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(top = 56.dp, bottom = LocalDockRoom.current + 8.dp),
            )
        }
    }
}

/** What there is and what can be done with it. [onWatch] shows the files one after the other. */
@Composable
private fun Head(scope: List<LibraryFile>, shown: Shown?, wish: Wish, vm: LibraryViewModel, onWatch: (() -> Unit)?) {
    val context = LocalContext.current
    var searching by rememberSaveable { mutableStateOf(wish.query.isNotEmpty()) }
    Column(Modifier.statusBarsPadding().padding(start = 8.dp, top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.tab_library), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (scope.isNotEmpty()) {
                    // The room that is left changes along with the files.
                    val free = remember(scope) { Environment.getDataDirectory().usableSpace }.takeIf { it > 0 }
                    val found = shown?.takeIf { wish.query.isNotBlank() && it.files.isNotEmpty() }
                    Text(
                        if (found != null) remember(found) { found.files.distinctBy { it.album }.size }.let { pages -> pluralStringResource(R.plurals.found_files, found.files.size, found.files.size, pages) }
                        else listOfNotNull(amount(scope), free?.let { stringResource(R.string.space_left, context.size(it)) }).joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (scope.isNotEmpty()) {
                if (!searching) IconButton({ searching = true }) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
                IconButton(vm::choose) { Icon(Icons.Default.Checklist, stringResource(R.string.choose)) }
            }
            if (onWatch != null) {
                val hint = stringResource(R.string.feed_hint)
                Button(onWatch, Modifier.padding(start = 4.dp).semantics { contentDescription = hint }, contentPadding = PaddingValues(start = 12.dp, end = 18.dp)) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.padding(end = 4.dp).size(22.dp))
                    Text(stringResource(R.string.feed), style = MaterialTheme.typography.titleSmall)
                }
            }
        }
        Search(searching, wish, vm, Modifier.padding(top = 12.dp, end = 8.dp)) { searching = false }
    }
}

/** The field, and as long as it is empty the hashtags that would find most. */
@Composable
private fun Search(open: Boolean, wish: Wish, vm: LibraryViewModel, modifier: Modifier, onClose: () -> Unit) {
    // Kept here: a detour through a flow is a moment late, and keyboards that build up letters (as for Vietnamese) then lose some.
    var text by rememberSaveable { mutableStateOf(wish.query) }
    val hashtags by vm.hashtags.collectAsStateWithLifecycle()
    fun search(words: String) {
        text = words
        vm.want { it.copy(query = words) }
    }
    LaunchedEffect(open) { if (open) vm.loadHashtags() }
    AnimatedVisibility(open, enter = Motion.revealIn, exit = Motion.revealOut) {
        Column(modifier) {
            SearchField(text, ::search, stringResource(R.string.search_library)) { onClose(); search("") }
            AnimatedVisibility(text.isEmpty() && hashtags.isNotEmpty(), enter = Motion.revealIn, exit = Motion.revealOut) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    hashtags.forEach { (tag, count) ->
                        SuggestionChip(
                            { search(tag) }, { Text("$tag  $count") }, shape = CircleShape, border = null,
                            colors = SuggestionChipDefaults.suggestionChipColors(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun amount(files: List<LibraryFile>): String =
    LocalContext.current.size(remember(files) { files.sumOf { it.size } }) + ", " + pluralStringResource(R.plurals.files, files.size, files.size)

/** Reaches [EDGE] further on both sides than the list lets it. */
private fun Modifier.acrossTheEdges() = layout { measurable, constraints ->
    val extra = EDGE.roundToPx()
    val width = constraints.maxWidth + 2 * extra
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/** An album begins like the page it comes from. */
@Composable
private fun AlbumHead(scope: List<LibraryFile>, pinned: PinnedPage?, wish: Wish, vm: LibraryViewModel, go: Navigator, onWatch: (() -> Unit)?) {
    val any = scope.firstOrNull()
    val field = fieldOf(any?.platform)
    var searching by rememberSaveable { mutableStateOf(wish.query.isNotEmpty()) }
    Column {
        Column(
            Modifier.acrossTheEdges().clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(field.base).statusBarsPadding().padding(start = 8.dp, end = 8.dp, bottom = 20.dp),
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BackButton { vm.album.value = null }
                    Spacer(Modifier.weight(1f))
                    if (any?.platform != null) IconButton({ go.profile(any.platform, any.username) }) { Icon(Icons.Default.AccountCircle, stringResource(R.string.open_page)) }
                    if (!searching) IconButton({ searching = true }) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
                    IconButton(vm::choose) { Icon(Icons.Default.Checklist, stringResource(R.string.choose)) }
                }
            }
            Row(Modifier.padding(start = 12.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                val cover = remember(scope) { scope.firstOrNull { it.type != MediaType.AUDIO } }
                Box(Modifier.size(76.dp).clip(CircleShape).background(Color.White).padding(3.dp)) {
                    if (pinned != null || cover == null) Avatar(pinned?.avatarUrl, any?.username.orEmpty(), Modifier.fillMaxSize())
                    else MediaThumb(cover.uri, cover.type, Modifier.fillMaxSize().clip(CircleShape), badged = false)
                }
                Column(Modifier.weight(1f)) {
                    Text("@${any?.username.orEmpty()}", Modifier.semantics { heading() }, Color.White, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (scope.isNotEmpty()) Text(amount(scope), color = Color.White, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (onWatch != null) Button(
                onWatch, Modifier.padding(start = 12.dp, top = 16.dp).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(Color.White, field.base),
                contentPadding = PaddingValues(start = 16.dp, end = 22.dp),
            ) {
                Icon(Icons.Default.PlayArrow, null, Modifier.padding(end = 6.dp).size(22.dp))
                Text(stringResource(R.string.feed), style = MaterialTheme.typography.titleSmall)
            }
        }
        Search(searching, wish, vm, Modifier.padding(start = 8.dp, top = 12.dp, end = 8.dp)) { searching = false }
    }
}

/** How much room each kind takes, and a tap shows only that one. */
@Composable
private fun Kinds(files: List<LibraryFile>, type: MediaType?, onType: (MediaType?) -> Unit) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.isDark
    val used = remember(files) { KINDS.associate { (kind) -> kind to files.filter { it.type == kind }.sumOf { it.size } } }
    Column(Modifier.padding(start = 8.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
private fun Orders(order: Order, inside: Boolean, liked: Boolean, canLike: Boolean, vm: LibraryViewModel) =
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 8.dp, top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Order.PAGE to R.string.order_page, Order.MONTH to R.string.order_month, Order.SIZE to R.string.order_size).drop(if (inside) 1 else 0).forEach { (value, label) ->
            Pick(order == value, stringResource(label)) { vm.want { if (inside) it.copy(inside = value) else it.copy(order = value) } }
        }
        if (canLike) Pick(liked, stringResource(R.string.filter_liked), Icons.Default.Favorite) { vm.want { it.copy(liked = !liked) } }
    }

/** Everything from one page: its latest pictures, whose it is and how much there is. */
@Composable
private fun AlbumCard(shelf: Shelf, pinned: PinnedPage?, picked: Boolean, choosing: Boolean, modifier: Modifier, onOpen: () -> Unit, onPick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val shrink = animateFloatAsState(if (picked) 0.94f else 1f, Motion.touch, label = "picked")
    val corner = RoundedCornerShape(16.dp)
    val dark = MaterialTheme.colorScheme.isDark
    Column(
        modifier.graphicsLayer { scaleX = shrink.value; scaleY = shrink.value }.clip(corner).semantics(mergeDescendants = true) { if (choosing) selected = picked }.combinedClickable(
            onLongClickLabel = stringResource(R.string.choose),
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onPick()
            },
            onClick = if (choosing) onPick else onOpen,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.05f).clip(corner).then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, corner) else Modifier)) {
            val covers = remember(shelf) { shelf.files.filter { it.type != MediaType.AUDIO }.take(3).ifEmpty { shelf.files.take(1) } }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Cover(covers[0], Modifier.weight(2f))
                if (covers.size == 3) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Cover(covers[1], Modifier.weight(1f))
                    Cover(covers[2], Modifier.weight(1f))
                }
            }
            if (picked) Icon(
                Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface),
                MaterialTheme.colorScheme.primary,
            )
        }
        Row(Modifier.padding(start = 2.dp, end = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (pinned != null) Avatar(pinned.avatarUrl, pinned.username, Modifier.size(34.dp).border(1.5.dp, Brand.platformColor(pinned.platform, dark), CircleShape).padding(3.dp))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (pinned == null) shelf.platform?.let { Icon(platformIcon(it), it.label, Modifier.size(15.dp), Brand.platformColor(it, dark)) }
                    Text(shelf.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(amount(shelf.files), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun Cover(file: LibraryFile, modifier: Modifier) = MediaThumb(file.uri, file.type, modifier.fillMaxSize(), badged = false)

/** The used storage in parts. The buttons below name them, so the bar itself says nothing to a screen reader. */
@Composable
private fun UsedBar(used: Map<MediaType, Long>, type: MediaType?, dark: Boolean) {
    val total = used.values.sum().coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(end = 8.dp).height(14.dp).clip(RoundedCornerShape(5.dp)), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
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
private fun ShelfTitle(shelf: Shelf, choosing: Boolean, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp, bottom = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(shelf.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(amount(shelf.files), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(choosing, enter = Motion.iconIn, exit = Motion.iconOut) {
            IconButton(onPick) { Icon(Icons.Default.SelectAll, stringResource(R.string.select_all_of, shelf.title)) }
        }
    }
}

/** Leads to what was saved in a month or a year. */
@Composable
private fun RecapCard(period: Period, count: Int, onOpen: () -> Unit) = Box(
    Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp).fillMaxWidth().clip(MaterialTheme.shapes.large).pressable(onClick = onOpen).colorField(LocalOwnField.current, caught = true),
) {
    Column(Modifier.fillMaxWidth(0.72f).padding(start = 20.dp, top = 18.dp, bottom = 18.dp)) {
        Text(stringResource(R.string.recap, period.words()), color = Color.White, style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.recap_card, NumberFormat.getInstance().format(count)), color = Color.White, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Leads to something that can be done with the library as a whole. */
@Composable
private fun ToolRow(icon: ImageVector, title: String, about: String, modifier: Modifier, onOpen: () -> Unit) = Surface(
    modifier.fillMaxWidth().pressable(onClick = onOpen), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow,
) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) {
            Icon(icon, null, Modifier.size(21.dp), MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Takes the place of the dock: everything that can be done with the chosen files, within reach of the thumb. */
@Composable
private fun ChoiceBar(vm: LibraryViewModel, album: String?) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val shown by vm.page(album).collectAsStateWithLifecycle()
    val files by vm.files.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val favourites by vm.favourites.collectAsStateWithLifecycle()
    var asking by remember { mutableStateOf(false) }
    // As they were chosen, which is how they are handed on.
    val chosen = remember(selected, files) { files.orEmpty().associateBy { it.uri }.let { all -> selected.mapNotNull { all[it] } } }
    val bytes = remember(chosen) { chosen.sumOf { it.size } }
    fun delete() = vm.delete(chosen.mapTo(mutableSetOf()) { it.uri })
    if (asking) ConfirmDelete(chosen.size, bytes, vm.forgiving, { asking = false }, ::delete)
    val some = chosen.isNotEmpty()
    val ink = Color.White.copy(alpha = if (some) 1f else 0.4f)
    Surface(
        Modifier.navigationBarsPadding().padding(start = 14.dp, end = 14.dp, bottom = 10.dp).widthIn(max = 520.dp), CircleShape,
        if (MaterialTheme.colorScheme.isDark) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.secondary, Color.White, shadowElevation = 10.dp,
    ) {
        Row(Modifier.padding(horizontal = 8.dp).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(vm::unselect) { Icon(Icons.Default.Close, stringResource(R.string.close)) }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                AnimatedCount(chosen.size, style = MaterialTheme.typography.titleMedium, color = Color.White, format = { resources.getString(R.string.chosen, it) })
                Text(context.size(bytes), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            IconButton({ vm.select(selected + shown?.uris.orEmpty()) }) { Icon(Icons.Default.SelectAll, stringResource(R.string.select_all)) }
            val liked = some && favourites.containsAll(chosen.map { it.uri.toString() })
            IconButton(vm::likeSelected, enabled = some) {
                Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, stringResource(if (liked) R.string.liked else R.string.like), tint = if (liked) Brand.heart else ink)
            }
            IconButton({
                if (chosen.size > MAX_SHARED) context.toast(resources.getString(R.string.share_limit, MAX_SHARED))
                else context.shareFiles(chosen.map { it.uri to it.mime })
            }, enabled = some) { Icon(Icons.Default.Share, stringResource(R.string.share), tint = ink) }
            IconButton({ if (vm.forgiving && chosen.size <= MANY) delete() else asking = true }, enabled = some) { Icon(Icons.Default.Delete, stringResource(R.string.delete), tint = ink) }
        }
    }
}

/** A picture in its own shape, within reason: a very long one would push everything else away. */
private val LibraryFile.shape: Float get() = if (width > 0 && height > 0) (width.toFloat() / height).coerceIn(0.5f, 1.8f) else 1f

/** [number] is the place among the chosen ones, 0 when it is not one of them. [small] cells are squares with nothing written on them. */
@Composable
private fun FileCell(file: LibraryFile, number: Int, choosing: Boolean, liked: Boolean, small: Boolean, modifier: Modifier, onPick: () -> Unit, onTap: () -> Unit) {
    val picked = number > 0
    val shrink = animateFloatAsState(if (picked) 0.9f else 1f, Motion.touch, label = "picked")
    val corner = RoundedCornerShape(if (small) 3.dp else ThumbCorner)
    val pick = stringResource(R.string.choose)
    Box(
        modifier
            .aspectRatio(if (small) 1f else file.shape)
            .sharedMedia(file.uri.toString())
            .graphicsLayer { scaleX = shrink.value; scaleY = shrink.value }
            .clip(corner)
            .then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, corner) else Modifier)
            .semantics {
                contentDescription = file.name
                if (choosing) selected = picked
                onLongClick(pick) { onPick(); true }
            }
            .pressable(onClick = onTap),
    ) {
        MediaThumb(file.uri, file.type, Modifier.fillMaxSize(), badged = !small)
        if (file.type == MediaType.AUDIO && !small) {
            Text(
                file.name, Modifier.align(Alignment.BottomStart).padding(8.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (liked && !small) Icon(
            Icons.Default.Favorite, stringResource(R.string.liked), Modifier.align(Alignment.TopStart).padding(5.dp).size(22.dp).background(Color.Black.copy(alpha = 0.45f), CircleShape).padding(4.dp),
            Brand.heart,
        )
        AnimatedContent(
            choosing to picked, Modifier.align(Alignment.TopEnd).padding(if (small) 3.dp else 6.dp), { Motion.iconIn togetherWith Motion.iconOut }, label = "tick",
        ) { (on, there) ->
            if (there) Text(
                "${number.coerceAtLeast(1)}", Modifier.widthIn(min = 24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp, vertical = 4.dp),
                MaterialTheme.colorScheme.onPrimary, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
            ) else if (on) Box(Modifier.size(22.dp).background(Color.Black.copy(alpha = 0.3f), CircleShape).border(2.dp, Color.White, CircleShape))
        }
    }
}
