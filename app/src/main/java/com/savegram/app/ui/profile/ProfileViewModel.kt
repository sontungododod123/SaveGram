package com.savegram.app.ui.profile

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Highlight
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.model.ProfileTab
import com.savegram.app.domain.model.WHOLE_POST_ONE_TYPE
import com.savegram.app.domain.model.tabs
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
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
) {
    fun apply(posts: List<MediaPost>): List<MediaPost> = posts
        .filter { post -> type == null || post.items.any { it.type == type || it.index < 0 } }
        .filter { (from == null || it.takenAt >= from) && (to == null || it.takenAt <= to) }
        // Lists come newest first. Facebook leaves the dates out, and then turning the list round is what helps.
        .let { list -> if (oldestFirst) list.asReversed().sortedBy { it.takenAt } else list.sortedByDescending { it.takenAt } }
}

/** What a tap on "download" would fetch, shown before anything starts. */
data class Plan(val requests: List<DownloadRequest>, val bytes: Long) {
    val files: Int get() = requests.sumOf { it.item.files }
}

data class ProfileUi(
    val profile: Profile? = null,
    val error: ErrorKind? = null,
    val retryAt: Long = 0,
    val tab: ProfileTab = ProfileTab.POSTS,
    val lists: Map<ProfileTab, Listing> = emptyMap(),
    val highlights: List<Highlight> = emptyList(),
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
) {
    val list: Listing get() = lists[tab] ?: Listing()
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
    val downloaded = downloads.downloadedKeys.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Null until it is known. */
    val pinned = pages.pages.map { list -> list.any { it.isOf(platform, username) } }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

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
        _ui.update { ProfileUi(tab = it.tab, filter = it.filter, fresh = it.fresh) }
        viewModelScope.launch(round) {
            try {
                val profile = media.profile(platform, username)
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
    private fun relist(edit: (ProfileUi) -> ProfileUi) = _ui.update { old -> edit(old).run { copy(visible = filter.apply(list.posts)) } }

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

    fun startSelecting(id: String) = _ui.update { it.copy(selecting = true, selected = it.selected + id) }

    fun toggle(id: String) = _ui.update {
        val selected = if (id in it.selected) it.selected - id else it.selected + id
        it.copy(selected = selected, selecting = selected.isNotEmpty())
    }

    fun select(ids: Set<String>) = _ui.update { it.copy(selected = ids) }
    fun selectAll() = _ui.update { ui -> ui.copy(selecting = true, selected = ui.visible.mapTo(mutableSetOf()) { it.id }) }
    fun invert() = _ui.update { ui -> ui.copy(selected = ui.visible.map { it.id }.filterNotTo(mutableSetOf()) { it in ui.selected }) }
    fun stopSelecting() = _ui.update { it.copy(selecting = false, selected = emptySet()) }

    fun planSelected() = plan { ui -> ui.visible.filter { it.id in ui.selected } }

    /** Walks through all remaining pages at the polite pace of the repository, then asks for confirmation. */
    fun planAll() {
        scan = viewModelScope.launch(round) {
            val tab = _ui.value.tab
            _ui.update { it.copy(scanning = true) }
            try {
                _ui.first { it.lists[tab]?.loading != true } // a page may already be on its way
                while (loadPage(tab)) { /* keeps going until there is no next page */ }
            } finally {
                _ui.update { it.copy(scanning = false) }
            }
            plan { it.visible }
        }
    }

    fun stopAndOffer() {
        stopScan()
        plan { it.visible }
    }

    private fun stopScan() {
        scan?.cancel()
        scan = null
        _ui.update { it.copy(scanning = false) }
    }

    private fun plan(pick: (ProfileUi) -> List<MediaPost>) {
        viewModelScope.launch {
            val config = settings.settings.first()
            val ui = _ui.value
            val done = downloaded.value
            val type = ui.filter.type
            val requests = pick(ui).flatMap { post ->
                post.items.filterNot { it.index < 0 && post.savedIn(done) }.map { if (it.index < 0 && type != null) it.copy(index = WHOLE_POST_ONE_TYPE, type = type) else it }
                    .filter { type == null || it.type == type } +
                    listOfNotNull(post.audio.takeIf { type == null })
            }.filter { it.key !in done }.map { DownloadRequest(it, it.pick(config.quality, config.watermark)) }
            _ui.update { it.copy(plan = Plan(requests, requests.sumOf { r -> r.item.estimatedBytes(r.variant) * r.item.files })) }
        }
    }

    fun dismissPlan() = _ui.update { it.copy(plan = null) }

    fun confirmPlan() {
        val plan = _ui.value.plan ?: return
        _ui.update { it.copy(plan = null, selecting = false, selected = emptySet()) }
        viewModelScope.launch { queued.value = downloads.enqueue(plan.requests, skipExisting = true) }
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
