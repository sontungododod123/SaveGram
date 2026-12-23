package com.savegram.app.ui.result

import android.os.Build
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.LOGIN_HELPS
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.mediaKey
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One checkbox on the result screen: a photo, a video, a soundtrack, or "only the sound of this video". */
data class Choice(val item: MediaItem, val extractAudio: Boolean = false) {
    val key = if (extractAudio) mediaKey(item.platform, item.postId, item.index, MediaType.AUDIO) else item.key
}

val MediaPost.media: List<Choice> get() = items.map { Choice(it) }
val MediaPost.sounds: List<Choice>
    get() = listOfNotNull(audio?.let { Choice(it) }) + items.filter { it.type == MediaType.VIDEO }.map { Choice(it, extractAudio = true) }

data class Failure(val input: String, val kind: ErrorKind, val retryAt: Long = 0)

/** A post nobody had to be asked about: its [files] are on the phone. */
data class Known(val input: String, val target: LinkTarget.Post, val files: List<DownloadTask>)

data class ResultUi(
    val posts: List<MediaPost> = emptyList(),
    val profiles: List<LinkTarget.Profile> = emptyList(),
    val failures: List<Failure> = emptyList(),
    val known: List<Known> = emptyList(),
    /** Links still to be analysed. */
    val remaining: Int = 0,
    val selected: Set<String> = emptySet(),
    val variants: Map<String, MediaVariant> = emptyMap(),
    /** A bare username was shared: the platform has to be asked for. */
    val noLink: Boolean = false,
)

sealed interface ResultEvent {
    data class OpenProfile(val platform: Platform, val username: String) : ResultEvent

    /** Something was shared, was found, and is to be downloaded without a question. */
    data object Ready : ResultEvent

    /** [leave]: back to the app the link came from. */
    data class Queued(val count: Int, val leave: Boolean) : ResultEvent

    /** It was to be downloaded without a question, but there is nothing left to do. */
    data object AlreadySaved : ResultEvent
}

@HiltViewModel
class ResultViewModel @Inject constructor(
    state: SavedStateHandle,
    private val media: MediaRepository,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    val inputs = LinkParser.findAll(state.get<String>("input").orEmpty())
        .filter { LinkParser.parse(it) !is LinkTarget.Handle }
        .take(MAX_LINKS)
    private val shared = state.get<Boolean>("shared") == true

    private val _ui = MutableStateFlow(ResultUi())
    val ui: StateFlow<ResultUi> = _ui
    val downloaded = downloads.downloadedKeys.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** About how much the ticked files will take. */
    val bytes = combine(_ui, settings.settings) { ui, config ->
        requests(ui, config).sumOf { if (it.extractAudio) it.item.copy(type = MediaType.AUDIO).estimatedBytes(null) else it.item.estimatedBytes(it.variant) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /** Consumed by the screen, which sets it back to null. */
    val event = MutableStateFlow<ResultEvent?>(null)
    /** Everything that belongs to the current look-up; another one must not be mixed with its late answers. */
    private var round: Job = SupervisorJob()

    /** Nobody sees the screen. What was to be downloaded without a question does not wait for it then. */
    var away = false

    /** The media keys of what was downloaded from here. */
    private val asked = MutableStateFlow(emptySet<String>())

    /** How far those files are. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val files = asked.flatMapLatest { if (it.isEmpty()) flowOf(emptyList()) else downloads.watch(it) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val queue = downloads.queue

    init {
        load()
    }

    fun load() {
        round.cancel()
        round = SupervisorJob(viewModelScope.coroutineContext[Job])
        _ui.value = ResultUi(remaining = inputs.size, noLink = inputs.isEmpty())
        viewModelScope.launch(round) {
            val config = settings.settings.first()
            if (shared) settings.update { it.withSearches(inputs) }
            inputs.forEach { analyse(it) }
            val ui = _ui.value
            val profile = ui.profiles.singleOrNull()
            if (inputs.size == 1 && profile != null) event.value = ResultEvent.OpenProfile(profile.platform, profile.username)
            else if (shared && config.autoDownloadOnShare) offer(ui)
        }
    }

    private suspend fun offer(ui: ResultUi) {
        val keys = ui.posts.flatMapTo(mutableSetOf()) { post -> post.media.map { it.key } }
        when {
            // Before Android 10 the screen has to ask for the storage first.
            ui.selected.isNotEmpty() -> if (away && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) download() else event.value = ResultEvent.Ready
            ui.failures.isEmpty() && (ui.known.isNotEmpty() || keys.isNotEmpty()) && downloads.missing(keys).isEmpty() -> event.value = ResultEvent.AlreadySaved
        }
    }

    fun retry(failure: Failure) {
        if (failure !in _ui.value.failures) return
        _ui.update { it.copy(failures = it.failures - failure, remaining = it.remaining + 1) }
        viewModelScope.launch(round) { analyse(failure.input) }
    }

    /** Looks a post up although its files are here: there may be more of them, or somebody wants them once more. */
    fun again(known: Known) {
        if (known !in _ui.value.known) return
        _ui.update { it.copy(known = it.known - known, remaining = it.remaining + 1) }
        viewModelScope.launch(round) { analyse(known.input, again = true) }
    }

    /** The screen was left for a login on [platform], which has worked. */
    fun afterLogin(platform: Platform) = _ui.value.failures.filter { it.kind in LOGIN_HELPS && platformOf(it.input) == platform }.forEach(::retry)

    private suspend fun analyse(input: String, again: Boolean = false) {
        try {
            val target = media.resolve(input)
            val here = if (again || target !is LinkTarget.Post) emptyList() else downloads.ofPost(target.platform, target.id)
            when {
                target is LinkTarget.Profile -> _ui.update { it.copy(profiles = (it.profiles + target).distinct()) }
                // The site need not be asked about what is on the phone.
                target is LinkTarget.Post && here.isNotEmpty() && downloads.missing(here.mapTo(mutableSetOf()) { it.mediaKey }).isEmpty() ->
                    _ui.update { it.copy(known = it.known.filterNot { known -> known.target.id == target.id } + Known(input, target, here)) }
                else -> add(media.extract(target))
            }
        } catch (e: AppException) {
            _ui.update { it.copy(failures = it.failures + Failure(input, e.kind, e.retryAt)) }
        }
        _ui.update { it.copy(remaining = it.remaining - 1) }
    }

    private suspend fun add(posts: List<MediaPost>) {
        val done = downloads.downloadedKeys.first()
        _ui.update { ui ->
            val fresh = posts.filter { new -> ui.posts.none { it.id == new.id } }
            // Music of photo posts comes along by default, the sound of a video only on request.
            val keys = fresh.flatMap { post -> post.media.map { it.key } + listOfNotNull(post.audio?.key) }
            ui.copy(posts = ui.posts + fresh, selected = ui.selected + (keys - done))
        }
    }

    fun toggle(key: String) = _ui.update { it.copy(selected = if (key in it.selected) it.selected - key else it.selected + key) }

    fun selectAll(on: Boolean) = _ui.update { ui ->
        ui.copy(selected = if (on) ui.selected + ui.posts.flatMap { p -> p.media.map { it.key } } else emptySet())
    }

    fun choose(item: MediaItem, variant: MediaVariant) = _ui.update { it.copy(variants = it.variants + (item.key to variant)) }

    private fun requests(ui: ResultUi, config: AppSettings) = ui.posts.flatMap { it.media + it.sounds }.filter { it.key in ui.selected }.map {
        DownloadRequest(it.item, ui.variants[it.item.key] ?: it.item.pick(config.quality, config.watermark), it.extractAudio)
    }

    fun download(leave: Boolean = false) {
        viewModelScope.launch {
            val wanted = requests(_ui.value, settings.settings.first())
            asked.update { it + wanted.map { file -> Choice(file.item, file.extractAudio).key } }
            // The user ticked these on purpose, so a file that was saved before is saved again.
            event.value = ResultEvent.Queued(downloads.enqueue(wanted, skipExisting = false), leave)
        }
    }

    private companion object {
        const val MAX_LINKS = 50
    }
}
