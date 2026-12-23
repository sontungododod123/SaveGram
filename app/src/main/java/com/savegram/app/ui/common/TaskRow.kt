package com.savegram.app.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.savegram.app.R
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Progress
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import com.savegram.app.ui.viewer.Preview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The files of the finished rows, to leaf through in the viewer. */
fun List<DownloadTask>.previews(): List<Preview> = mapNotNull { task ->
    task.outputUri?.takeIf { task.status == DownloadStatus.DONE }?.let { Preview(it, task.type, mime = task.mime) }
}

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
fun TaskRow(
    task: DownloadTask, progress: Progress?, actions: TaskActions, onOpen: (uri: String) -> Unit, modifier: Modifier = Modifier,
    /** Told where the picture is in the window. */
    onPlace: ((Rect) -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val done = task.status == DownloadStatus.DONE && task.outputUri != null
    val shift = remember { Animatable(0f) }
    var seen by remember(task.id) { mutableStateOf(task.status) }
    LaunchedEffect(task.id, task.status) {
        // Only what happens in front of the person is worth a sign, not what a row looked like when it scrolled into view.
        val before = seen
        seen = task.status
        shift.snapTo(0f) // a change in the middle of the shake would leave the row where it was
        if (before == task.status) return@LaunchedEffect
        if (task.status == DownloadStatus.DONE) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        if (task.status == DownloadStatus.FAILED) shift.animateTo(0f, Motion.shake)
    }
    Row(
        modifier
            .graphicsLayer { translationX = shift.value.dp.toPx() }
            .fillMaxWidth()
            .then(if (done) Modifier.clickable { onOpen(task.outputUri) } else Modifier)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TaskPicture(task, progress, Modifier.then(if (onPlace == null) Modifier else Modifier.onGloballyPositioned { onPlace(it.boundsInRoot()) }).sharedMedia(task.outputUri.takeIf { done }))

        Column(Modifier.weight(1f).padding(start = 14.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("@${task.username}", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val status = when (task.status) {
                DownloadStatus.QUEUED -> stringResource(R.string.status_queued)
                DownloadStatus.PAUSED -> stringResource(R.string.status_paused)
                DownloadStatus.CANCELED -> stringResource(R.string.status_canceled)
                DownloadStatus.FAILED -> stringResource((task.error ?: ErrorKind.UNKNOWN).text)
                DownloadStatus.DONE -> remember(task) { context.size(task.totalBytes) }
                DownloadStatus.RUNNING -> if (progress == null) {
                    stringResource(R.string.status_running)
                } else {
                    context.size(progress.bytes) + if (progress.total > 0) " / " + context.size(progress.total) else ""
                }
            }
            AnimatedContent(
                targetState = task.status to status,
                transitionSpec = { Motion.swapIn togetherWith Motion.swapOut },
                // The amount changes several times a second and must not fade each time.
                contentKey = { (state) -> state },
                label = "status",
            ) { (state, text) ->
                val dark = MaterialTheme.colorScheme.isDark
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(platformIcon(task.platform), task.platform.label, Modifier.padding(top = 2.dp).size(14.dp), tint = Brand.platformColor(task.platform, dark))
                    Text(
                        text,
                        style = MaterialTheme.typography.bodySmall,
                        // What went wrong ends with what can be done about it.
                        maxLines = if (state == DownloadStatus.FAILED) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                        color = when (state) {
                            DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                            DownloadStatus.PAUSED -> Brand.warningColor(dark)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
        }

        AnimatedContent(
            task.status, transitionSpec = { Motion.iconIn togetherWith Motion.iconOut },
            contentKey = ::buttonOf, contentAlignment = Alignment.Center, label = "button",
        ) { status ->
            buttonOf(status)?.let { button ->
                IconButton({
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    if (button == R.string.pause) actions.pause(task) else actions.resume(task)
                }) {
                    val icon = when (button) {
                        R.string.pause -> Icons.Default.Pause
                        R.string.resume -> Icons.Default.PlayArrow
                        else -> Icons.Default.Refresh
                    }
                    Icon(icon, stringResource(button))
                }
            }
        }
        if (task.status in setOf(DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.PAUSED)) {
            IconButton({
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                actions.cancel(task)
            }) {
                Icon(Icons.Default.Close, stringResource(R.string.cancel), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            TaskMenu(task, done, actions)
        }
    }
}

/** The picture of a file. While that is on its way, the picture is dark and brightens from below as far as the download has got. */
@Composable
private fun TaskPicture(task: DownloadTask, progress: Progress?, modifier: Modifier) {
    val done = task.status == DownloadStatus.DONE && task.outputUri != null
    val fraction = progress?.fraction
    val covered = animateFloatAsState(
        when (task.status) {
            DownloadStatus.DONE -> 0f
            DownloadStatus.RUNNING -> 1f - (fraction ?: 0f)
            else -> 1f
        },
        Motion.progress, label = "progress",
    )
    val running = task.status == DownloadStatus.RUNNING
    Box(
        modifier.size(64.dp).clip(RoundedCornerShape(ThumbCorner))
            .then(if (running) Modifier.progressSemantics(fraction ?: 0f) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        MediaThumb(
            if (done) task.outputUri else task.thumbnailUrl, task.type,
            Modifier.fillMaxSize().drawWithContent {
                drawContent()
                drawRect(Color.Black.copy(alpha = 0.6f), size = Size(size.width, size.height * covered.value))
            },
            badged = done,
        )
        when {
            !running -> Unit
            fraction == null -> CircularProgressIndicator(Modifier.size(28.dp), Color.White, 3.dp)
            else -> Text(
                "${(fraction * 100).toInt()}%", color = Color.White,
                style = MaterialTheme.typography.titleMedium.copy(shadow = Shadow(Color.Black, blurRadius = 8f)),
            )
        }
    }
}

/** Name of what the main button does in this state. Null: nothing left to do. */
private fun buttonOf(status: DownloadStatus): Int? = when (status) {
    DownloadStatus.RUNNING, DownloadStatus.QUEUED -> R.string.pause
    DownloadStatus.PAUSED -> R.string.resume
    DownloadStatus.FAILED, DownloadStatus.CANCELED -> R.string.retry
    DownloadStatus.DONE -> null
}

@Composable
private fun TaskMenu(task: DownloadTask, done: Boolean, actions: TaskActions) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    if (asking) ConfirmDelete(1, task.totalBytes, forgiving = false, { asking = false }) { actions.remove(task, deleteFile = true) }
    Box {
        IconButton({ open = true }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.more), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }) {
            @Composable
            fun item(text: Int, action: () -> Unit) =
                DropdownMenuItem({ Text(stringResource(text)) }, { open = false; action() })
            if (done) item(R.string.share) { context.shareFile(task.outputUri!!.toUri(), task.mime ?: "*/*") }
            item(R.string.open_source) { context.openLink(task.sourceUrl) }
            if (task.caption.isNotBlank()) item(R.string.copy_caption) { context.copy(task.caption) }
            if (task.status == DownloadStatus.DONE) item(R.string.download_again) { actions.resume(task) }
            item(R.string.remove_entry) { actions.remove(task, deleteFile = false) }
            if (done) item(R.string.delete_file) { if (canTakeBack) actions.remove(task, deleteFile = true) else asking = true }
        }
    }
}
