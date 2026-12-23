package com.savegram.app.ui.library

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.Period
import com.savegram.app.domain.Recap
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.viewer.Preview
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Order { PAGE, MONTH, SIZE }

/** Files under one heading, [title], which is empty when there is only this one. [platform] is where the page of that name is. */
data class Shelf(val title: String, val files: List<LibraryFile>, val platform: Platform? = null) {
    val key get() = key(platform, title)
}

/** Two people can have the same name on different platforms. */
private fun key(platform: Platform?, title: String) = "${platform?.name.orEmpty()}$title"

/** The [Shelf.key] of the page this file is from. */
val LibraryFile.album: String get() = key(platform, "@$username")

/** [files], newest first, as they are shown. [hits] are the addresses of those whose caption has the [query]. */
fun shelves(files: List<LibraryFile>, type: MediaType?, query: String, order: Order, zone: ZoneId = ZoneId.systemDefault(), hits: Set<String> = emptySet()): List<Shelf> {
    val wanted = query.trim().removePrefix("@")
    val found = files.filter { file ->
        (type == null || file.type == type) && (wanted.isEmpty() || file.username.contains(wanted, true) || file.name.contains(wanted, true) || file.uri.toString() in hits)
    }
    if (found.isEmpty()) return emptyList()
    val month = DateTimeFormatter.ofPattern("LLLL yyyy")
    return when (order) {
        Order.PAGE -> found.groupBy { it.album }.values.map { list -> Shelf("@${list[0].username}", list, list[0].platform) }
        Order.MONTH -> found.groupBy { month.format(Instant.ofEpochSecond(it.addedAt).atZone(zone)) }
            .map { (name, list) -> Shelf(name.replaceFirstChar(Char::uppercase), list) }
        Order.SIZE -> listOf(Shelf("", found.sortedByDescending { it.size }))
    }
}

/** What somebody wants to see. [order] is for all pages, [inside] for the files of one. */
data class Wish(val type: MediaType? = null, val query: String = "", val liked: Boolean = false, val order: Order = Order.PAGE, val inside: Order = Order.MONTH)

/** All pages or one of them, ready to be shown. [scope] is everything there is, [shelves] what passes the filters. */
class Shown(val scope: List<LibraryFile>, val shelves: List<Shelf>, val order: Order) {
    val files: List<LibraryFile> = shelves.flatMap { it.files }
    val previews: List<Preview> = files.map { Preview(it.uri.toString(), it.type, mime = it.mime) }
    val uris: List<Uri> = files.map { it.uri }
}

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val saver: MediaSaver, private val downloads: DownloadRepository, private val settings: SettingsRepository, pinned: PageRepository, private val state: SavedStateHandle,
) : ViewModel() {
    val files = MutableStateFlow<List<LibraryFile>?>(null)

    /** In the order they were chosen. */
    val selected = MutableStateFlow<Set<Uri>>(emptySet())

    /** Taps choose instead of opening. */
    val choosing = MutableStateFlow(false)
    val favourites = downloads.favourites.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** How many files could not be deleted; the screen shows it once and sets it back to null. */
    val refused = MutableStateFlow<Int?>(null)

    val wish = MutableStateFlow(Wish(order = state["order"] ?: Order.PAGE, inside = state["inside"] ?: Order.MONTH))

    /** [Shelf.key] of the page whose files are shown. Null: all pages. */
    val album: MutableStateFlow<String?> = state.getMutableStateFlow("album", null)

    /** How large the pictures are, as a place in [SIZES]. */
    val cells = settings.settings.map { it.cells }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 1)

    /** Pictures of the pages that are pinned, by [Shelf.key]. */
    val avatars = pinned.pages.map { pages -> pages.associate { (key(it.platform, "@${it.username}")) to it } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap<String, PinnedPage>())

    /** How many files wait in the trash. */
    val inTrash = MutableStateFlow(0)

    /** What there is to look back at, and how many files were saved then. */
    val recap = MutableStateFlow<Pair<Period, Int>?>(null)

    val recapSeen = settings.settings.map { it.recapSeen }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    fun looksBack(period: Period) = viewModelScope.launch { settings.update { it.copy(recapSeen = period.key) } }

    /** The hashtags most files have, for whoever is about to search. */
    val hashtags = MutableStateFlow<List<Pair<String, Int>>>(emptyList())

    /** The words somebody looks for, and the files that have them in their caption. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val hits = wish.map { it.query.trim() }.distinctUntilChanged().transformLatest { query ->
        emit(query to emptySet())
        if (query.isEmpty()) return@transformLatest
        delay(120) // names are found at once; captions wait until nobody types any more
        emit(query to downloads.filesWith(query.removePrefix("@")))
    }

    private val pages = HashMap<String?, StateFlow<Shown?>>()

    /** The files of one page, or of all for null. Worked out beside the main thread, and still there on the way back. */
    fun page(album: String?): StateFlow<Shown?> = pages.getOrPut(album) {
        combine(files, favourites, wish, hits) { files, favourites, wish, (query, hits) ->
            if (files == null) return@combine null
            val scope = if (album == null) files else files.filter { it.album == album }
            val order = if (album == null) wish.order else wish.inside
            val open = if (wish.liked) scope.filter { it.uri.toString() in favourites } else scope
            Shown(scope, shelves(open, wish.type, wish.query, order, hits = if (query == wish.query.trim()) hits else emptySet()), order)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    }

    init {
        viewModelScope.launch {
            // Reading the whole gallery after every single file of a long queue would keep the phone busy, and nobody needs it while the screen is away.
            combine(downloads.downloadedKeys, downloads.galleryChanges) { _, _ -> }.drop(1).conflate().collect {
                if (files.subscriptionCount.value > 0) load()
                delay(3_000)
            }
        }
        // What was deleted or brought back has to be seen at once.
        viewModelScope.launch { downloads.galleryChanges.drop(1).collect { load() } }
    }

    fun refresh() {
        viewModelScope.launch {
            load()
            val period = Period.at(LocalDate.now())
            val time = period.millis()
            val count = downloads.savedSince(time.first) - downloads.savedSince(time.last + 1)
            recap.value = if (count >= Recap.ENOUGH) period to count else null
        }
    }

    private suspend fun load() {
        val now = saver.library()
        files.value = now
        inTrash.value = saver.trash().size
        // What was deleted elsewhere can no longer be shared.
        selected.update { old -> if (old.isEmpty()) old else now.mapTo(HashSet()) { it.uri }.let { here -> old.filterTo(LinkedHashSet()) { it in here } } }
        if (album.value != null && now.none { it.album == album.value }) album.value = null
    }

    fun want(change: (Wish) -> Wish) {
        wish.update(change)
        state["order"] = wish.value.order
        state["inside"] = wish.value.inside
    }

    fun loadHashtags() {
        viewModelScope.launch { hashtags.value = downloads.hashtags().take(24) }
    }

    /** Larger pictures for 1, smaller ones for -1. */
    fun resize(step: Int) {
        viewModelScope.launch { settings.update { it.copy(cells = (it.cells - step).coerceIn(SIZES.indices)) } }
    }

    fun choose() {
        choosing.value = true
    }

    fun toggle(uri: Uri) {
        selected.update { if (uri in it) it - uri else it + uri }
        choosing.value = selected.value.isNotEmpty()
    }

    fun select(uris: Collection<Uri>) {
        selected.value = uris.toCollection(LinkedHashSet())
        choosing.value = true
    }

    /** All of them, or none if they are selected already. */
    fun toggleAll(uris: Set<Uri>) {
        selected.update { if (it.containsAll(uris)) it - uris else it + uris }
        choosing.value = selected.value.isNotEmpty()
    }

    fun unselect() {
        selected.value = emptySet()
        choosing.value = false
    }

    /** Likes all of the chosen ones, or none if they are liked already. */
    fun likeSelected() {
        val uris = selected.value.map(Uri::toString)
        val on = !favourites.value.containsAll(uris)
        viewModelScope.launch { uris.forEach { downloads.favour(it, on) } }
    }

    /** Whether what is deleted can be taken back. */
    val forgiving get() = saver.hasTrash

    fun delete(uris: Set<Uri>) {
        unselect()
        // At once, so that nobody wonders whether the tap was seen.
        files.update { old -> old?.filterNot { it.uri in uris } }
        viewModelScope.launch { refused.value = downloads.throwAway(uris.map(Uri::toString)).size }
    }

    companion object {
        /** How wide a picture is at least, in dp: two, three, four or six beside each other on a phone. */
        val SIZES = listOf(168, 104, 78, 60)
    }
}
