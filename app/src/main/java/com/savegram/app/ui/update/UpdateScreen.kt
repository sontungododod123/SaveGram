package com.savegram.app.ui.update

import android.content.Context
import android.content.Intent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.savegram.app.BuildConfig
import com.savegram.app.R
import com.savegram.app.data.update.PendingUpdate
import com.savegram.app.data.update.UpdateStep
import com.savegram.app.ui.common.BarSymbols
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.colorField
import com.savegram.app.ui.common.size
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import java.io.File

/** Takes the place of the whole app until the new version is installed. */
@Composable
fun UpdateScreen(update: PendingUpdate, onDownload: () -> Unit, onSkip: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(update.step) { if (update.step == UpdateStep.READY) context.install(update.apk) }
    // Usually only the notes scroll, so that the button is always there. On a phone held sideways nothing would be left of them.
    val low = LocalConfiguration.current.screenHeightDp < 480
    BarSymbols(top = false, bottom = false)
    val failed = update.step == UpdateStep.BROKEN || update.step == UpdateStep.NO_NETWORK
    val field = if (failed) Brand.failure else Brand.field(null, MaterialTheme.colorScheme.isDark)
    val faint = Color.White.copy(alpha = 0.88f)
    Column(
        Modifier.fillMaxSize().colorField(field, caught = update.step == UpdateStep.READY, place = 0.92f).then(if (low) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .safeDrawingPadding().padding(horizontal = 24.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.update_title, update.manifest.versionName), Modifier.fillMaxWidth(0.8f), Color.White, style = MaterialTheme.typography.displaySmall)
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
            color = faint, style = MaterialTheme.typography.bodyLarge,
        )
        if (update.manifest.notes.isNotBlank()) {
            Text(
                update.manifest.notes,
                Modifier.fillMaxWidth().then(if (low) Modifier else Modifier.weight(1f, fill = false)).clip(MaterialTheme.shapes.large).background(lerp(field.base, Color.Black, 0.25f))
                    .then(if (low) Modifier else Modifier.verticalScroll(rememberScrollState())).padding(20.dp),
                Color.White, style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (!low) Spacer(Modifier.weight(0.01f))
        when (update.step) {
            UpdateStep.WAITING -> MainButton(stringResource(R.string.update_download, context.size(update.manifest.size)), Icons.Default.Download, onDownload, color = Color.White, onColor = field.base)
            UpdateStep.DOWNLOADING -> {
                val smooth by animateFloatAsState(update.fraction, Motion.progress, label = "updateProgress")
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${(smooth * 100).toInt()}%", color = Color.White, style = MaterialTheme.typography.headlineMedium)
                    LinearProgressIndicator({ smooth }, Modifier.fillMaxWidth().height(8.dp), color = Color.White, trackColor = Color.White.copy(alpha = 0.25f), drawStopIndicator = {})
                }
            }
            UpdateStep.READY -> MainButton(stringResource(R.string.update_install), Icons.Default.SystemUpdate, { context.install(update.apk) }, color = Color.White, onColor = field.base)
            UpdateStep.NO_NETWORK, UpdateStep.BROKEN -> MainButton(stringResource(R.string.retry), Icons.Default.Refresh, onDownload, color = Color.White, onColor = field.base)
        }
        if (update.step == UpdateStep.BROKEN) {
            TextButton(onSkip, Modifier.align(Alignment.CenterHorizontally), colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text(stringResource(R.string.update_later)) }
        }
    }
}

/** Hands the file to Android's own installer, which asks for confirmation and, the first time, for permission. */
private fun Context.install(apk: File) = startActivity(
    Intent(Intent.ACTION_VIEW)
        .setDataAndType(FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.files", apk), "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
)
