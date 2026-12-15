package com.savegram.app.ui.update

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.savegram.app.ui.common.size
import java.io.File

/** Takes the place of the whole app until the new version is installed. */
@Composable
fun UpdateScreen(update: PendingUpdate, onDownload: () -> Unit, onSkip: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(update.step) { if (update.step == UpdateStep.READY) context.install(update.apk) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            Icon(Icons.Default.SystemUpdate, null, Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(R.string.update_title, update.manifest.versionName), textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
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
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (update.manifest.notes.isNotBlank()) {
                Text(update.manifest.notes, Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()))
            }
            when (update.step) {
                UpdateStep.WAITING -> Button(onDownload, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.update_download, context.size(update.manifest.size)))
                }
                UpdateStep.DOWNLOADING -> LinearProgressIndicator({ update.fraction }, Modifier.fillMaxWidth())
                UpdateStep.READY -> Button({ context.install(update.apk) }, Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.update_install))
                }
                UpdateStep.NO_NETWORK, UpdateStep.BROKEN -> Button(onDownload, Modifier.fillMaxWidth()) { Text(stringResource(R.string.retry)) }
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
