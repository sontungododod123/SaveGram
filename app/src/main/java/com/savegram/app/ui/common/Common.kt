package com.savegram.app.ui.common

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import com.savegram.app.R
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaType
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.delay

@get:StringRes
val ErrorKind.text: Int
    get() = when (this) {
        ErrorKind.BAD_LINK -> R.string.error_bad_link
        ErrorKind.DELETED -> R.string.error_deleted
        ErrorKind.PRIVATE -> R.string.error_private
        ErrorKind.LOGIN_REQUIRED -> R.string.error_login
        ErrorKind.RATE_LIMITED -> R.string.error_rate_limited
        ErrorKind.CHECKPOINT -> R.string.error_checkpoint
        ErrorKind.VERIFY -> R.string.error_verify
        ErrorKind.ACCOUNT_OFF -> R.string.error_account_off
        ErrorKind.NETWORK -> R.string.error_network
        ErrorKind.NO_SPACE -> R.string.error_no_space
        ErrorKind.NO_AUDIO -> R.string.error_no_audio
        ErrorKind.PARSE -> R.string.error_parse
        ErrorKind.UNKNOWN -> R.string.error_unknown
    }

@Composable
fun ErrorView(
    kind: ErrorKind, modifier: Modifier = Modifier, retryAt: Long = 0, onRetry: (() -> Unit)? = null, onLogin: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Default.ErrorOutline, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.error)
        Text(stringResource(kind.text), textAlign = TextAlign.Center)
        if (retryAt > 0) Countdown(retryAt)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onRetry != null && kind != ErrorKind.PRIVATE) OutlinedButton(onRetry) { Text(stringResource(R.string.retry)) }
            if (onLogin != null && kind == ErrorKind.LOGIN_REQUIRED) Button(onLogin) { Text(stringResource(R.string.login)) }
        }
    }
}

@Composable
private fun Countdown(until: Long) {
    val left by produceState(minutesLeft(until), until) {
        while (value > 0) {
            delay(1_000)
            value = minutesLeft(until)
        }
    }
    Text(
        if (left > 0) pluralStringResource(R.plurals.retry_in, left, left) else stringResource(R.string.retry_now),
        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
    )
}

private fun minutesLeft(until: Long): Int = ((until - System.currentTimeMillis()).coerceAtLeast(0) + 59_999).toInt() / 60_000

@Composable
fun EmptyView(@StringRes text: Int, modifier: Modifier = Modifier) {
    Text(
        stringResource(text), modifier.fillMaxWidth().padding(32.dp), textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun BackButton(onClick: () -> Unit) = IconButton(onClick) {
    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
}

/** Placeholder with a light passing over it while content loads. The position is read while drawing, so nothing recomposes. */
fun Modifier.skeleton(): Modifier = composed {
    val position = rememberInfiniteTransition(label = "skeleton").animateFloat(
        -1f, 2f, infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "light",
    )
    val base = MaterialTheme.colorScheme.surfaceVariant
    val light = lerp(base, MaterialTheme.colorScheme.onSurfaceVariant, 0.18f)
    clip(RoundedCornerShape(6.dp)).drawBehind {
        val x = size.width * position.value
        drawRect(Brush.linearGradient(listOf(base, light, base), Offset(x, 0f), Offset(x + size.width, size.height)))
    }
}

/** Thumbnail with a badge telling what it is. [model] may be a URL or a gallery URI; videos show their first frame. */
@Composable
fun MediaThumb(model: Any?, type: MediaType, modifier: Modifier = Modifier, badge: String? = null, many: Boolean = false) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        if (type == MediaType.AUDIO) {
            Icon(Icons.Default.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            AsyncImage(model, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        val icon = if (many) Icons.Default.CollectionsBookmark else if (type == MediaType.VIDEO) Icons.Default.PlayArrow else null
        if (icon != null || badge != null) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = Color.White)
                if (badge != null) Text(badge, color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

fun duration(seconds: Int): String? =
    if (seconds <= 0) null else if (seconds < 3600) "%d:%02d".format(seconds / 60, seconds % 60)
    else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)

fun date(epochSeconds: Long): String? = if (epochSeconds <= 0) null else
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()))

fun Context.size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

fun Context.toast(@StringRes text: Int) = toast(getString(text))

fun Context.toastQueued(count: Int) = toast(resources.getQuantityString(R.plurals.queued, count, count))

fun Context.copy(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SaveGram", text))
    // Android 13+ shows its own confirmation.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast(R.string.copied)
}

fun Context.openLink(url: String) = try {
    startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
} catch (_: ActivityNotFoundException) {
    toast(R.string.no_app)
}

fun Context.shareFile(uri: Uri, mime: String) {
    val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(send, null))
}

/**
 * Runs an action after asking for what downloading needs: storage before Android 10, notifications from Android 13 on.
 * Refusing notifications does not stop the download, refusing storage does.
 */
@Composable
fun rememberDownloadGate(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val action = pending
        pending = null
        if (granted || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) action?.invoke()
        else context.toast(R.string.storage_denied)
    }
    return { action ->
        val permission = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> Manifest.permission.POST_NOTIFICATIONS
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> Manifest.permission.WRITE_EXTERNAL_STORAGE
            else -> null
        }
        if (permission == null || ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
            action()
        } else {
            pending = action
            launcher.launch(permission)
        }
    }
}
