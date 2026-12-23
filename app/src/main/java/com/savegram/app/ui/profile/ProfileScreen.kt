package com.savegram.app.ui.profile

import android.icu.text.CompactDecimalFormat
import android.icu.util.ULocale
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material3.Badge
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
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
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
import com.savegram.app.domain.model.highlightUrl
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.AnimatedCount
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.ConfirmPlan
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.FittingText
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.NewsBar
import com.savegram.app.ui.common.Pick
import com.savegram.app.ui.common.Press
import com.savegram.app.ui.common.SearchField
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.date
import com.savegram.app.ui.common.duration
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberDownloadGate
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.rememberGridView
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.strokeToChoose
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
    // What was found so far would be lost without a word.
    BackHandler(ui.scanning) { vm.stopAndOffer() }
    BackHandler(ui.selecting) { vm.stopSelecting() }
    LaunchedEffect(Unit) {
        if (go.loggedIn != vm.platform) return@LaunchedEffect
        go.loggedIn = null
        vm.afterLogin()
    }

    // Asks for the next page while the last loaded rows come into view, but only once the person scrolls: older posts are
    // fetched with their account, and a short first page alone must not trigger that.
    val nearEnd by remember {
        derivedStateOf { grid.canScrollBackward && grid.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 9 } }
    }
    // A page with nothing that passes the filters changes nothing here. Going on by itself, the app would then ask for all that are left.
    LaunchedEffect(nearEnd, ui.visible.size, ui.tab) {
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

    var asking by rememberSaveable { mutableStateOf(false) }
    // The number is that of the posts, not of the reels.
    if (asking) AllSheet(ui.profile?.posts?.takeIf { ui.tab == ProfileTab.POSTS } ?: -1, ui.filter.on, { asking = false }) { asking = false; vm.planAll(it) }
    ui.plan?.let { ConfirmPlan(it, vm::dismissPlan, ui.list.error.takeIf { !ui.selecting }) { again -> gate { vm.confirmPlan(again) } } }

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
                            val some = if (ui.tab == ProfileTab.HIGHLIGHTS) ui.highlights.isNotEmpty() else ui.visible.isNotEmpty()
                            if (ui.tab != ProfileTab.HIGHLIGHTS && some && !ui.scanning) {
                                TextButton(vm::pick, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.choose)) }
                            }
                            if (some && !ui.scanning) {
                                // Nothing has to be decided where everything is here already.
                                TextButton({ if (ui.list.cursor == null) vm.planAll() else asking = true }, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
                                    Text(stringResource(R.string.download_all))
                                }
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
                    text = { Text(stringResource(R.string.download_selected, ui.files), style = MaterialTheme.typography.titleMedium) },
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        },
    ) { padding ->
        // Everything found and ticked would be gone.
        PullToRefreshBox(isRefreshing = false, onRefresh = vm::refresh, modifier = Modifier.padding(padding).fillMaxSize(), enabled = !ui.selecting && !ui.scanning) {
            PostGrid(ui, done, pinned, grid, vm, go)
            AnimatedVisibility(
                visible = ui.scanning,
                enter = Motion.barIn,
                exit = Motion.barOut,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                val words = if (ui.tab != ProfileTab.HIGHLIGHTS) stringResource(R.string.scanning, ui.list.posts.size)
                    else stringResource(R.string.scanning_highlights, (ui.opened.size + 1).coerceAtMost(ui.highlights.size), ui.highlights.size)
                ScanBar(words, vm::stopAndOffer)
            }
        }
    }
}

/** How much of a page is wanted, as every step down the page is a request with the person's account. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AllSheet(posts: Long, filtered: Boolean, onClose: () -> Unit, onPick: (limit: Int) -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.all_title), Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.headlineSmall)
            val whole = if (posts > 0) stringResource(R.string.all_page_count, NumberFormat.getInstance().format(posts)) else stringResource(R.string.all_page)
            // A choice that is larger than the page would be the same as the last one.
            (listOf(30, 100, 300).filter { posts <= 0 || it < posts }.map { it to pluralStringResource(R.plurals.all_latest, it, it) } + (Int.MAX_VALUE to whole)).forEach { (limit, text) ->
                Surface({ onPick(limit) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Icon(Icons.Default.Download, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (filtered) Text(stringResource(R.string.all_filtered), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.all_hint), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PostGrid(ui: ProfileUi, done: Set<String>, pinned: Boolean?, grid: LazyGridState, vm: ProfileViewModel, go: Navigator) {
    val stories by vm.newStories.collectAsStateWithLifecycle()
    val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    // Not [ui] itself: whatever a cell's tap refers to makes the cell compose again when it changes.
    val selecting = ui.selecting
    val press = remember { Press() }
    val entrance = rememberEntrance()
    val keys = remember(ui.visible, ui.tab) { if (ui.tab == ProfileTab.HIGHLIGHTS) emptyList() else ui.visible.map { it.id } }
    LazyVerticalGrid(
        GridCells.Adaptive(112.dp), // three on a phone
        Modifier.fillMaxSize().strokeToChoose(rememberGridView(grid), keys, ui.selected, press) { ids -> vm.select(ids.mapTo(LinkedHashSet()) { it as String }) },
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
        // Something is on its way, also while it is found out whether a private account lets this person in.
        if (ui.error == null && ui.profile?.isPrivate != false) items(12, key = { "s$it" }) { Box(Modifier.aspectRatio(1f).skeleton(RectangleShape)) }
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
                        val waiting = if (tab == ProfileTab.STORY) stories else 0
                        Tab(
                            tab == ui.tab, { vm.show(tab) },
                            text = {
                                if (waiting == 0) FittingText(stringResource(label))
                                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Box(Modifier.weight(1f, fill = false)) { FittingText(stringResource(label)) }
                                    Badge(containerColor = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) { Text("$waiting") }
                                }
                            },
                            selectedContentColor = MaterialTheme.colorScheme.onSurface, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (ui.tab == ProfileTab.HIGHLIGHTS) {
                itemsIndexed(ui.highlights, key = { _, it -> "h" + it.id }) { index, highlight ->
                    Column(
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index).pressable {
                            go.result(vm.platform.highlightUrl(highlight.id))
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
                // Stays while posts are chosen: without it the list would jump under the finger.
                if (ui.tab == ProfileTab.POSTS && ui.fresh.isNotEmpty()) {
                    item("fresh", full) {
                        NewsBar(
                            pluralStringResource(R.plurals.new_posts, ui.fresh.size, ui.fresh.size), stringResource(R.string.new_posts_pick), vm::selectFresh,
                            Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).padding(start = 12.dp, end = 12.dp, top = 12.dp),
                        )
                    }
                }
                // Facebook lists its posts without dates and captions, and all stories are from today and have none.
                item("filters", full) {
                    Filters(
                        ui.filter, detailed = vm.platform != Platform.FACEBOOK && ui.tab != ProfileTab.STORY, ui.list.posts.size,
                        ranked = remember(ui.list.posts) { ui.list.posts.any { it.popularity > 0 } }, { done }, vm::setFilter,
                    )
                }
                itemsIndexed(ui.visible, key = { _, it -> it.id }) { index, post ->
                    PostCell(
                        post, selecting, post.id in ui.selected, post.savedIn(done), post.id in ui.fresh || post.id in ui.freshStories, ui.filter.popular,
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

/** Everything that belongs to the page as a whole, on the colour of its platform. */
@Composable
private fun Header(
    profile: Profile?, platform: Platform, username: String, loading: Boolean, pinned: Boolean?, onPin: () -> Unit, onAvatar: () -> Unit,
) {
    val field = Brand.field(platform, MaterialTheme.colorScheme.isDark)
    val faint = Color.White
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
                if (on) field.quiet else Color.White, if (on) Color.White else field.base, enabled = pinned != null, onPin,
            )
            Pill(stringResource(R.string.download_avatar), Icons.Default.AccountCircle, field.quiet, Color.White, enabled = true, onAvatar)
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
    Text(stringResource(label), color = Color.White, style = MaterialTheme.typography.bodySmall)
}

/**
 * Without [detailed] posts there is nothing to search and no date, and only for [ranked] ones is known which most people like. [loaded] is how many posts
 * there are so far, [saved] the keys of the files that are on the phone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Filters(filter: Filter, detailed: Boolean, loaded: Int, ranked: Boolean, saved: () -> Set<String>, onChange: (Filter) -> Unit) {
    var dates by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(filter.text.isNotEmpty()) }
    // Kept here, as in the history. It also has to notice when the filters are reset elsewhere.
    var text by rememberSaveable { mutableStateOf(filter.text) }
    LaunchedEffect(filter.text) { if (filter.text.isEmpty() && text.isNotEmpty()) { text = ""; searching = false } }
    fun search(words: String) {
        text = words
        onChange(filter.copy(text = words))
    }
    Column {
        AnimatedVisibility(searching && detailed, enter = Motion.revealIn, exit = Motion.revealOut) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SearchField(text, ::search, stringResource(R.string.search_posts)) { searching = false; search("") }
                Text(
                    pluralStringResource(R.plurals.search_posts_in, loaded, loaded), Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (detailed) Pick(searching, stringResource(R.string.search), Icons.Default.Search) { if (searching) search(""); searching = !searching }
            listOf(
                Triple(null, R.string.filter_all, null),
                Triple(MediaType.IMAGE, R.string.filter_photos, Icons.Default.Image),
                Triple(MediaType.VIDEO, R.string.filter_videos, Icons.Default.Videocam),
            ).forEach { (type, label, icon) ->
                Pick(filter.type == type, stringResource(label), icon) { onChange(filter.copy(type = type)) }
            }
            // Without dates this would hide everything.
            if (detailed) Pick(filter.from != null, stringResource(R.string.filter_date), Icons.Default.DateRange) {
                if (filter.from != null) onChange(filter.copy(from = null, to = null)) else dates = true
            }
            Pick(filter.saved != null, stringResource(R.string.filter_unsaved), Icons.Default.NewReleases) { onChange(filter.copy(saved = if (filter.saved == null) saved() else null)) }
            if (ranked) Pick(filter.popular, stringResource(R.string.sort_popular), Icons.Default.LocalFireDepartment) { onChange(filter.copy(popular = !filter.popular)) }
            Pick(filter.oldestFirst && !filter.popular, stringResource(if (filter.oldestFirst) R.string.sort_oldest else R.string.sort_newest), Icons.Default.SwapVert) {
                onChange(filter.copy(oldestFirst = !filter.oldestFirst, popular = false))
            }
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
private fun PostCell(post: MediaPost, selecting: Boolean, selected: Boolean, done: Boolean, fresh: Boolean, ranked: Boolean, modifier: Modifier) {
    val first = post.items.first()
    val kind = stringResource(if (first.type == MediaType.VIDEO) R.string.filter_videos else R.string.filter_photos)
    val name = remember(post) { listOfNotNull(kind, post.caption.take(80).ifBlank { null }, date(post.takenAt)).joinToString(", ") }
    val picked = animateFloatAsState(if (selected) 1f else 0f, Motion.touch, label = "picked")
    val shape = RoundedCornerShape(ThumbCorner)
    Box(modifier.aspectRatio(1f).semantics { contentDescription = name; if (selecting) this.selected = selected }) {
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
        if (ranked && post.popularity > 0 && !fresh) Text(
            remember(post) { short(post.popularity) }, Modifier.align(Alignment.BottomStart).padding(5.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.7f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            Color.White, style = MaterialTheme.typography.labelMedium,
        )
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

/** "1,2 Tr" or "1.2M". */
private fun short(count: Long): String =
    CompactDecimalFormat.getInstance(ULocale.getDefault(), CompactDecimalFormat.CompactStyle.SHORT).apply { maximumFractionDigits = 1 }.format(count)

@Composable
private fun ScanBar(words: String, onStop: () -> Unit, modifier: Modifier = Modifier) {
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
            Text(words, Modifier.weight(1f), color = MaterialTheme.colorScheme.inverseOnSurface)
            TextButton(onStop) { Text(stringResource(R.string.stop), color = MaterialTheme.colorScheme.inversePrimary) }
        }
    }
}
