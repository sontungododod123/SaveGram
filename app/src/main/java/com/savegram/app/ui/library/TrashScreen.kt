package com.savegram.app.ui.library

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.savegram.app.R
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.ConfirmDelete
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.toast
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class TrashViewModel @Inject constructor(private val saver: MediaSaver, private val downloads: DownloadRepository) : ViewModel() {
    val files = MutableStateFlow<List<LibraryFile>?>(null)
    val selected = MutableStateFlow<Set<Uri>>(emptySet())

    /** How many files stayed where they were although something else was wanted; the screen says so and sets it to null. */
    val refused = MutableStateFlow<Int?>(null)

    init {
        viewModelScope.launch { downloads.galleryChanges.drop(1).collect { load() } }
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val now = saver.trash()
        files.value = now
        selected.update { old -> old intersect now.mapTo(HashSet()) { it.uri } }
    }

    fun toggle(uri: Uri) = selected.update { if (uri in it) it - uri else it + uri }

    /** The chosen files, or all of them when none is chosen. */
    val meant: List<LibraryFile> get() = files.value.orEmpty().let { all -> all.filter { it.uri in selected.value }.ifEmpty { all } }

    fun restore() = act { downloads.restore(it) }
    fun deleteForGood() = act { downloads.deleteForGood(it) }

    private fun act(block: suspend (List<String>) -> Set<String>) {
        val uris = meant.map { it.uri.toString() }
        viewModelScope.launch { refused.value = block(uris).size }
    }
}

/** Deleted files, as long as Android keeps them. Without a choice the buttons mean all of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(go: Navigator, vm: TrashViewModel = hiltViewModel()) {
    val files by vm.files.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val refused by vm.refused.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    val entrance = rememberEntrance()
    var asking by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }
    LaunchedEffect(refused) {
        val count = refused ?: return@LaunchedEffect
        context.toast(if (count == 0) resources.getString(R.string.done) else resources.getQuantityString(R.plurals.trash_refused, count, count))
        vm.refused.value = null
    }
    BackHandler(selected.isNotEmpty()) { vm.selected.value = emptySet() }
    val meant = remember(files, selected) { vm.meant }
    if (asking) ConfirmDelete(meant.size, meant.sumOf { it.size }, forgiving = false, { asking = false }, vm::deleteForGood)

    Scaffold(
        topBar = {
            TopAppBar(
                { Text(stringResource(R.string.trash), style = MaterialTheme.typography.titleLarge) }, navigationIcon = { BackButton(go::back) },
                actions = {
                    if (!files.isNullOrEmpty()) TextButton({ vm.selected.value = if (selected.isEmpty()) files.orEmpty().mapTo(mutableSetOf()) { it.uri } else emptySet() }) {
                        Text(stringResource(if (selected.isEmpty()) R.string.select_all else R.string.select_none))
                    }
                },
            )
        },
        bottomBar = {
            if (!files.isNullOrEmpty()) Row(
                Modifier.background(MaterialTheme.colorScheme.surface).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                OutlinedButton({ asking = true }, Modifier.weight(1f).heightIn(min = 56.dp), shape = CircleShape, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.delete_for_good, meant.size))
                }
                MainButton(stringResource(R.string.restore_files, meant.size), Icons.Default.Restore, vm::restore, Modifier.weight(1.3f))
            }
        },
    ) { padding ->
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                if (files?.isEmpty() == true) EmptyView(R.string.trash_empty, icon = Icons.Outlined.Delete, subtitle = R.string.trash_hint)
                else Text(stringResource(R.string.trash_hint), Modifier.padding(horizontal = 8.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(files.orEmpty(), key = { _, it -> it.uri.toString() }) { index, file ->
                Cell(file, file.uri in selected, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index)) { vm.toggle(file.uri) }
            }
        }
    }
}

@Composable
private fun Cell(file: LibraryFile, picked: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val shrink = animateFloatAsState(if (picked) 0.9f else 1f, Motion.touch, label = "picked")
    val corner = RoundedCornerShape(ThumbCorner)
    val days = ((file.expiresAt - System.currentTimeMillis() / 1000).coerceAtLeast(0) / 86_400).toInt()
    val left = pluralStringResource(R.plurals.days_left, days, days)
    Box(
        modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer { scaleX = shrink.value; scaleY = shrink.value }.clip(corner)
            .then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, corner) else Modifier)
            .semantics { contentDescription = "${file.name}, $left"; selected = picked }.pressable(onClick = onTap),
    ) {
        MediaThumb(file.uri, file.type, Modifier.fillMaxSize(), badged = false)
        if (file.expiresAt > 0) Text(
            left, Modifier.align(Alignment.BottomStart).padding(5.dp).background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
            Color.White, style = MaterialTheme.typography.labelMedium,
        )
    }
}
