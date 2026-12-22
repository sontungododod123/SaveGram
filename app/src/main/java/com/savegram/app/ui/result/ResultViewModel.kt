package com.savegram.app.ui.result

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.ErrorKind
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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

data class ResultUi(
    val posts: List<MediaPost> = emptyList(),
    val profiles: List<LinkTarget.Profile> = emptyList(),
    val failures: List<Failure> = emptyList(),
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
}

@HiltViewModel
class ResultViewModel @Inject constructor(
    state: SavedStateHandle,
    private val media: MediaRepository,
    private val downloads: DownloadRepository,
    private val settings: SettingsRepository,
) : ViewModel() {
    private val inputs = LinkParser.findAll(state.get<String>("input").orEmpty())
        .filter { LinkParser.parse(it) !is LinkTarget.Handle }
        .take(MAX_LINKS)
    private val shared = state.get<Boolean>("shared") == true

    private val _ui = MutableStateFlow(ResultUi())
    val ui: StateFlow<ResultUi> = _ui
    val downloaded = downloads.downloadedKeys.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** About how much the ticked files will take. */
    val bytes = combine(_ui, settings.settings) { ui, config ->
        requests(ui, config).sumOf { if (it.extractAudio) it.item.copy(type = MediaType.AUDIO).estimatedBytes(null) else it.item.estimatedBytes(it.variant) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0L)

    /** Consumed by the screen, which sets it back to null. */
    val event = MutableStateFlow<ResultEvent?>(null)
    /** Everything that belongs to the current look-up; another one must not be mixed with its late answers. */
    private var round: Job = SupervisorJob()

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
            else if (shared && config.autoDownloadOnShare && ui.selected.isNotEmpty()) event.value = ResultEvent.Ready
        }
    }

    fun retry(failure: Failure) {
        if (failure !in _ui.value.failures) return
        _ui.update { it.copy(failures = it.failures - failure, remaining = it.remaining + 1) }
        viewModelScope.launch(round) { analyse(failure.input) }
    }

    private suspend fun analyse(input: String) {
        try {
            when (val target = media.resolve(input)) {
                is LinkTarget.Profile -> _ui.update { it.copy(profiles = (it.profiles + target).distinct()) }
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
            // The user ticked these on purpose, so a file that was saved before is saved again.
            event.value = ResultEvent.Queued(downloads.enqueue(requests(_ui.value, settings.settings.first()), skipExisting = false), leave)
        }
    }

    private companion object {
        const val MAX_LINKS = 50
    }
}
