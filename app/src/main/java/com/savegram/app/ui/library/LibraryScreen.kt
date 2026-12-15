package com.savegram.app.ui.library

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.savegram.app.R
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.shareFile
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(private val saver: MediaSaver, downloads: DownloadRepository) : ViewModel() {
    val files = MutableStateFlow<List<LibraryFile>?>(null)

    init {
        viewModelScope.launch { downloads.downloadedKeys.drop(1).collect { load() } }
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        files.value = saver.library()
    }

    fun delete(file: LibraryFile) {
        viewModelScope.launch {
            saver.delete(file.uri)
            load()
        }
    }
}

@Composable
fun LibraryScreen(go: Navigator, vm: LibraryViewModel = hiltViewModel()) {
    val files by vm.files.collectAsStateWithLifecycle()
    var type by remember { mutableStateOf<MediaType?>(null) }
    // Files may have been deleted in the gallery app meanwhile.
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    val groups = remember(files, type) { files.orEmpty().filter { type == null || it.type == type }.groupBy { it.username } }
    LazyVerticalGrid(
        GridCells.Fixed(3), Modifier.fillMaxSize().statusBarsPadding(),
        horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.tab_library), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        null to R.string.filter_all, MediaType.IMAGE to R.string.filter_photos,
                        MediaType.VIDEO to R.string.filter_videos, MediaType.AUDIO to R.string.filter_audio,
                    ).forEach { (value, label) -> FilterChip(type == value, { type = value }, { Text(stringResource(label)) }) }
                }
            }
        }
        if (files != null && groups.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EmptyView(R.string.library_empty) }
        groups.forEach { (username, list) ->
            item(key = "u$username", span = { GridItemSpan(maxLineSpan) }) {
                Text("@$username · ${list.size}", Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp), style = MaterialTheme.typography.titleMedium)
            }
            items(list, key = { it.uri.toString() }) { file -> FileCell(file, { go.viewer(file.uri.toString(), file.type) }) { vm.delete(file) } }
        }
    }
}

@Composable
private fun FileCell(file: LibraryFile, onOpen: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.aspectRatio(1f).combinedClickable(onLongClick = { menu = true }, onClick = onOpen)) {
        MediaThumb(file.uri, file.type, Modifier.fillMaxSize())
        if (file.type == MediaType.AUDIO) {
            Text(file.name, Modifier.padding(6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.share)) }, { menu = false; context.shareFile(file.uri, file.mime) })
            DropdownMenuItem({ Text(stringResource(R.string.delete_file)) }, { menu = false; onDelete() })
        }
    }
}
