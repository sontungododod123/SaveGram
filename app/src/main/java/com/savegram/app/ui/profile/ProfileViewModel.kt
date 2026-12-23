package com.savegram.app.ui.profile

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.savegram.app.domain.Plan
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.LOGIN_HELPS
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.model.highlightUrl
import com.savegram.app.domain.model.tabs
import com.savegram.app.domain.plain
import com.savegram.app.domain.plan
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.start
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class Listing(
    val posts: List<MediaPost> = emptyList(),
    val cursor: String? = null,
    val started: Boolean = false,
    val loading: Boolean = false,
    val error: ErrorKind? = null,
    val retryAt: Long = 0,
) {
    val complete get() = started && !loading && error == null && cursor == null
}

data class Filter(
    val type: MediaType? = null,
    /** Epoch seconds, inclusive. */
    val from: Long? = null,
    val to: Long? = null,
    val oldestFirst: Boolean = false,
    /** Has to be in the caption; accents and capitals make no difference. */
    val text: String = "",
    /** The posts most people watched or liked come first. */
    val popular: Boolean = false,
    /** Hides the posts whose files are among these. Those that are saved from now on stay where they are. */
    val saved: Set<String>? = null,
) {
    /** Whether it hides anything. */
    val on: Boolean get() = type != null || from != null || to != null || text.isNotEmpty() || saved != null

    fun apply(posts: List<MediaPost>): List<MediaPost> {
        val words = text.trim().plain()
        return posts
            .filter { post -> type == null || post.items.any { it.type == type || it.index < 0 } }
            .filter { (from == null || it.takenAt >= from) && (to == null || it.takenAt <= to) }
            .filter { words.isEmpty() || words in it.plainCaption }
            .filter { saved == null || !it.savedIn(saved) }
            // Lists come newest first. Facebook leaves the dates out, and then turning the list round is what helps.
            .let { list ->
                if (popular) list.sortedByDescending { it.popularity }
                else if (oldestFirst) list.asReversed().sortedBy { it.takenAt } else list.sortedByDescending { it.takenAt }
            }
    }
}

data class ProfileUi(
    val profile: Profile? = null,
    val error: ErrorKind? = null,
    val retryAt: Long = 0,
    val tab: ProfileTab = ProfileTab.POSTS,
    val lists: Map<ProfileTab, Listing> = emptyMap(),
    val highlights: List<Highlight> = emptyList(),
    /** What is in the highlights that were opened to download all of them, by their ids. */
    val opened: Map<String, List<MediaPost>> = emptyMap(),
    val filter: Filter = Filter(),
    val selecting: Boolean = false,
    val selected: Set<String> = emptySet(),
    /** Loading every remaining page before a "download all". */
    val scanning: Boolean = false,
    val plan: Plan? = null,
    /** The posts of [list] that pass [filter]. */
    val visible: List<MediaPost> = emptyList(),
    /** Ids of the posts that were not there when this pinned page was opened the last time. */
    val fresh: Set<String> = emptySet(),
    /** The same for its stories. */
    val freshStories: Set<String> = emptySet(),
) {
    val list: Listing get() = lists[tab] ?: Listing()

    /** Lists go from new to old, so further down there is nothing left that the filter lets through. A few posts, as old ones can be stuck to the top. */
    val pastTheDates: Boolean get() = filter.from != null && list.posts.size > 12 && list.posts.takeLast(6).all { it.takenAt in 1 until filter.from }

    /** The newest [limit] posts, whichever way round they are shown. Of the most popular ones, those. */
    fun latest(limit: Int): List<MediaPost> = (if (filter.oldestFirst && !filter.popular) visible.asReversed() else visible).take(limit)

    /** How many files the ticked posts have. */
    val files: Int get() = list.posts.sumOf { if (it.id in selected) it.fileCount else 0 }
}

@HiltViewModel
class ProfileViewModel @Inject constructor(
    state: SavedStateHandle,
    private val media: MediaRepository,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
    private val pages: PageRepository,
) : ViewModel() {
    val platform = Platform.valueOf(state.get<String>("platform")!!)
    val username: String = state.get<String>("username")!!
    val tabs = platform.tabs

    private val _ui = MutableStateFlow(ProfileUi())
    val ui: StateFlow<ProfileUi> = _ui
    val downloaded = downloads.downloadedKeys.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Null until it is known. */
    val pinned = pages.pages.map { list -> list.any { it.isOf(platform, username) } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** How many stories of a pinned page nobody has looked at yet. */
    val newStories = pages.pages.map { list -> list.find { it.isOf(platform, username) }?.freshStories ?: 0 }.stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    /** Number of files just queued; the screen shows it and sets it back to null. */
    val queued = MutableStateFlow<Int?>(null)

    /** Set when there is no room for another pinned page; the screen says so and sets it back. */
    val pinsFull = MutableStateFlow(false)
    private var scan: Job? = null

    /** Everything loaded since the last refresh; answers from before that would end up in the wrong place. */
    private var round: Job = SupervisorJob()

    init {
        refresh()
    }

    fun refresh() {
        round.cancel()
        round = SupervisorJob(viewModelScope.coroutineContext[Job])
        _ui.update { ProfileUi(tab = it.tab, filter = it.filter, fresh = it.fresh, freshStories = it.freshStories) }
        val mine = round
        viewModelScope.launch(round) {
            try {
                val profile = media.profile(platform, username) { glimpse -> if (mine === round) _ui.update { it.copy(profile = glimpse) } }
                _ui.update { it.copy(profile = profile, error = if (profile.isPrivate) ErrorKind.PRIVATE else null) }
                if (!profile.isPrivate) loadMore()
            } catch (e: AppException) {
                _ui.update { it.copy(error = e.kind, retryAt = e.retryAt) }
            }
        }
    }

    fun show(tab: ProfileTab) {
        stopScan()
        relist { it.copy(tab = tab, selecting = false, selected = emptySet()) }
        if (!_ui.value.list.started) loadMore()
    }

    fun loadMore() {
        viewModelScope.launch(round) { loadPage(_ui.value.tab) }
    }

    /** What was refused is asked for again. */
    fun afterLogin() {
        val ui = _ui.value
        if (ui.error in LOGIN_HELPS) refresh() else if (ui.list.error in LOGIN_HELPS) loadMore()
    }

    /** Loads one more page of [tab]; false when there was nothing to load or it failed. */
    private suspend fun loadPage(tab: ProfileTab): Boolean {
        val ui = _ui.value
        val profile = ui.profile?.takeIf { !it.isPrivate } ?: return false
        val list = ui.lists[tab] ?: Listing()
        if (list.loading || (list.started && list.error == null && list.cursor == null)) return false
        val mine = round
        change(tab) { it.copy(loading = true, error = null, started = true) }
        return try {
            if (tab == ProfileTab.HIGHLIGHTS) {
                val highlights = media.highlights(profile)
                _ui.update { it.copy(highlights = highlights) }
                change(tab) { it.copy(loading = false) }
            } else {
                val page = media.page(profile, tab, list.cursor)
                if (tab == ProfileTab.POSTS && list.cursor == null) {
                    val fresh = pages.visit(username, profile, page.posts)
                    _ui.update { it.copy(fresh = it.fresh + fresh) }
                }
                if (tab == ProfileTab.STORY) {
                    val fresh = pages.visitStories(platform, username, page.posts)
                    _ui.update { it.copy(freshStories = it.freshStories + fresh) }
                }
                change(tab) { old ->
                    old.copy(posts = (old.posts + page.posts).distinctBy { it.id }, cursor = page.nextCursor, loading = false)
                }
            }
            true
        } catch (e: CancellationException) {
            if (mine === round) change(tab) { it.copy(loading = false) } // a stopped scan can go on later
            throw e
        } catch (e: AppException) {
            change(tab) { it.copy(loading = false, error = e.kind, retryAt = e.retryAt) }
            false
        }
    }

    private fun change(tab: ProfileTab, edit: (Listing) -> Listing) =
        relist { it.copy(lists = it.lists + (tab to edit(it.lists[tab] ?: Listing()))) }

    /** For changes of what is shown. Sorting thousands of posts takes a while, so a mere tick on one of them must not lead to it. */
    private fun relist(edit: (ProfileUi) -> ProfileUi) = _ui.update { old ->
        edit(old).run {
            // Stories have no caption and are all from today. What was chosen for the posts would hide them, and nothing there would tell why.
            val here = if (tab == ProfileTab.STORY) Filter(filter.type, oldestFirst = filter.oldestFirst, saved = filter.saved) else filter
            copy(visible = here.apply(list.posts))
        }
    }

    fun setFilter(filter: Filter) = relist { it.copy(filter = filter) }

    fun togglePin() {
        val profile = _ui.value.profile ?: return
        viewModelScope.launch {
            if (pinned.value == true) pages.unpin(platform, username)
            else pinsFull.value = !pages.pin(username, profile, _ui.value.lists[ProfileTab.POSTS]?.takeIf { it.started && it.posts.isNotEmpty() }?.posts)
        }
    }

    /** Ticks the new posts, whatever tab or filter hides them at the moment. */
    fun selectFresh() {
        if (_ui.value.tab != ProfileTab.POSTS) show(ProfileTab.POSTS)
        relist { it.copy(filter = Filter(oldestFirst = it.filter.oldestFirst)) }
        _ui.update { ui -> ui.copy(selecting = true, selected = ui.visible.map { it.id }.filterTo(mutableSetOf()) { it in ui.fresh }) }
    }

    /** From now on a tap ticks a post. */
    fun pick() = _ui.update { it.copy(selecting = true) }

    fun toggle(id: String) = _ui.update {
        val selected = if (id in it.selected) it.selected - id else it.selected + id
        it.copy(selected = selected, selecting = selected.isNotEmpty())
    }

    fun select(ids: Set<String>) = _ui.update { it.copy(selecting = true, selected = ids) }
    fun selectAll() = _ui.update { ui -> ui.copy(selecting = true, selected = ui.visible.mapTo(mutableSetOf()) { it.id }) }
    fun invert() = _ui.update { ui -> ui.copy(selected = ui.visible.map { it.id }.filterNotTo(mutableSetOf()) { it in ui.selected }) }
    fun stopSelecting() = _ui.update { it.copy(selecting = false, selected = emptySet()) }

    /** Also those that a filter hides by now. Only while it hides none of them, just the files it lets through are meant. */
    fun planSelected() = _ui.value.run { plan(list.posts.filter { it.id in selected }, filter.type.takeIf { visible.count { it.id in selected } == selected.size }) }

    /** Walks down the page at the polite pace of the repository until there are [limit] posts, then asks for confirmation. */
    fun planAll(limit: Int = Int.MAX_VALUE) {
        scan = viewModelScope.launch(round) {
            val tab = _ui.value.tab
            _ui.update { it.copy(scanning = true) }
            try {
                _ui.first { it.lists[tab]?.loading != true } // a page may already be on its way
                if (tab == ProfileTab.HIGHLIGHTS) openHighlights()
                else while (_ui.value.run { visible.size < limit && !pastTheDates } && loadPage(tab)) { /* keeps going until there are enough or there is no next page */ }
            } finally {
                _ui.update { it.copy(scanning = false) }
            }
            offer(limit)
        }
    }

    /** One after the other. One that cannot be read must not spoil the rest, a limit or a missing network does. */
    private suspend fun openHighlights() {
        for (highlight in _ui.value.highlights) {
            if (highlight.id in _ui.value.opened) continue
            val target = LinkParser.parse(platform.highlightUrl(highlight.id)) ?: continue
            val posts = try {
                media.extract(target)
            } catch (e: AppException) {
                if (e.kind !in setOf(ErrorKind.DELETED, ErrorKind.PARSE, ErrorKind.UNKNOWN)) {
                    change(ProfileTab.HIGHLIGHTS) { it.copy(error = e.kind, retryAt = e.retryAt) }
                    return
                }
                emptyList()
            }
            _ui.update { it.copy(opened = it.opened + (highlight.id to posts)) }
        }
    }

    fun stopAndOffer() {
        stopScan()
        // Stopped before anything was found, there is nothing to ask.
        if (_ui.value.run { if (tab == ProfileTab.HIGHLIGHTS) opened.isNotEmpty() else visible.isNotEmpty() }) offer()
    }

    private fun offer(limit: Int = Int.MAX_VALUE) =
        plan(_ui.value.run { if (tab == ProfileTab.HIGHLIGHTS) opened.values.flatten().distinctBy { it.id } else latest(limit) })

    private fun stopScan() {
        scan?.cancel()
        scan = null
        _ui.update { it.copy(scanning = false) }
    }

    /** The filter is not shown for highlights. */
    private fun plan(posts: List<MediaPost>, type: MediaType? = _ui.value.run { filter.type.takeIf { tab != ProfileTab.HIGHLIGHTS } }) {
        viewModelScope.launch {
            val plan = downloads.plan(posts, settings.settings.first(), type)
            _ui.update { it.copy(plan = plan) }
        }
    }

    fun dismissPlan() = _ui.update { it.copy(plan = null) }

    fun confirmPlan(again: Boolean) {
        val plan = _ui.value.plan ?: return
        _ui.update { it.copy(plan = null, selecting = false, selected = emptySet()) }
        viewModelScope.launch { queued.value = downloads.start(plan, again) }
    }

    fun downloadAvatar() {
        viewModelScope.launch {
            val profile = _ui.value.profile ?: return@launch
            try {
                val item = media.avatar(profile) ?: return@launch
                queued.value = downloads.enqueue(listOf(DownloadRequest(item, item.variants.first())), skipExisting = false)
            } catch (e: AppException) {
                _ui.update { it.copy(error = e.kind, retryAt = e.retryAt) }
            }
        }
    }
}
