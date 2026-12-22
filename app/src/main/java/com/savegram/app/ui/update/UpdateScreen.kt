package com.savegram.app.ui.update

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.savegram.app.BuildConfig
import com.savegram.app.R
import com.savegram.app.data.update.PendingUpdate
import com.savegram.app.data.update.UpdateStep
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.size
import java.io.File

/** Takes the place of the whole app until the new version is installed. */
@Composable
fun UpdateScreen(update: PendingUpdate, onDownload: () -> Unit, onSkip: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(update.step) { if (update.step == UpdateStep.READY) context.install(update.apk) }
    // Usually only the notes scroll, so that the button is always there. On a phone held sideways nothing would be left of them.
    val low = LocalConfiguration.current.screenHeightDp < 480
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.then(if (low) Modifier.verticalScroll(rememberScrollState()) else Modifier).systemBarsPadding().padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            val containerColor = when (update.step) {
                UpdateStep.BROKEN, UpdateStep.NO_NETWORK -> MaterialTheme.colorScheme.errorContainer
                else -> MaterialTheme.colorScheme.primaryContainer
            }
            val iconTint = when (update.step) {
                UpdateStep.BROKEN, UpdateStep.NO_NETWORK -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(containerColor),
                contentAlignment = Alignment.Center,
            ) {
                AnimatedContent(
                    targetState = update.step,
                    transitionSpec = { (scaleIn(initialScale = 0.8f) + fadeIn()) togetherWith fadeOut() },
                    label = "updateIcon",
                ) { step ->
                    val icon = when (step) {
                        UpdateStep.WAITING -> Icons.Default.SystemUpdate
                        UpdateStep.DOWNLOADING -> Icons.Default.CloudDownload
                        UpdateStep.READY -> Icons.Default.CheckCircle
                        UpdateStep.NO_NETWORK -> Icons.Default.WifiOff
                        UpdateStep.BROKEN -> Icons.Default.ErrorOutline
                    }
                    Icon(icon, null, Modifier.size(46.dp), tint = iconTint)
                }
            }

            Text(
                stringResource(R.string.update_title, update.manifest.versionName),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                stringResource(
                    when (update.step) {
                        UpdateStep.WAITING -> R.string.update_waiting
                        UpdateStep.DOWNLOADING -> R.string.update_downloading
                        UpdateStep.READY -> R.string.update_ready
                        UpdateStep.NO_NETWORK -> R.string.update_no_network
                        UpdateStep.BROKEN -> R.string.update_broken
                    },
                ),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (update.manifest.notes.isNotBlank()) {
                Surface(
                    Modifier.fillMaxWidth().then(if (low) Modifier else Modifier.weight(1f, fill = false)),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Text(
                        update.manifest.notes,
                        Modifier.fillMaxWidth().then(if (low) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            when (update.step) {
                UpdateStep.WAITING -> Button(onDownload, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
                    Text(stringResource(R.string.update_download, context.size(update.manifest.size)))
                }
                UpdateStep.DOWNLOADING -> {
                    val smooth by animateFloatAsState(update.fraction, Motion.progress, label = "updateProgress")
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator(
                            { smooth },
                            Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        )
                        Text(
                            "${(smooth * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                UpdateStep.READY -> Button(
                    { context.install(update.apk) },
                    Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(stringResource(R.string.update_install))
                }
                UpdateStep.NO_NETWORK, UpdateStep.BROKEN -> Button(
                    onDownload,
                    Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(stringResource(R.string.retry))
                }
            }
            if (update.step == UpdateStep.BROKEN) TextButton(onSkip) { Text(stringResource(R.string.update_later)) }
        }
    }
}

/** Hands the file to Android's own installer, which asks for confirmation and, the first time, for permission. */
private fun Context.install(apk: File) = startActivity(
    Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.files", apk), "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
)
