package com.savegram.app.ui.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.savegram.app.R
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.TaskActions
import com.savegram.app.ui.common.TaskRow
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class HistoryViewModel @Inject constructor(downloads: DownloadRepository) : ViewModel() {
    val query = MutableStateFlow("")
    val platform = MutableStateFlow<Platform?>(null)
    val queue = downloads.queue
    val actions = TaskActions(viewModelScope, downloads)

    @OptIn(ExperimentalCoroutinesApi::class)
    val tasks = combine(query, platform, ::Pair)
        .flatMapLatest { (q, p) -> downloads.history(q.trim().removePrefix("@"), p) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun HistoryScreen(go: Navigator, vm: HistoryViewModel = hiltViewModel()) {
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val queue by vm.queue.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val platform by vm.platform.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding()) {
        item {
            Text(
                stringResource(R.string.tab_history), Modifier.padding(16.dp),
                style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
            )
            OutlinedTextField(
                query, { vm.query.value = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp), singleLine = true, shape = CircleShape,
                leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text(stringResource(R.string.search_hint)) },
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(platform == null, { vm.platform.value = null }, { Text(stringResource(R.string.filter_all)) })
                Platform.entries.forEach { p -> FilterChip(platform == p, { vm.platform.value = p }, { Text(p.label) }) }
            }
        }
        if (tasks?.isEmpty() == true) item { EmptyView(R.string.history_empty) }
        items(tasks.orEmpty(), key = { it.id }) {
            TaskRow(it, queue.progress[it.id], vm.actions, go, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut))
        }
    }
}
