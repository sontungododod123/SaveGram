package com.savegram.app.ui.common

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TaskRow(task: DownloadTask, progress: Progress?, actions: TaskActions, onOpen: (uri: String) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val dark = MaterialTheme.colorScheme.isDark
    val done = task.status == DownloadStatus.DONE && task.outputUri != null
    val accent = Brand.platformColor(task.platform, dark)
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
    @Composable
    fun colorOf(status: DownloadStatus) = when (status) {
        DownloadStatus.DONE -> Brand.successColor(dark)
        DownloadStatus.RUNNING -> MaterialTheme.colorScheme.primary
        DownloadStatus.PAUSED -> Brand.warningColor(dark)
        DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
        DownloadStatus.QUEUED, DownloadStatus.CANCELED -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier
            .graphicsLayer { translationX = shift.value.dp.toPx() }
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (dark) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .then(if (done) Modifier.clickable { onOpen(task.outputUri) } else Modifier)
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(60.dp)) {
                MediaThumb(
                    if (done) task.outputUri else task.thumbnailUrl,
                    task.type,
                    Modifier.sharedMedia(task.outputUri.takeIf { done }).size(60.dp).clip(RoundedCornerShape(ThumbCorner)),
                )
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(4.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(platformIcon(task.platform), null, Modifier.size(11.dp), tint = accent)
                }
            }

            Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    task.fileName ?: "@${task.username}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val status = when (task.status) {
                    DownloadStatus.QUEUED -> stringResource(R.string.status_queued)
                    DownloadStatus.PAUSED -> stringResource(R.string.status_paused)
                    DownloadStatus.CANCELED -> stringResource(R.string.status_canceled)
                    DownloadStatus.FAILED -> stringResource((task.error ?: ErrorKind.UNKNOWN).text)
                    DownloadStatus.DONE -> remember(task) { listOfNotNull(date(task.finishedAt / 1000), context.size(task.totalBytes)).joinToString(" · ") }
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
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // In the middle of the first line, also when there are two.
                        val line = with(LocalDensity.current) { MaterialTheme.typography.bodySmall.lineHeight.toDp() }
                        Box(Modifier.padding(top = (line - 6.dp) / 2).size(6.dp).clip(CircleShape).background(colorOf(state)))
                        Text(
                            "${task.platform.label} · $text",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = if (state == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AnimatedVisibility(task.status == DownloadStatus.RUNNING, enter = Motion.revealIn, exit = Motion.revealOut) {
                    val fraction = progress?.fraction
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val track = MaterialTheme.colorScheme.surfaceContainerHigh
                        if (fraction == null) {
                            LinearWavyProgressIndicator(Modifier.weight(1f), trackColor = track)
                        } else {
                            val smooth = animateFloatAsState(fraction, Motion.progress, label = "progress")
                            LinearProgressIndicator({ smooth.value }, Modifier.weight(1f).height(6.dp).clip(CircleShape), trackColor = track)
                        }
                        // Always there, so that the row keeps its height once the size is known.
                        Text(
                            if (fraction == null) "" else "${(fraction * 100).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedContent(
                    task.status, transitionSpec = { Motion.iconIn togetherWith Motion.iconOut },
                    contentKey = ::buttonOf, contentAlignment = Alignment.Center, label = "button",
                ) { status ->
                    val button = buttonOf(status)
                    if (button == null) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.CheckCircle, stringResource(R.string.already_saved), tint = colorOf(DownloadStatus.DONE))
                        }
                    } else {
                        IconButton({
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (button == R.string.pause) actions.pause(task) else actions.resume(task)
                        }, colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
                            val icon = when (button) {
                                R.string.pause -> Icons.Default.Pause
                                R.string.resume -> Icons.Default.PlayArrow
                                else -> Icons.Default.Refresh
                            }
                            Icon(icon, stringResource(button), Modifier.size(20.dp))
                        }
                    }
                }
                if (task.status in setOf(DownloadStatus.RUNNING, DownloadStatus.QUEUED, DownloadStatus.PAUSED)) {
                    IconButton({
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        actions.cancel(task)
                    }) {
                        Icon(Icons.Default.Close, stringResource(R.string.cancel), Modifier.size(20.dp))
                    }
                } else {
                    TaskMenu(task, done, actions)
                }
            }
        }
    }
}

/** Name of what the main button does in this state. Null: nothing left to do, a tick is shown instead. */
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
    Box {
        IconButton({ open = true }) {
            Icon(Icons.Default.MoreVert, stringResource(R.string.more), Modifier.size(20.dp))
        }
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
