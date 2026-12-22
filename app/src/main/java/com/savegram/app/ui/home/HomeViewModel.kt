package com.savegram.app.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.savegram.app.domain.Plan
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.plan
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.domain.start
import com.savegram.app.ui.common.TaskActions
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** How looking for new posts ended: [problem] is what a platform answered instead, [pages] how many have something new. */
data class CheckResult(val problem: ErrorKind?, val pages: Int)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
    accounts: AccountRepository,
    private val pinned: PageRepository,
) : ViewModel() {
    private fun <T> Flow<T>.shown(first: T) = stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), first)

    val searches = settings.settings.map { it.searches }.shown(emptyList())
    val accounts = accounts.accounts.shown(emptyList())

    /** What stands in the field for links. */
    var text by mutableStateOf("")

    /** [text] was found in the clipboard, not typed: something copied later may take its place. */
    var fromClip by mutableStateOf(false)
    private var used = false

    /** Null until it has been read, so that nobody is told that there is nothing. */
    val recent = downloads.recent().shown(null)
    val saved = downloads.saved().shown(null)
    val filesLeft = downloads.left().shown(0)
    val pages = pinned.pages.shown(emptyList())
    val queue = downloads.queue
    val waiting = downloads.waiting.shown(null)
    val actions = TaskActions(viewModelScope, downloads)

    val checkStories = settings.settings.map { it.checkStories }.shown(false)

    /** What downloading everything new would fetch, until the person has answered. */
    val plan = MutableStateFlow<Plan?>(null)

    /** Number of files just queued; the screen shows it and sets it back to null. */
    val queued = MutableStateFlow<Int?>(null)

    /** Which page is looked at and how many there are, while looking for new posts. */
    val checking = MutableStateFlow<Pair<Int, Int>?>(null)

    /** Shown once by the screen, which sets it back to null. */
    val checked = MutableStateFlow<CheckResult?>(null)
    private var check: Job? = null

    fun pauseAll() = viewModelScope.launch { downloads.pauseAll() }
    fun resumeAll() = viewModelScope.launch { downloads.resumeAll() }
    fun retryFailed() = viewModelScope.launch { downloads.retryFailed() }
    fun remember(links: List<String>) {
        used = true
        viewModelScope.launch { settings.update { it.withSearches(links) } }
    }

    /** The screen is gone. When it comes back, the field is free for the next link. */
    fun left() {
        if (used) text = ""
        used = false
    }

    fun forget(link: String) = viewModelScope.launch { settings.update { it.copy(searches = it.searches - link) } }
    fun forgetAll() = viewModelScope.launch { settings.update { it.copy(searches = emptyList()) } }

    fun setCheckStories(on: Boolean) = viewModelScope.launch { settings.update { it.copy(checkStories = on) } }

    /** Starts looking for new posts, or stops it. */
    fun toggleCheck() {
        if (check?.isActive == true) check?.cancel()
        else look { onPage ->
            val problem = pinned.check(settings.settings.first().checkStories, onPage)
            checked.value = CheckResult(problem?.kind, pinned.pages.first().count { it.fresh + it.freshStories > 0 })
        }
    }

    /** Asks whether everything new on the pinned pages should be downloaded. */
    fun planNews() {
        if (check?.isActive == true) return
        look { onPage ->
            val news = pinned.news(onPage)
            if (news.problem != null && news.posts.isEmpty()) checked.value = CheckResult(news.problem.kind, 0)
            else plan.value = downloads.plan(news.posts, settings.settings.first())
        }
    }

    private fun look(block: suspend (onPage: (Int, Int) -> Unit) -> Unit) {
        check = viewModelScope.launch {
            try {
                block { done, of -> checking.value = done + 1 to of }
            } finally {
                checking.value = null
            }
        }
    }

    fun confirmPlan(again: Boolean) {
        val wanted = plan.value ?: return
        plan.value = null
        viewModelScope.launch {
            queued.value = downloads.start(wanted, again)
            pinned.visitAll()
        }
    }

    fun dismissPlan() {
        // Where everything is saved already, nothing is new any more either.
        if (plan.value?.run { requests.isEmpty() && again.isEmpty() } == true) viewModelScope.launch { pinned.visitAll() }
        plan.value = null
    }
}
