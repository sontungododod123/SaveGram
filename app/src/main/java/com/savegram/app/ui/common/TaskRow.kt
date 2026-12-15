package com.savegram.app.ui.common

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.savegram.app.R
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.Progress
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.Navigator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What can be done with a row; the home and history screens share it. */
class TaskActions(private val scope: CoroutineScope, private val downloads: DownloadRepository) {
    fun pause(t: DownloadTask) = run { downloads.pause(t.id) }
    fun resume(t: DownloadTask) = run { downloads.resume(t.id) }
    fun cancel(t: DownloadTask) = run { downloads.cancel(t.id) }
    fun remove(t: DownloadTask, deleteFile: Boolean) = run { downloads.remove(t, deleteFile) }

    private fun run(block: suspend () -> Unit) {
        scope.launch { block() }
    }
}

@Composable
fun TaskRow(task: DownloadTask, progress: Progress?, actions: TaskActions, go: Navigator, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val done = task.status == DownloadStatus.DONE && task.outputUri != null
    Row(
        modifier.fillMaxWidth()
            .then(if (done) Modifier.clickable { go.viewer(task.outputUri, task.type) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MediaThumb(if (done) task.outputUri else task.thumbnailUrl, task.type, Modifier.size(56.dp).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                task.fileName ?: "@${task.username}", style = MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val status = when (task.status) {
                DownloadStatus.QUEUED -> stringResource(R.string.status_queued)
                DownloadStatus.PAUSED -> stringResource(R.string.status_paused)
                DownloadStatus.CANCELED -> stringResource(R.string.status_canceled)
                DownloadStatus.FAILED -> stringResource((task.error ?: com.savegram.app.domain.model.ErrorKind.UNKNOWN).text)
                DownloadStatus.DONE -> listOfNotNull(date(task.finishedAt / 1000), context.size(task.totalBytes)).joinToString(" · ")
                DownloadStatus.RUNNING -> if (progress == null) stringResource(R.string.status_running)
                    else context.size(progress.bytes) + if (progress.total > 0) " / " + context.size(progress.total) else ""
            }
            Text(
                "${task.platform.label} · $status", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = if (task.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (task.status == DownloadStatus.RUNNING) {
                val fraction = progress?.fraction
                if (fraction == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else {
                    // Reports come four times a second; gliding from one to the next hides the steps.
                    val smooth = animateFloatAsState(fraction, tween(250, easing = LinearEasing), label = "progress")
                    LinearProgressIndicator({ smooth.value }, Modifier.fillMaxWidth())
                }
            }
        }
        when (task.status) {
            DownloadStatus.RUNNING, DownloadStatus.QUEUED ->
                IconButton({ actions.pause(task) }) { Icon(Icons.Default.Pause, stringResource(R.string.pause)) }
            DownloadStatus.PAUSED ->
                IconButton({ actions.resume(task) }) { Icon(Icons.Default.PlayArrow, stringResource(R.string.resume)) }
            DownloadStatus.FAILED, DownloadStatus.CANCELED ->
                IconButton({ actions.resume(task) }) { Icon(Icons.Default.Refresh, stringResource(R.string.retry)) }
            DownloadStatus.DONE -> Unit
        }
        if (task.status in setOf(DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.PAUSED)) {
            IconButton({ actions.cancel(task) }) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
        } else {
            TaskMenu(task, done, actions)
        }
    }
}

@Composable
private fun TaskMenu(task: DownloadTask, done: Boolean, actions: TaskActions) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more)) }
        DropdownMenu(open, { open = false }) {
            @Composable
            fun item(text: Int, action: () -> Unit) =
                DropdownMenuItem({ Text(stringResource(text)) }, { open = false; action() })
            if (done) item(R.string.share) { context.shareFile(task.outputUri!!.toUri(), task.mime ?: "*/*") }
            item(R.string.open_source) { context.openLink(task.sourceUrl) }
            if (task.caption.isNotBlank()) item(R.string.copy_caption) { context.copy(task.caption) }
            if (done) item(R.string.download_again) { actions.resume(task) }
            item(R.string.remove_entry) { actions.remove(task, deleteFile = false) }
            if (done) item(R.string.delete_file) { actions.remove(task, deleteFile = true) }
        }
    }
}
