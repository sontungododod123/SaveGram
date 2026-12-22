package com.savegram.app.ui.history

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.savegram.app.R
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.PartTitle
import com.savegram.app.ui.common.Pick
import com.savegram.app.ui.common.TaskActions
import com.savegram.app.ui.common.TaskRow
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.previews
import com.savegram.app.ui.common.rememberEntrance
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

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
    // Kept here: a detour through a flow is a moment late, and keyboards that build up letters (as for Vietnamese) then lose some.
    var query by rememberSaveable { mutableStateOf(vm.query.value) }
    fun search(text: String) {
        query = text
        vm.query.value = text
    }
    val platform by vm.platform.collectAsStateWithLifecycle()

    val days = remember(tasks) { tasks.orEmpty().groupBy { day(if (it.status == DownloadStatus.DONE) it.finishedAt else it.createdAt) }.toSortedMap(reverseOrder()) }
    val entrance = rememberEntrance()
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item {
            Column(Modifier.padding(top = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    stringResource(R.string.tab_history),
                    Modifier.padding(horizontal = 20.dp),
                    style = MaterialTheme.typography.headlineMedium,
                )
                TextField(
                    value = query,
                    onValueChange = ::search,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    singleLine = true,
                    shape = CircleShape,
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    trailingIcon = {
                        AnimatedVisibility(query.isNotEmpty(), enter = Motion.iconIn, exit = Motion.iconOut) {
                            IconButton({ search("") }) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
                        }
                    },
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.secondaryContainer, unfocusedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Pick(platform == null, stringResource(R.string.filter_all)) { vm.platform.value = null }
                    Platform.entries.forEach { p -> Pick(platform == p, p.label, platformIcon(p)) { vm.platform.value = p } }
                }
            }
        }
        if (tasks?.isEmpty() == true) item { EmptyView(R.string.history_empty, icon = Icons.Outlined.History) }
        var before = 0
        days.forEach { (day, list) ->
            val first = before
            before += list.size
            item(day.toString()) { PartTitle(name(day), Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut)) }
            itemsIndexed(list, key = { _, task -> task.id }) { index, task ->
                TaskRow(
                    task, queue.progress[task.id], vm.actions, { go.viewer(tasks.orEmpty().previews(), it) },
                    Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, first + index),
                )
            }
        }
    }
}

private fun day(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
private fun name(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(day)
    }
}
