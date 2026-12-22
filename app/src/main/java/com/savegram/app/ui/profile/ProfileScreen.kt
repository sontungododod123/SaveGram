package com.savegram.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toIntRect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.savegram.app.R
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.AnimatedCount
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.FittingText
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.PlatformPill
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.duration
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.toastQueued
import com.savegram.app.ui.result.DoneBadge
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import java.text.NumberFormat

private val ProfileTab.label: Int
    get() = when (this) {
        ProfileTab.POSTS -> R.string.tab_posts
        ProfileTab.REELS -> R.string.tab_reels
        ProfileTab.STORY -> R.string.tab_story
        ProfileTab.HIGHLIGHTS -> R.string.tab_highlights
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(go: Navigator, vm: ProfileViewModel = hiltViewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val done by vm.downloaded.collectAsStateWithLifecycle()
    val queued by vm.queued.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val gate = rememberDownloadGate()
    val grid = rememberLazyGridState()

    LaunchedEffect(queued) {
        queued?.let { context.toastQueued(it) }
        vm.queued.value = null
    }
    BackHandler(ui.selecting) { vm.stopSelecting() }

    // Asks for the next page while the last loaded rows come into view, but only once the person scrolls: older posts are
    // fetched with their account, and a short first page alone must not trigger that.
    val nearEnd by remember {
        derivedStateOf { grid.canScrollBackward && grid.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 9 } }
    }
    LaunchedEffect(nearEnd, ui.list.loading, ui.tab) {
        if (nearEnd && ui.list.cursor != null && !ui.list.loading && ui.list.error == null && !ui.scanning) vm.loadMore()
    }

    Scaffold(
        topBar = {
            AnimatedContent(
                targetState = ui.selecting,
                transitionSpec = { Motion.swapIn togetherWith Motion.swapOut },
                label = "profileTopBar",
            ) { selecting ->
                if (selecting) {
                    TopAppBar(
                        title = {
                            AnimatedCount(
                                ui.selected.size,
                                style = MaterialTheme.typography.titleLarge,
                                format = { count -> resources.getString(R.string.selected_count, count) },
                            )
                        },
                        navigationIcon = { IconButton(vm::stopSelecting) { Icon(Icons.Default.Close, stringResource(R.string.close)) } },
                        actions = {
                            IconButton(vm::selectAll) { Icon(Icons.Default.SelectAll, stringResource(R.string.select_all)) }
                            IconButton(vm::invert) { Icon(Icons.Default.FlipToBack, stringResource(R.string.invert)) }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        ),
                    )
                } else {
                    TopAppBar(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("@${vm.username}", Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                // With very large text there is only room for one of the two.
                                if (LocalDensity.current.fontScale < 1.5f) PlatformPill(vm.platform)
                            }
                        },
                        navigationIcon = { BackButton(go::back) },
                        actions = {
                            if (ui.visible.isNotEmpty() && !ui.scanning) {
                                TextButton(vm::planAll) { Text(stringResource(R.string.download_all)) }
                            }
                        },
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility(visible = ui.selecting && ui.selected.isNotEmpty(), enter = Motion.fabIn, exit = Motion.fabOut) {
                ExtendedFloatingActionButton(
                    onClick = { vm.planSelected() },
                    icon = { Icon(Icons.Default.Download, null) },
                    text = { Text(stringResource(R.string.download_selected, ui.selected.size)) },
                    shape = RoundedCornerShape(18.dp),
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = false, onRefresh = vm::refresh, modifier = Modifier.padding(padding).fillMaxSize()) {
            PostGrid(ui, done, grid, vm, go)
            AnimatedVisibility(
                visible = ui.scanning,
                enter = Motion.barIn,
                exit = Motion.barOut,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                ScanBar(ui.list.posts.size, vm::stopAndOffer)
            }
        }
    }

    ui.plan?.let { plan ->
        val count = plan.files
        AlertDialog(
            onDismissRequest = vm::dismissPlan,
            title = { Text(stringResource(R.string.confirm_title)) },
            text = {
                Text(
                    if (count == 0) stringResource(R.string.confirm_nothing)
                    else pluralStringResource(R.plurals.confirm_text, count, count, context.size(plan.bytes)),
                )
            },
            confirmButton = {
                if (count > 0) TextButton({ gate(vm::confirmPlan) }) { Text(stringResource(R.string.download)) }
                else TextButton(vm::dismissPlan) { Text(stringResource(R.string.close)) }
            },
            dismissButton = { if (count > 0) TextButton(vm::dismissPlan) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PostGrid(ui: ProfileUi, done: Set<String>, grid: LazyGridState, vm: ProfileViewModel, go: Navigator) {
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    // Not [ui] itself: whatever a cell's tap refers to makes the cell compose again when it changes.
    val selecting = ui.selecting
    val press = remember { Press() }
    val entrance = rememberEntrance()
    LazyVerticalGrid(
        GridCells.Adaptive(112.dp), // three on a phone
        Modifier.fillMaxSize().dragToSelect(grid, ui, vm, press),
        grid,
        contentPadding = PaddingValues(bottom = 84.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        item("header", full) {
            AnimatedContent(
                ui.profile, transitionSpec = { Motion.swapIn togetherWith Motion.swapOut }, contentKey = { it != null }, label = "header",
            ) { profile ->
                if (profile != null) Header(profile, vm::downloadAvatar) else if (ui.error == null) HeaderSkeleton()
            }
        }
        ui.error?.let { kind ->
            item("error", full) { ErrorView(kind, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut), retryAt = ui.retryAt, onRetry = vm::refresh, onLogin = { go.login(vm.platform) }) }
        }
        if (ui.profile != null && !ui.profile.isPrivate) {
            item("tabs", full) {
                PrimaryTabRow(vm.tabs.indexOf(ui.tab)) {
                    vm.tabs.forEach { tab ->
                        val label = when {
                            tab == ProfileTab.POSTS && vm.platform == Platform.TIKTOK -> R.string.tab_videos
                            tab == ProfileTab.POSTS && vm.platform == Platform.FACEBOOK -> R.string.filter_photos
                            tab == ProfileTab.REELS && vm.platform == Platform.FACEBOOK -> R.string.tab_videos
                            else -> tab.label
                        }
                        Tab(tab == ui.tab, { vm.show(tab) }, text = { FittingText(stringResource(label)) })
                    }
                }
            }
            if (ui.tab == ProfileTab.HIGHLIGHTS) {
                itemsIndexed(ui.highlights, key = { _, it -> "h" + it.id }) { index, highlight ->
                    Column(
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index).pressable {
                            val site = if (vm.platform == Platform.FACEBOOK) "https://www.facebook.com/stories" else "https://www.instagram.com/stories/highlights"
                            go.result("$site/${highlight.id}/")
                        }.padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .border(2.dp, Brand.gradient, CircleShape)
                                .padding(4.dp),
                        ) {
                            MediaThumb(highlight.coverUrl, MediaType.IMAGE, Modifier.fillMaxSize().clip(CircleShape))
                        }
                        Text(highlight.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        if (highlight.count > 0) {
                            Text("${highlight.count}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                item("filters", full) { Filters(ui.filter, dated = vm.platform != Platform.FACEBOOK, vm::setFilter) }
                itemsIndexed(ui.visible, key = { _, it -> it.id }) { index, post ->
                    PostCell(
                        post, selecting, post.id in ui.selected, post.savedIn(done),
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index).pressable {
                            when {
                                press.long -> Unit
                                selecting -> vm.toggle(post.id)
                                else -> go.result(post.sourceUrl)
                            }
                        },
                    )
                }
            }
            val list = ui.list
            list.error?.let { kind ->
                item("listError", full) { ErrorView(kind, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut), retryAt = list.retryAt, onRetry = vm::loadMore, onLogin = { go.login(vm.platform) }) }
            }
            // For lists too short to scroll.
            if (list.cursor != null && !list.loading && list.error == null && !ui.scanning) {
                item("more", full) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        FilledTonalButton(vm::loadMore, shape = CircleShape) { Text(stringResource(R.string.load_more)) }
                    }
                }
            }
            if (list.loading) items(if (list.posts.isEmpty()) 12 else 3, key = { "s$it" }) { Box(Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).aspectRatio(1f).skeleton(RoundedCornerShape(6.dp))) }
            val empty = if (ui.tab == ProfileTab.HIGHLIGHTS) ui.highlights.isEmpty() else ui.visible.isEmpty()
            if (list.complete && empty) item("empty", full) { EmptyView(R.string.nothing_here, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut), icon = Icons.Outlined.Collections) }
        }
    }
}

/** Set while a long press is held: the cell below still sees the finger lift as a tap and must not undo the selection. */
private class Press(var long: Boolean = false)

/** Long press starts selecting; dragging on from there selects everything between the first and the current cell. */
@Composable
private fun Modifier.dragToSelect(grid: LazyGridState, ui: ProfileUi, vm: ProfileViewModel, press: Press): Modifier {
    val current by rememberUpdatedState(ui)
    val haptics = LocalHapticFeedback.current
    return pointerInput(grid) {
        var first: Int? = null
        var before = emptySet<String>()
        fun indexAt(at: Offset): Int? {
            val key = grid.layoutInfo.visibleItemsInfo.find { it.size.toIntRect().contains(at.round() - it.offset) }?.key ?: return null
            return current.visible.indexOfFirst { it.id == key }.takeIf { it >= 0 }
        }
        detectDragGesturesAfterLongPress(
            onDragStart = { at ->
                if (current.tab != ProfileTab.HIGHLIGHTS) {
                    first = indexAt(at)
                    before = current.selected
                    first?.let {
                        press.long = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.startSelecting(current.visible[it].id)
                    }
                }
            },
            onDragEnd = { first = null; press.long = false },
            onDragCancel = { first = null; press.long = false },
            onDrag = { change, _ ->
                val start = first
                val end = indexAt(change.position)
                if (start != null && end != null) {
                    change.consume()
                    vm.select(before + current.visible.subList(minOf(start, end), maxOf(start, end) + 1).map { it.id })
                }
            },
        )
    }
}

@Composable
private fun Header(profile: Profile, onAvatar: () -> Unit) {
    val dark = MaterialTheme.colorScheme.isDark
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier
                    .size(88.dp)
                    .border(2.5.dp, Brand.gradient, CircleShape)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onAvatar),
            ) {
                AsyncImage(
                    profile.avatarUrl,
                    stringResource(R.string.download_avatar),
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentScale = ContentScale.Crop,
                )
            }
            Surface(
                Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp),
                color = if (dark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            ) {
                FlowRow(
                    Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly, verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Stat(profile.posts, R.string.stat_posts)
                    Stat(profile.followers, R.string.stat_followers)
                    Stat(profile.following, R.string.stat_following)
                }
            }
        }
        if (profile.fullName.isNotBlank()) Text(profile.fullName, style = MaterialTheme.typography.titleMedium)
        if (profile.bio.isNotBlank()) {
            Text(profile.bio, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 5, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalButton(onAvatar, shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Default.Download, null, Modifier.size(18.dp))
            Text(stringResource(R.string.download_avatar), Modifier.padding(start = 6.dp))
        }
    }
}

@Composable
private fun Stat(value: Long, label: Int) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Text(if (value < 0) "–" else NumberFormat.getInstance().format(value), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Same places and sizes as [Header], so that nothing moves when the profile arrives. */
@Composable
private fun HeaderSkeleton() = Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(88.dp).skeleton(CircleShape))
        Box(Modifier.weight(1f).height(56.dp).skeleton(RoundedCornerShape(18.dp)))
    }
    Box(Modifier.fillMaxWidth(0.45f).height(22.dp).skeleton(RoundedCornerShape(8.dp)))
    Box(Modifier.fillMaxWidth(0.5f).height(48.dp).padding(vertical = 4.dp).skeleton(RoundedCornerShape(14.dp)))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Filters(filter: Filter, dated: Boolean, onChange: (Filter) -> Unit) {
    var dates by remember { mutableStateOf(false) }
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(
            Triple(null, R.string.filter_all, null),
            Triple(MediaType.IMAGE, R.string.filter_photos, Icons.Default.Image),
            Triple(MediaType.VIDEO, R.string.filter_videos, Icons.Default.Videocam),
        ).forEach { (type, label, icon) ->
            FilterChip(
                selected = filter.type == type,
                onClick = { onChange(filter.copy(type = type)) },
                label = { Text(stringResource(label)) },
                leadingIcon = icon?.let { { Icon(it, null, Modifier.size(16.dp)) } },
                shape = CircleShape,
            )
        }
        // Without dates this would hide everything.
        if (dated) FilterChip(
            filter.from != null, { if (filter.from != null) onChange(filter.copy(from = null, to = null)) else dates = true },
            { Text(stringResource(R.string.filter_date)) },
            leadingIcon = { Icon(Icons.Default.DateRange, null, Modifier.size(16.dp)) },
            shape = CircleShape,
        )
        FilterChip(
            filter.oldestFirst, { onChange(filter.copy(oldestFirst = !filter.oldestFirst)) },
            { Text(stringResource(if (filter.oldestFirst) R.string.sort_oldest else R.string.sort_newest)) },
            leadingIcon = { Icon(Icons.Default.SwapVert, null, Modifier.size(16.dp)) },
            shape = CircleShape,
        )
    }
    if (dates) {
        val state = rememberDateRangePickerState()
        DatePickerDialog(
            onDismissRequest = { dates = false },
            confirmButton = {
                TextButton(
                    {
                        dates = false
                        val from = state.selectedStartDateMillis!!
                        // The picker returns midnight UTC; shift it to the user's day and include the whole last one.
                        val offset = java.util.TimeZone.getDefault().getOffset(from)
                        val to = (state.selectedEndDateMillis ?: from) + DAY_MS - 1
                        onChange(filter.copy(from = (from - offset) / 1000, to = (to - offset) / 1000))
                    },
                    enabled = state.selectedStartDateMillis != null,
                ) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton({ dates = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DateRangePicker(state, Modifier.weight(1f)) }
    }
}

private const val DAY_MS = 86_400_000L

@Composable
private fun PostCell(post: MediaPost, selecting: Boolean, selected: Boolean, done: Boolean, modifier: Modifier) {
    val first = post.items.first()
    val picked = animateFloatAsState(if (selected) 1f else 0f, Motion.touch, label = "picked")
    val shape = RoundedCornerShape(14.dp)
    Box(modifier.aspectRatio(1f)) {
        val shrink = Modifier
            .graphicsLayer {
                scaleX = 1f - 0.12f * picked.value
                scaleY = scaleX
                clip = selected
                this.shape = shape
            }
            .then(if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
        MediaThumb(post.thumbnailUrl, first.type, shrink.fillMaxSize(), duration(first.durationSec), many = post.fileCount > 1)
        if (selected) Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)))
        if (selecting) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (selected) MaterialTheme.colorScheme.surface else Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (selected) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                    null,
                    Modifier.size(20.dp),
                    tint = if (selected) MaterialTheme.colorScheme.primary else Color.White,
                )
            }
        }
        if (done) DoneBadge(Modifier.align(Alignment.TopStart))
    }
}

@Composable
private fun ScanBar(found: Int, onStop: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier.padding(16.dp).fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(Modifier.padding(vertical = 10.dp).size(20.dp), color = MaterialTheme.colorScheme.inversePrimary, strokeWidth = 2.dp)
            Text(stringResource(R.string.scanning, found), Modifier.weight(1f), color = MaterialTheme.colorScheme.inverseOnSurface)
            TextButton(onStop) { Text(stringResource(R.string.stop), color = MaterialTheme.colorScheme.inversePrimary) }
        }
    }
}
