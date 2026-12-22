package com.savegram.app.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.repository.AccountRepository
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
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

    /** Starts looking for new posts, or stops it. */
    fun toggleCheck() {
        if (check?.isActive == true) {
            check?.cancel()
            return
        }
        check = viewModelScope.launch {
            try {
                val problem = pinned.check { done, of -> checking.value = done + 1 to of }
                checked.value = CheckResult(problem?.kind, pinned.pages.first().count { it.fresh > 0 })
            } finally {
                checking.value = null
            }
        }
    }
}
