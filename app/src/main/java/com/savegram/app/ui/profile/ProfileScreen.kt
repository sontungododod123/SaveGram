package com.savegram.app.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.unit.toIntRect
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.savegram.app.R
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.AnimatedCount
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.FittingText
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.Pick
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.duration
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.toast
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

    val pinned by vm.pinned.collectAsStateWithLifecycle()
    val pinsFull by vm.pinsFull.collectAsStateWithLifecycle()
    LaunchedEffect(pinsFull) {
        if (pinsFull) context.toast(resources.getString(R.string.pins_full, PinnedPage.MAX))
        vm.pinsFull.value = false
    }
    val field = Brand.field(vm.platform, MaterialTheme.colorScheme.isDark)
    val bar = TopAppBarDefaults.topAppBarColors(
        containerColor = field.base, scrolledContainerColor = field.base,
        titleContentColor = Color.White, navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
    )
    // The name is large in the header; the bar only takes over once that has scrolled away.
    val named by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 } }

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
                        colors = bar,
                    )
                } else {
                    TopAppBar(
                        title = {
                            AnimatedVisibility(named, enter = Motion.swapIn, exit = Motion.swapOut) {
                                Text("@${vm.username}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                            }
                        },
                        navigationIcon = { BackButton(go::back) },
                        actions = {
                            if (ui.visible.isNotEmpty() && !ui.scanning) {
                                TextButton(vm::planAll, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.download_all)) }
                            }
                        },
                        colors = bar,
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility(visible = ui.selecting && ui.selected.isNotEmpty(), enter = Motion.fabIn, exit = Motion.fabOut) {
                ExtendedFloatingActionButton(
                    onClick = { vm.planSelected() },
                    icon = { Icon(Icons.Default.Download, null) },
                    text = { Text(stringResource(R.string.download_selected, ui.selected.size), style = MaterialTheme.typography.titleMedium) },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        PullToRefreshBox(isRefreshing = false, onRefresh = vm::refresh, modifier = Modifier.padding(padding).fillMaxSize()) {
            PostGrid(ui, done, pinned, grid, vm, go)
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
private fun PostGrid(ui: ProfileUi, done: Set<String>, pinned: Boolean?, grid: LazyGridState, vm: ProfileViewModel, go: Navigator) {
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
            Header(ui.profile, vm.platform, vm.username, loading = ui.error == null, pinned, vm::togglePin, vm::downloadAvatar)
        }
        ui.error?.let { kind ->
            item("error", full) { ErrorView(kind, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut), retryAt = ui.retryAt, onRetry = vm::refresh, onLogin = { go.login(vm.platform) }) }
        }
        if (ui.profile != null && !ui.profile.isPrivate) {
            item("tabs", full) {
                PrimaryTabRow(vm.tabs.indexOf(ui.tab), containerColor = MaterialTheme.colorScheme.surface) {
                    vm.tabs.forEach { tab ->
                        val label = when {
                            tab == ProfileTab.POSTS && vm.platform == Platform.TIKTOK -> R.string.tab_videos
                            tab == ProfileTab.POSTS && vm.platform == Platform.FACEBOOK -> R.string.filter_photos
                            tab == ProfileTab.REELS && vm.platform == Platform.FACEBOOK -> R.string.tab_videos
                            else -> tab.label
                        }
                        Tab(
                            tab == ui.tab, { vm.show(tab) }, text = { FittingText(stringResource(label)) },
                            selectedContentColor = MaterialTheme.colorScheme.onSurface, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                                .border(2.5.dp, Brand.platformColor(vm.platform, MaterialTheme.colorScheme.isDark), CircleShape)
                                .padding(5.dp),
                        ) {
                            MediaThumb(highlight.coverUrl, MediaType.IMAGE, Modifier.fillMaxSize().clip(CircleShape))
                        }
                        Text(highlight.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                        if (highlight.count > 0) {
                            Text("${highlight.count}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                if (ui.tab == ProfileTab.POSTS && ui.fresh.isNotEmpty() && !selecting) {
                    item("fresh", full) { FreshBar(ui.fresh.size, vm::selectFresh, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
                }
                item("filters", full) { Filters(ui.filter, dated = vm.platform != Platform.FACEBOOK, vm::setFilter) }
                itemsIndexed(ui.visible, key = { _, it -> it.id }) { index, post ->
                    PostCell(
                        post, selecting, post.id in ui.selected, post.savedIn(done), post.id in ui.fresh,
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
            if (list.loading) items(if (list.posts.isEmpty()) 12 else 3, key = { "s$it" }) { Box(Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).aspectRatio(1f).skeleton(RectangleShape)) }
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

/** Everything that belongs to the page as a whole, on the colour of its platform. */
@Composable
private fun Header(
    profile: Profile?, platform: Platform, username: String, loading: Boolean, pinned: Boolean?, onPin: () -> Unit, onAvatar: () -> Unit,
) {
    val field = Brand.field(platform, MaterialTheme.colorScheme.isDark)
    val faint = Color.White.copy(alpha = 0.88f)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(field.base)
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Avatar(
                profile?.avatarUrl, username,
                Modifier.size(88.dp).clip(CircleShape).background(Color.White).padding(3.dp).then(if (profile == null) Modifier else Modifier.clip(CircleShape).clickable(onClick = onAvatar)),
                stringResource(R.string.download_avatar),
            )
            Column(Modifier.weight(1f)) {
                val name = profile?.fullName?.ifBlank { null }
                Text(
                    name ?: "@$username", color = Color.White, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(platformIcon(platform), null, Modifier.size(14.dp), tint = faint)
                    Text(if (name == null) platform.label else "@$username", color = faint, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // As high as it will be, so that nothing below moves when the page arrives.
        if (profile != null || loading) FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(profile?.posts, R.string.stat_posts)
            Stat(profile?.followers, R.string.stat_followers)
            Stat(profile?.following, R.string.stat_following)
        }
        if (!profile?.bio.isNullOrBlank()) {
            Text(profile.bio, color = faint, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
        }
        if (profile != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val on = pinned == true
            Pill(
                stringResource(if (on) R.string.pinned else R.string.pin), if (on) Icons.Default.Check else Icons.Default.PushPin,
                if (on) Color.White.copy(alpha = 0.2f) else Color.White, if (on) Color.White else field.base, enabled = pinned != null, onPin,
            )
            Pill(stringResource(R.string.download_avatar), Icons.Default.AccountCircle, Color.White.copy(alpha = 0.2f), Color.White, enabled = true, onAvatar)
        }
    }
}

@Composable
private fun Pill(text: String, icon: ImageVector, color: Color, onColor: Color, enabled: Boolean, onClick: () -> Unit) = Button(
    onClick, Modifier.heightIn(min = 44.dp), enabled, CircleShape,
    ButtonDefaults.buttonColors(color, onColor, color, onColor), contentPadding = PaddingValues(horizontal = 18.dp),
) {
    Icon(icon, null, Modifier.padding(end = 8.dp).size(18.dp))
    Text(text)
}

@Composable
private fun Stat(value: Long?, label: Int) = Column {
    val number = if (value == null || value < 0) "–" else NumberFormat.getInstance().format(value)
    Text(number, color = Color.White, style = MaterialTheme.typography.titleLarge)
    Text(stringResource(label), color = Color.White.copy(alpha = 0.88f), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun FreshBar(count: Int, onPick: () -> Unit, modifier: Modifier) = Surface(
    modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp), shape = CircleShape,
    color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
) {
    Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(pluralStringResource(R.plurals.new_posts, count, count), Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.labelLarge)
        TextButton(onPick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onTertiaryContainer)) {
            Text(stringResource(R.string.new_posts_pick), style = MaterialTheme.typography.titleSmall)
        }
    }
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
            Pick(filter.type == type, stringResource(label), icon) { onChange(filter.copy(type = type)) }
        }
        // Without dates this would hide everything.
        if (dated) Pick(filter.from != null, stringResource(R.string.filter_date), Icons.Default.DateRange) {
            if (filter.from != null) onChange(filter.copy(from = null, to = null)) else dates = true
        }
        Pick(filter.oldestFirst, stringResource(if (filter.oldestFirst) R.string.sort_oldest else R.string.sort_newest), Icons.Default.SwapVert) {
            onChange(filter.copy(oldestFirst = !filter.oldestFirst))
        }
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
private fun PostCell(post: MediaPost, selecting: Boolean, selected: Boolean, done: Boolean, fresh: Boolean, modifier: Modifier) {
    val first = post.items.first()
    val picked = animateFloatAsState(if (selected) 1f else 0f, Motion.touch, label = "picked")
    val shape = RoundedCornerShape(ThumbCorner)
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
        if (fresh) {
            Text(
                stringResource(R.string.new_badge),
                Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.tertiaryContainer)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                MaterialTheme.colorScheme.onTertiaryContainer, style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun ScanBar(found: Int, onStop: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier.padding(16.dp).fillMaxWidth(),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.inverseSurface,
        shadowElevation = 6.dp,
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CircularProgressIndicator(Modifier.padding(vertical = 10.dp).size(20.dp), color = MaterialTheme.colorScheme.inversePrimary, strokeWidth = 2.dp)
            Text(stringResource(R.string.scanning, found), Modifier.weight(1f), color = MaterialTheme.colorScheme.inverseOnSurface)
            TextButton(onStop) { Text(stringResource(R.string.stop), color = MaterialTheme.colorScheme.inversePrimary) }
        }
    }
}
