package com.savegram.app.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.repository.DownloadRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Order { PAGE, MONTH, SIZE }

/** Files under one heading, [title], which is empty when there is only this one. */
data class Shelf(val title: String, val files: List<LibraryFile>)

/** [files], newest first, as they are shown. */
fun shelves(files: List<LibraryFile>, type: MediaType?, query: String, order: Order, zone: ZoneId = ZoneId.systemDefault()): List<Shelf> {
    val wanted = query.trim().removePrefix("@")
    val found = files.filter { file ->
        (type == null || file.type == type) && (wanted.isEmpty() || file.username.contains(wanted, true) || file.name.contains(wanted, true))
    }
    if (found.isEmpty()) return emptyList()
    val month = DateTimeFormatter.ofPattern("LLLL yyyy")
    return when (order) {
        Order.PAGE -> found.groupBy { it.username }.map { (name, list) -> Shelf("@$name", list) }
        Order.MONTH -> found.groupBy { month.format(Instant.ofEpochSecond(it.addedAt).atZone(zone)) }
            .map { (name, list) -> Shelf(name.replaceFirstChar(Char::uppercase), list) }
        Order.SIZE -> listOf(Shelf("", found.sortedByDescending { it.size }))
    }
}

@HiltViewModel
class LibraryViewModel @Inject constructor(private val saver: MediaSaver, private val downloads: DownloadRepository) : ViewModel() {
    val files = MutableStateFlow<List<LibraryFile>?>(null)
    val selected = MutableStateFlow<Set<Uri>>(emptySet())

    /** How many files could not be deleted; the screen shows it once and sets it back to null. */
    val refused = MutableStateFlow<Int?>(null)

    init {
        viewModelScope.launch {
            // Reading the whole gallery after every single file of a long queue would keep the phone busy.
            downloads.downloadedKeys.drop(1).conflate().collect {
                load()
                delay(3_000)
            }
        }
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val now = saver.library()
        files.value = now
        // What was deleted elsewhere can no longer be shared.
        selected.update { old -> if (old.isEmpty()) old else old intersect now.mapTo(mutableSetOf()) { it.uri } }
    }

    fun toggle(uri: Uri) = selected.update { if (uri in it) it - uri else it + uri }
    fun select(uris: Collection<Uri>) = selected.update { it + uris }
    fun unselect() {
        selected.value = emptySet()
    }

    fun delete(uris: Set<Uri>) {
        viewModelScope.launch {
            val gone = uris.filter { saver.delete(it) }
            downloads.forgetFiles(gone.map(Uri::toString))
            refused.value = uris.size - gone.size
            unselect()
            load()
        }
    }
}
