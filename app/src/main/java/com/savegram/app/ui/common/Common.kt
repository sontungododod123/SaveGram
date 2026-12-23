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
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.savegram.app.R
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.LOGIN_HELPS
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
        ErrorKind.LOGGED_OUT -> R.string.error_logged_out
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
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(Brand.icon.base),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.Download, null, Modifier.size(size * 0.56f), tint = Color.White)
    }
}

/** The next step of a screen. There is one of these, everything else is quieter. */
@Composable
fun MainButton(
    text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary, onColor: Color = MaterialTheme.colorScheme.onPrimary,
) = Button(
    onClick, modifier.fillMaxWidth().heightIn(min = 56.dp), enabled, CircleShape,
    ButtonDefaults.buttonColors(color, onColor),
) {
    Icon(icon, null, Modifier.size(22.dp))
    Text(text, Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun QuietButton(text: String, icon: ImageVector?, onClick: () -> Unit, modifier: Modifier = Modifier) = FilledTonalButton(
    onClick, modifier.heightIn(min = 44.dp), shape = CircleShape, contentPadding = PaddingValues(horizontal = 16.dp),
) {
    if (icon != null) Icon(icon, null, Modifier.padding(end = 8.dp).size(18.dp))
    Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** For what to look for. With [onClose] the field was opened for that and goes away again, so it is ready to be written in. */
@Composable
fun SearchField(text: String, onText: (String) -> Unit, hint: String, modifier: Modifier = Modifier, onClose: (() -> Unit)? = null) {
    val focus = remember { FocusRequester() }
    // Whoever comes back to a search that is under way wants to see what was found, not the keyboard.
    LaunchedEffect(Unit) { if (onClose != null && text.isEmpty()) focus.requestFocus() }
    TextField(
        text, onText, modifier.fillMaxWidth().focusRequester(focus), singleLine = true, shape = CircleShape,
        leadingIcon = { Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingIcon = {
            AnimatedVisibility(onClose != null || text.isNotEmpty(), enter = Motion.iconIn, exit = Motion.iconOut) {
                IconButton({ if (onClose != null) onClose() else onText("") }) { Icon(Icons.Default.Clear, stringResource(R.string.clear)) }
            }
        },
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.secondaryContainer, unfocusedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** One of several filters. The chosen one is as dark as the text, so it is found without comparing tints. */
@Composable
fun Pick(selected: Boolean, text: String, icon: ImageVector? = null, onClick: () -> Unit) = FilterChip(
    selected, onClick, { Text(text) },
    leadingIcon = icon?.let { { Icon(it, null, Modifier.size(16.dp)) } },
    shape = CircleShape,
    colors = FilterChipDefaults.filterChipColors(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        labelColor = MaterialTheme.colorScheme.onSurface,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        selectedContainerColor = MaterialTheme.colorScheme.secondary,
        selectedLabelColor = MaterialTheme.colorScheme.onSecondary,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondary,
    ),
    border = null,
)

/** Heading of a part of a screen. [note] says more about it, [action] is what can be done with all of it. */
@Composable
fun PartTitle(text: String, modifier: Modifier = Modifier, note: String? = null, noteColor: Color = MaterialTheme.colorScheme.onSurfaceVariant, action: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 6.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = noteColor)
        }
        action()
    }
}

/** The picture of a page, or its first letter. Such addresses expire; the part before the "?" stays, so a picture seen once is found again. */
@Composable
fun Avatar(url: String?, name: String, modifier: Modifier = Modifier, label: String? = null) {
    val context = LocalContext.current
    Box(modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        Text(name.firstOrNull()?.uppercase() ?: "@", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        AsyncImage(
            remember(url) { url?.substringBefore('?')?.let { ImageRequest.Builder(context).data(url).diskCacheKey(it).memoryCacheKey(it).build() } },
            label, Modifier.matchParentSize(), contentScale = ContentScale.Crop,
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
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.ErrorOutline, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.error)
                Text(stringResource(kind.text), style = MaterialTheme.typography.bodyMedium)
            }
            if (retryAt > 0) Countdown(retryAt, Modifier.padding(start = 36.dp))
            val login = onLogin.takeIf { kind in LOGIN_HELPS }
            if ((onRetry != null && kind != ErrorKind.PRIVATE) || login != null) {
                FlowRow(Modifier.padding(start = 36.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (login != null) {
                        Button(login, colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.login)) }
                    }
                    if (onRetry != null && kind != ErrorKind.PRIVATE) {
                        TextButton(onRetry, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer)) { Text(stringResource(R.string.retry)) }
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
        style = MaterialTheme.typography.labelLarge,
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
    Column(modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
        Text(stringResource(text), style = MaterialTheme.typography.titleLarge)
        if (subtitle != null) Text(stringResource(subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

/**
 * Dark symbols in Android's bars where [top] and [bottom] say so, light ones otherwise. Without this they follow the theme,
 * which is wrong on coloured and black blocks.
 */
@Composable
fun BarSymbols(top: Boolean, bottom: Boolean) {
    val view = LocalView.current
    val window = LocalActivity.current?.window
    val dark = MaterialTheme.colorScheme.isDark
    DisposableEffect(window, dark, top, bottom) {
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = top
        bars?.isAppearanceLightNavigationBars = bottom
        onDispose {
            bars?.isAppearanceLightStatusBars = !dark
            bars?.isAppearanceLightNavigationBars = !dark
        }
    }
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
fun MediaThumb(model: Any?, type: MediaType, modifier: Modifier = Modifier, badge: String? = null, many: Boolean = false, badged: Boolean = true) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (type == MediaType.AUDIO) {
            Icon(Icons.Default.MusicNote, null, Modifier.size(32.dp), tint = Brand.typeColor(type, MaterialTheme.colorScheme.isDark))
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
        if (badged && (icon != null || badge != null)) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.7f)).padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (icon != null) Icon(icon, null, Modifier.size(13.dp), tint = Color.White)
                if (badge != null) Text(badge, color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Whether what the app deletes can be brought back: Android has a trash from version 11 on. */
val canTakeBack: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

@Composable
fun ConfirmDelete(count: Int, bytes: Long, forgiving: Boolean, onClose: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(pluralStringResource(R.plurals.delete_title, count, count)) },
        text = { Text(stringResource(if (forgiving) R.string.delete_text_back else R.string.delete_text, context.size(bytes))) },
        confirmButton = {
            TextButton({ onClose(); onDelete() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Text(stringResource(R.string.delete))
            }
        },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

fun duration(seconds: Int): String? =
    if (seconds <= 0) null else if (seconds < 3600) "%d:%02d".format(seconds / 60, seconds % 60)
    else "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60)

fun date(epochSeconds: Long): String? = if (epochSeconds <= 0) null else
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()))

/** Hours and minutes, the way the phone writes them. */
fun Context.clock(millis: Long): String = android.text.format.DateFormat.getTimeFormat(this).format(java.util.Date(millis))

/** The unit stays on the line of its number. */
fun Context.size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes).replace(' ', '\u00A0')

fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

fun Context.toast(@StringRes text: Int) = toast(getString(text))

fun Context.toastQueued(count: Int) =
    if (count == 0) toast(R.string.already_queued) else toast(resources.getQuantityString(R.plurals.queued, count, count))

/** What was copied last, as text. Android only gives it to the app in front, and tells the person each time. */
fun Context.clipText(): String =
    getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()

/** Links that were copied somewhere else. Android announces every look at the clipboard, so each copy is looked at once. */
object ClipReader {
    private var seenAt = 0L

    /** The links in what was copied since the last look. */
    fun fresh(context: Context): List<String> {
        val copiedAt = context.getSystemService(ClipboardManager::class.java).primaryClipDescription?.timestamp
        return if (copiedAt == null || copiedAt == seenAt) emptyList() else links(context)
    }

    fun links(context: Context): List<String> {
        seenAt = context.getSystemService(ClipboardManager::class.java).primaryClipDescription?.timestamp ?: 0
        return LinkParser.findLinks(context.clipText())
    }
}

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

fun shareIntent(uri: Uri, mime: String): Intent =
    Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

fun Context.shareFile(uri: Uri, mime: String) = startActivity(Intent.createChooser(shareIntent(uri, mime), null))

/** Android refuses requests that are too long, and other apps rarely take more. */
const val MAX_SHARED = 100

fun Context.shareFiles(files: List<Pair<Uri, String>>) {
    files.singleOrNull()?.let { (uri, mime) -> return shareFile(uri, mime) }
    val kinds = files.map { (_, mime) -> mime.substringBefore('/') }.distinct()
    val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType(kinds.singleOrNull()?.let { "$it/*" } ?: "*/*")
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, files.mapTo(ArrayList()) { it.first }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(send, null))
}

/** Copies what belongs to a post, as most apps leave out the words that come with a file, and then hands the [files] on. */
fun Context.repost(files: List<Pair<Uri, String>>, caption: String, author: String) {
    copy(listOf(caption, getString(R.string.repost_credit, author)).filter { it.isNotBlank() }.joinToString("\n\n"))
    toast(R.string.repost_done)
    shareFiles(files)
}

fun Context.editElsewhere(uri: Uri, mime: String) {
    val edit = Intent(Intent.ACTION_EDIT).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    startActivity(Intent.createChooser(edit, null))
}

/** Lets the person choose which app makes the picture the wallpaper. */
fun Context.setAsWallpaper(uri: Uri, mime: String) {
    val attach = Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(uri, mime).putExtra("mimeType", mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    startActivity(Intent.createChooser(attach, null))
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
