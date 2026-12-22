package com.savegram.app.ui.library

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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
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
import com.savegram.app.ui.common.ConfirmDelete
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.MAX_SHARED
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.Pick
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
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
    val context = LocalContext.current
    val resources = LocalResources.current
    var type by rememberSaveable { mutableStateOf<MediaType?>(null) }
    var order by rememberSaveable { mutableStateOf(Order.PAGE) }
    var query by rememberSaveable { mutableStateOf("") }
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
    BackHandler(selecting) { vm.unselect() }
    val shelves = remember(files, type, query, order) { shelves(files.orEmpty(), type, query, order) }
    val previews = remember(shelves) { shelves.flatMap { it.files }.map { Preview(it.uri.toString(), it.type, mime = it.mime) } }
    val entrance = rememberEntrance()

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        AnimatedVisibility(selecting, enter = Motion.revealIn, exit = Motion.revealOut) {
            SelectionBar(files.orEmpty().filter { it.uri in selected }, vm) { vm.select(shelves.flatMap { shelf -> shelf.files.map { it.uri } }) }
        }
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(104.dp), // three on a phone
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalItemSpacing = 4.dp,
        ) {
            item("head", span = StaggeredGridItemSpan.FullLine) {
                Head(files.orEmpty(), type, { type = it }, order, { order = it }, query) { query = it }
            }
            if (files != null && shelves.isEmpty()) {
                item("empty", span = StaggeredGridItemSpan.FullLine) {
                    // In line with the title, although the list itself has a margin.
                    val shift = Modifier.offset(x = (-12).dp)
                    if (files.isNullOrEmpty()) EmptyView(R.string.library_empty, shift, icon = Icons.Outlined.PhotoLibrary, subtitle = R.string.library_empty_hint)
                    else EmptyView(R.string.library_no_match, shift, icon = Icons.Outlined.SearchOff)
                }
            }
            var before = 0
            shelves.forEach { shelf ->
                val first = before
                before += shelf.files.size
                if (shelf.title.isNotEmpty()) {
                    item("t${shelf.title}", span = StaggeredGridItemSpan.FullLine) {
                        val whole = remember(shelf) { shelf.files.map { it.uri } }
                        ShelfTitle(shelf, selecting) { if (selected.containsAll(whole)) whole.forEach(vm::toggle) else vm.select(whole) }
                    }
                }
                itemsIndexed(shelf.files, key = { _, file -> file.uri.toString() }) { index, file ->
                    FileCell(
                        file, file.uri in selected, selecting,
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, first + index),
                        { go.viewer(previews, file.uri.toString()) },
                    ) { vm.toggle(file.uri) }
                }
            }
        }
    }
}

/** How much there is, of what kind, and in which order it is shown. */
@Composable
private fun Head(
    files: List<LibraryFile>, type: MediaType?, onType: (MediaType?) -> Unit, order: Order, onOrder: (Order) -> Unit, query: String, onQuery: (String) -> Unit,
) {
    val context = LocalContext.current
    val dark = MaterialTheme.colorScheme.isDark
    var searching by rememberSaveable { mutableStateOf(false) }
    val used = remember(files) { KINDS.associate { (kind) -> kind to files.filter { it.type == kind }.sumOf { it.size } } }
    Column(Modifier.padding(start = 8.dp, end = 0.dp, top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.tab_library), style = MaterialTheme.typography.headlineMedium)
                if (files.isNotEmpty()) {
                    Text(
                        "${context.size(used.values.sum())}, " + pluralStringResource(R.plurals.library_used, files.size, files.size),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (files.isNotEmpty() && !searching) {
                IconButton({ searching = true }) { Icon(Icons.Default.Search, stringResource(R.string.search)) }
            }
        }
        if (files.isEmpty()) return@Column
        AnimatedVisibility(searching, enter = Motion.revealIn, exit = Motion.revealOut) {
            SearchField(query, onQuery) { searching = false; onQuery("") }
        }
        UsedBar(used, type, dark)
        // The buttons are wider than what is seen of them; their coloured squares belong under the start of the bar.
        FlowRow(Modifier.offset(x = (-8).dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KINDS.filter { (kind) -> files.any { it.type == kind } }.forEach { (kind, label) ->
                KindButton(stringResource(label), context.size(used.getValue(kind)), Brand.typeColor(kind, dark), type == kind) { onType(if (type == kind) null else kind) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(Order.PAGE to R.string.order_page, Order.MONTH to R.string.order_month, Order.SIZE to R.string.order_size).forEach { (value, label) ->
                Pick(order == value, stringResource(label)) { onOrder(value) }
            }
        }
    }
}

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
private fun SearchField(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextField(
        query, onQuery, Modifier.fillMaxWidth().padding(end = 8.dp).focusRequester(focus), singleLine = true, shape = CircleShape,
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = { IconButton(onClose) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) } },
        placeholder = { Text(stringResource(R.string.search_library), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.secondaryContainer, unfocusedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
    )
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
private fun FileCell(file: LibraryFile, picked: Boolean, selecting: Boolean, modifier: Modifier, onOpen: () -> Unit, onPick: () -> Unit) {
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
        AnimatedContent(
            picked, Modifier.align(Alignment.TopEnd).padding(6.dp), { Motion.iconIn togetherWith Motion.iconOut }, label = "tick",
        ) { on ->
            if (on) Icon(Icons.Default.CheckCircle, null, Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface), MaterialTheme.colorScheme.primary)
        }
    }
}
