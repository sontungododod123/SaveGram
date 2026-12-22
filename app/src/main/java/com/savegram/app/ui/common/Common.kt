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
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import coil3.compose.AsyncImage
import com.savegram.app.R
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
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
        ErrorKind.STORAGE -> R.string.error_storage
        ErrorKind.NO_AUDIO -> R.string.error_no_audio
        ErrorKind.PARSE -> R.string.error_parse
        ErrorKind.UNKNOWN -> R.string.error_unknown
    }

fun platformIcon(platform: Platform): ImageVector = when (platform) {
    Platform.TIKTOK -> Icons.Default.MusicNote
    Platform.INSTAGRAM -> Icons.Default.PhotoCamera
    Platform.FACEBOOK -> Icons.Default.Public
}

@Composable
fun BrandLogoBadge(size: Dp = 44.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size)
            .clip(RoundedCornerShape(size * 0.3f))
            .background(Brand.gradient),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Download, null, Modifier.size(size * 0.56f), tint = Color.White)
    }
}

@Composable
fun PlatformPill(platform: Platform, modifier: Modifier = Modifier) {
    val accent = Brand.platformColor(platform, MaterialTheme.colorScheme.isDark)
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = accent.copy(alpha = 0.12f),
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(platformIcon(platform), null, Modifier.size(13.dp), tint = accent)
            Text(platform.label, style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, shape = CircleShape, color = color.copy(alpha = 0.14f)) {
        Text(
            text,
            Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
fun ErrorView(
    kind: ErrorKind,
    modifier: Modifier = Modifier,
    retryAt: Long = 0,
    onRetry: (() -> Unit)? = null,
    onLogin: (() -> Unit)? = null,
) {
    Surface(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.ErrorOutline, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.error)
            }
            Text(stringResource(kind.text), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
            if (retryAt > 0) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surface) {
                    Countdown(retryAt, Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
                }
            }
            if ((onRetry != null && kind != ErrorKind.PRIVATE) || (onLogin != null && kind == ErrorKind.LOGIN_REQUIRED)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (onRetry != null && kind != ErrorKind.PRIVATE) {
                        OutlinedButton(onRetry, shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.retry)) }
                    }
                    if (onLogin != null && kind == ErrorKind.LOGIN_REQUIRED) {
                        Button(onLogin, shape = RoundedCornerShape(12.dp)) { Text(stringResource(R.string.login)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Countdown(until: Long, modifier: Modifier = Modifier) {
    val left by produceState(minutesLeft(until), until) {
        while (value > 0) {
            delay(1_000)
            value = minutesLeft(until)
        }
    }
    Text(
        if (left > 0) pluralStringResource(R.plurals.retry_in, left, left) else stringResource(R.string.retry_now),
        modifier = modifier,
        fontWeight = FontWeight.SemiBold,
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center,
    )
}

private fun minutesLeft(until: Long): Int = ((until - System.currentTimeMillis()).coerceAtLeast(0) + 59_999).toInt() / 60_000

@Composable
fun EmptyView(
    @StringRes text: Int,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.Inbox,
    @StringRes subtitle: Int? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f))
        }
        Text(
            stringResource(text),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (subtitle != null) {
            Text(
                stringResource(subtitle),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            )
        }
    }
}

/** One line that gets smaller rather than being cut off, for labels whose place cannot grow with the text size. */
@Composable
fun FittingText(text: String) {
    val style = LocalTextStyle.current
    Text(text, maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp))
}

@Composable
fun BackButton(onClick: () -> Unit) = IconButton(onClick) {
    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
}

/** Placeholder with a light passing over it while content loads. The position is read while drawing, so nothing recomposes. */
fun Modifier.skeleton(shape: Shape = RoundedCornerShape(10.dp)): Modifier = composed {
    val position = rememberInfiniteTransition(label = "skeleton").animateFloat(
        -1f, 2f, Motion.shimmer, label = "light",
    )
    val base = MaterialTheme.colorScheme.surfaceContainerHigh
    val light = lerp(base, MaterialTheme.colorScheme.surfaceContainerLowest, 0.45f)
    clip(shape).drawBehind {
        val x = size.width * position.value
        drawRect(Brush.linearGradient(listOf(base, light, base), Offset(x, 0f), Offset(x + size.width * 0.85f, size.height)))
    }
}

/** Thumbnail with a badge telling what it is. [model] may be a URL or a gallery URI; videos show their first frame. */
@Composable
fun MediaThumb(model: Any?, type: MediaType, modifier: Modifier = Modifier, badge: String? = null, many: Boolean = false) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (type == MediaType.AUDIO) {
            Box(
                Modifier.matchParentSize().background(
                    Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ),
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.MusicNote, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        } else {
            // Addresses of pictures expire and files get deleted. An empty square would look like it was still loading.
            var failed by remember(model) { mutableStateOf(false) }
            if (failed) {
                Icon(
                    if (type == MediaType.VIDEO) Icons.Default.Videocam else Icons.Default.Image, null,
                    Modifier.size(28.dp), tint = MaterialTheme.colorScheme.outline,
                )
            }
            AsyncImage(model, null, Modifier.matchParentSize(), onError = { failed = true }, contentScale = ContentScale.Crop)
        }
        val icon = if (many) Icons.Default.CollectionsBookmark else if (type == MediaType.VIDEO) Icons.Default.PlayArrow else null
        if (icon != null || badge != null) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.62f)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (icon != null) Icon(icon, null, Modifier.size(13.dp), tint = Color.White)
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

/** The unit stays on the line of its number. */
fun Context.size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes).replace(' ', '\u00A0')

fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

fun Context.toast(@StringRes text: Int) = toast(getString(text))

fun Context.toastQueued(count: Int) =
    if (count == 0) toast(R.string.already_queued) else toast(resources.getQuantityString(R.plurals.queued, count, count))

fun Context.copy(text: String) {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("SaveGram", text))
    // Android 13+ shows its own confirmation.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast(R.string.copied)
}

fun Context.openLink(url: String) {
    val uri = url.toUri()
    if (uri.scheme?.lowercase() != "https") return
    try {
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: ActivityNotFoundException) {
        toast(R.string.no_app)
    }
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
