package com.savegram.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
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
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.shareFile
import com.savegram.app.ui.common.sharedMedia
import com.savegram.app.ui.viewer.Preview
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@HiltViewModel
class LibraryViewModel @Inject constructor(private val saver: MediaSaver, private val downloads: DownloadRepository) : ViewModel() {
    val files = MutableStateFlow<List<LibraryFile>?>(null)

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
        files.value = saver.library()
    }

    fun delete(file: LibraryFile) {
        viewModelScope.launch {
            if (saver.delete(file.uri)) downloads.forgetFile(file.uri.toString())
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
    val previews = remember(groups) { groups.values.flatten().map { Preview(it.uri.toString(), it.type, mime = it.mime) } }
    val entrance = rememberEntrance()
    LazyVerticalGrid(
        GridCells.Adaptive(102.dp), // three on a phone
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(horizontal = 4.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.tab_library), style = MaterialTheme.typography.headlineMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        Triple(null, R.string.filter_all, null),
                        Triple(MediaType.IMAGE, R.string.filter_photos, Icons.Default.Image),
                        Triple(MediaType.VIDEO, R.string.filter_videos, Icons.Default.Videocam),
                        Triple(MediaType.AUDIO, R.string.filter_audio, Icons.Default.MusicNote),
                    ).forEach { (value, label, icon) ->
                        FilterChip(
                            selected = type == value,
                            onClick = { type = value },
                            label = { Text(stringResource(label)) },
                            leadingIcon = icon?.let { { Icon(it, null, Modifier.size(16.dp)) } },
                            shape = CircleShape,
                        )
                    }
                }
            }
        }
        if (files != null && groups.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                EmptyView(R.string.library_empty, icon = Icons.Outlined.PhotoLibrary)
            }
        }
        var before = 0
        groups.forEach { (username, list) ->
            val first = before
            before += list.size
            item(key = "u$username", span = { GridItemSpan(maxLineSpan) }) {
                Row(
                    Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier.size(28.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            username.firstOrNull()?.uppercase() ?: "@",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    Text("@$username", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            "${list.size}",
                            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            itemsIndexed(list, key = { _, file -> file.uri.toString() }) { index, file ->
                FileCell(
                    file,
                    Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, first + index),
                    { go.viewer(previews, file.uri.toString()) },
                ) { vm.delete(file) }
            }
        }
    }
}

@Composable
private fun FileCell(file: LibraryFile, modifier: Modifier = Modifier, onOpen: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    Box(
        modifier
            .aspectRatio(1f)
            .sharedMedia(file.uri.toString())
            .clip(RoundedCornerShape(ThumbCorner))
            .combinedClickable(
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    menu = true
                },
                onClick = onOpen,
            ),
    ) {
        MediaThumb(file.uri, file.type, Modifier.fillMaxSize())
        if (file.type == MediaType.AUDIO) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))))
                    .padding(horizontal = 6.dp, vertical = 5.dp),
            ) {
                Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(stringResource(R.string.share)) }, { menu = false; context.shareFile(file.uri, file.mime) })
            DropdownMenuItem({ Text(stringResource(R.string.delete_file)) }, { menu = false; onDelete() })
        }
    }
}
