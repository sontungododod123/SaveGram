package com.savegram.app.ui.library

import android.content.Context
import android.graphics.Bitmap
import android.text.format.DateFormat
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.savegram.app.BuildConfig
import com.savegram.app.R
import com.savegram.app.domain.Period
import com.savegram.app.domain.Recap
import com.savegram.app.domain.model.Accent
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.BrandLogoBadge
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.MediaThumb
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.colorField
import com.savegram.app.ui.common.platformIcon
import com.savegram.app.ui.common.shareFile
import com.savegram.app.ui.common.size
import com.savegram.app.ui.common.toast
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.Field
import com.savegram.app.ui.theme.LocalOwnField
import com.savegram.app.ui.theme.field
import com.savegram.app.ui.viewer.pullToClose
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class RecapViewModel @Inject constructor(state: SavedStateHandle, private val downloads: DownloadRepository, private val pages: PageRepository) : ViewModel() {
    private val period = Period(LocalDate.ofEpochDay(state.get<Long>("from")!!), state.get<Boolean>("year")!!)
    val recap = MutableStateFlow<Recap?>(null)
    val pinned = MutableStateFlow(emptyList<PinnedPage>())

    init {
        viewModelScope.launch {
            pinned.value = pages.pages.first()
            recap.value = withContext(Dispatchers.Default) {
                val time = period.millis()
                Recap.of(downloads.savedBetween(time.first, time.last + 1), period, downloads.favourites.first())
            }
        }
    }
}

/** [skeleton] says what is wanted, the phone's language in which order. */
private fun LocalDate.said(skeleton: String): String = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)).format(this)

/** "tháng 11 năm 2026", or only the year. */
fun Period.words(): String = if (year) "${from.year}" else from.said("yMMMM")

private fun number(value: Int): String = NumberFormat.getInstance().format(value)

/** One of the pages: its colour, and what stands on it, told how much of its time has passed. */
private class Leaf(val field: Field, val content: @Composable (part: () -> Float) -> Unit)

/** How long a page stays by itself. */
private const val PAGE_MS = 5_500

private val low: Boolean @Composable get() = LocalConfiguration.current.screenHeightDp < 480
private val large: Boolean @Composable get() = LocalDensity.current.fontScale > 1.3f

/** The files of a month or a year told in a few pages that turn by themselves. A tap turns them faster, a finger that stays stops them. */
@Composable
fun RecapScreen(go: Navigator, vm: RecapViewModel = hiltViewModel()) {
    val recap by vm.recap.collectAsStateWithLifecycle()
    val pinned by vm.pinned.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val own = LocalOwnField.current
    val now = recap ?: return Box(Modifier.fillMaxSize().background(own.base))
    val top = now.pages.first()
    // Two more colours of the app, so that one page can be told from the next.
    val others = remember(own) { listOf(Accent.EMBER, Accent.LAGOON, Accent.PLUM).map { it.field(context) }.filter { it != own } }
    val pages = listOfNotNull(
        Leaf(own) { Cover(now) },
        Leaf(others[0]) { Amount(now, it) },
        Leaf(Brand.field(top.platform, dark = true)) { part -> TopPage(now, pinned.find { it.isOf(top.platform, top.username) }, part) },
        Leaf(own) { Steps(now, it) },
        if (now.hashtags.isEmpty()) null else Leaf(others[1]) { Tags(now, it) },
        Leaf(own) { Summary(now) },
    )
    var at by rememberSaveable { mutableIntStateOf(0) }
    val last = at == pages.lastIndex
    var held by remember { mutableStateOf(false) }
    val clock = remember(at) { Animatable(0f) }
    val readOut = remember { context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true }
    LaunchedEffect(at, held) {
        if (held) return@LaunchedEffect
        // The last one stays, there is something to be done with it. Without animations the time would be over at once, and whoever has the page read out needs longer.
        if (last || readOut || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) {
            clock.snapTo(1f)
        } else {
            clock.animateTo(1f, tween(((1f - clock.value) * PAGE_MS).toInt(), easing = LinearEasing))
            at++
        }
    }
    fun turn(by: Int) {
        at = (at + by).coerceIn(0, pages.lastIndex)
    }
    val next = stringResource(R.string.recap_next)
    val back = stringResource(R.string.recap_back)
    val layer = rememberGraphicsLayer()
    var alpha by remember { mutableFloatStateOf(1f) }

    Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = alpha) }) {
        val leaf = pages[at]
        Box(
            Modifier.fillMaxSize().pullToClose({ alpha = it }, go::back)
                .semantics(mergeDescendants = true) {
                    if (!last) onClick(next) { turn(1); true }
                    customActions = listOf(CustomAccessibilityAction(back) { turn(-1); true })
                }
                .pointerInput(pages.size) {
                    detectTapGestures(
                        onPress = {
                            held = true
                            tryAwaitRelease()
                            held = false
                        },
                        onLongPress = { }, // only looked at longer
                    ) { place -> turn(if (place.x < size.width / 3) -1 else 1) }
                }
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                }
                // Only on the cover is there room beside the words for the mark.
                .then(if (at == 0) Modifier.colorField(leaf.field, place = 0.92f) else Modifier.background(leaf.field.base)),
            Alignment.Center,
        ) {
            Box(Modifier.safeDrawingPadding().padding(start = 24.dp, end = 24.dp, top = 64.dp, bottom = if (last) 104.dp else 24.dp).widthIn(max = if (low) 840.dp else 560.dp).fillMaxSize()) {
                leaf.content { clock.value }
            }
            // On the picture that is handed on this stands where the button is here.
            if (last) Row(
                Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 24.dp).height(56.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically,
            ) {
                BrandLogoBadge(28.dp)
                Text(stringResource(R.string.app_name), color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
        Column(Modifier.safeDrawingPadding().padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                pages.indices.forEach { index ->
                    Spacer(
                        Modifier.weight(1f).height(3.dp).drawBehind {
                            val corner = CornerRadius(size.height / 2)
                            drawRoundRect(Color.White.copy(alpha = 0.35f), cornerRadius = corner)
                            drawRoundRect(Color.White, size = Size(size.width * if (index < at) 1f else if (index == at) clock.value else 0f, size.height), cornerRadius = corner)
                        },
                    )
                }
            }
            IconButton(go::back, Modifier.align(Alignment.End)) { Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White) }
        }
        if (last) Box(Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(24.dp).widthIn(max = 480.dp)) {
            MainButton(stringResource(R.string.recap_share), Icons.Default.Share, {
                scope.launch {
                    try {
                        context.sharePicture(layer.toImageBitmap().asAndroidBitmap(), "SaveGram-${now.period.key}")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        context.toast(R.string.error_unknown)
                    }
                }
            }, color = Color.White, onColor = own.base)
        }
    }
}

private suspend fun Context.sharePicture(picture: Bitmap, name: String) {
    val file = withContext(Dispatchers.IO) {
        File(cacheDir, "recap").apply { mkdirs() }.resolve("$name.png").apply {
            // What was drawn by the graphics chip cannot be read from outside.
            val plain = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture
            outputStream().use { plain.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    shareFile(FileProvider.getUriForFile(this, "${BuildConfig.APPLICATION_ID}.files", file), "image/png")
}

/** What a page says, and what it shows for it: below, or beside it where the window is low. */
@Composable
private fun Halves(say: @Composable ColumnScope.() -> Unit, show: @Composable ColumnScope.() -> Unit) {
    if (low) Row(Modifier.fillMaxSize(), Arrangement.spacedBy(40.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp), content = say)
        Column(Modifier.weight(1.3f), Arrangement.spacedBy(10.dp), content = show)
    } else Column(Modifier.fillMaxSize(), Arrangement.spacedBy(16.dp, Alignment.CenterVertically)) {
        say()
        show()
    }
}

/** Words that come up one line after the other. */
@Composable
private fun Rising(order: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val up = remember { Animatable(0f) }
    LaunchedEffect(Unit) { up.animateTo(1f, tween(480, delayMillis = 90 * order, easing = Motion.settle)) }
    Box(modifier.graphicsLayer { alpha = up.value; translationY = (1f - up.value) * 28.dp.toPx() }) { content() }
}

/** As large as there is room for. */
@Composable
private fun Big(text: String, most: Int = 44, lines: Int = 2) = Text(
    text, Modifier.semantics { heading() }, Color.White, style = MaterialTheme.typography.displaySmall.copy(lineHeight = 1.18.em), maxLines = lines, overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = most.sp),
)

@Composable
private fun Small(text: String) = Text(text, color = Color.White, style = MaterialTheme.typography.titleLarge)

/** A bar that has grown to [share] of its room by the time the page has been there for a moment. */
@Composable
private fun Bar(share: Float, part: () -> Float, modifier: Modifier) = Spacer(
    modifier.drawBehind { drawRoundRect(Color.White, size = Size(size.width * share * (part() * 5f).coerceAtMost(1f), size.height), cornerRadius = CornerRadius(4.dp.toPx())) },
)

@Composable
private fun Cover(recap: Recap) = Column(Modifier.fillMaxSize(), Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
    Rising(0) { Small(stringResource(R.string.recap_hello)) }
    Rising(1) { Big(recap.period.words().replaceFirstChar(Char::uppercase)) }
    Rising(3, Modifier.fillMaxWidth(0.62f)) { Text(stringResource(R.string.recap_private), color = Color.White, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
private fun Amount(recap: Recap, part: () -> Float) = Halves({
    Small(stringResource(R.string.recap_saved))
    // Counts up, quickly at first.
    val shown by remember(recap, part) { derivedStateOf { (recap.files * Motion.settle.transform((part() * 4f).coerceAtMost(1f))).toInt() } }
    Big(number(shown), most = 84, lines = 1)
}) {
    Small(stringResource(R.string.recap_amount, LocalContext.current.size(recap.bytes), recap.pages.size))
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        listOf(
            Triple(MediaType.IMAGE, R.string.filter_photos, Icons.Default.Image), Triple(MediaType.VIDEO, R.string.filter_videos, Icons.Default.Videocam),
            Triple(MediaType.AUDIO, R.string.filter_audio, Icons.Default.MusicNote),
        ).forEach { (type, label, icon) ->
            val count = recap.kinds[type] ?: return@forEach
            Column {
                Icon(icon, null, Modifier.size(22.dp), Color.White)
                Text(number(count), color = Color.White, style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(label), color = Color.White, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun TopPage(recap: Recap, pinned: PinnedPage?, part: () -> Float) {
    val top = recap.pages.first()
    val rest = recap.pages.drop(1).take(if (large && !low) 2 else 4)
    Halves({
        Rising(0) { Small(stringResource(R.string.recap_top)) }
        // Gives way when there is little room.
        Rising(1, Modifier.weight(1f, fill = false)) {
            Avatar(pinned?.avatarUrl, top.username, Modifier.sizeIn(maxWidth = 132.dp, maxHeight = 132.dp).aspectRatio(1f).background(Color.White, CircleShape).padding(4.dp))
        }
        Rising(2) { Big("@${top.username}") }
        Rising(3) { Small(pluralStringResource(R.plurals.files, top.files, top.files)) }
    }) {
        rest.forEachIndexed { index, page ->
            Rising(4 + index) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(platformIcon(page.platform), page.platform.label, Modifier.size(16.dp), Color.White)
                    Text("@${page.username}", Modifier.width(132.dp), Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Bar(page.files / top.files.toFloat(), part, Modifier.weight(1f).height(10.dp))
                    Text(number(page.files), color = Color.White, style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }
}

/** Every month of the year, or every day of the month. */
@Composable
private fun Steps(recap: Recap, part: () -> Float) {
    val year = recap.period.year
    val best = recap.period.from.let { if (year) it.withMonth(recap.best + 1) else it.withDayOfMonth(recap.best + 1) }
    val count = recap.steps[recap.best]
    val most = recap.steps.max().coerceAtLeast(1).toFloat()
    val quiet = Color.White.copy(alpha = 0.45f)
    Halves({
        Rising(0) { Small(stringResource(if (year) R.string.recap_best_month else R.string.recap_best_day)) }
        Rising(1) { Big(best.said(if (year) "MMMM" else "dMMMM").replaceFirstChar(Char::uppercase)) }
        Rising(2) { Small(pluralStringResource(R.plurals.files, count, count)) }
    }) {
        Spacer(
            Modifier.weight(1f, fill = false).fillMaxWidth().height(200.dp).padding(top = 16.dp).drawBehind {
                val gap = 3.dp.toPx()
                val width = (size.width - gap * (recap.steps.size - 1)) / recap.steps.size
                recap.steps.forEachIndexed { index, value ->
                    // One after the other, from left to right.
                    val grown = Motion.settle.transform((part() * 6f - index.toFloat() / recap.steps.size).coerceIn(0f, 1f))
                    val height = (size.height * value / most * grown).coerceAtLeast(3.dp.toPx())
                    drawRoundRect(if (index == recap.best) Color.White else quiet, Offset(index * (width + gap), size.height - height), Size(width, height), CornerRadius(minOf(4.dp.toPx(), width / 2)))
                }
            },
        )
        Row(Modifier.fillMaxWidth()) {
            (if (year) (1..12).toList() else listOf(1, recap.steps.size)).forEachIndexed { index, step ->
                Text(
                    "$step", Modifier.weight(1f), Color.White, style = MaterialTheme.typography.labelMedium,
                    textAlign = if (year) TextAlign.Center else if (index == 0) TextAlign.Start else TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun Tags(recap: Recap, part: () -> Float) = Halves({ Rising(0) { Small(stringResource(R.string.recap_tags)) } }) {
    val most = recap.hashtags.first().second.toFloat()
    recap.hashtags.take((if (low) 4 else 6) - if (large) 2 else 0).forEachIndexed { index, (tag, count) ->
        Rising(1 + index) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(tag, Modifier.weight(1f), Color.White, style = if (index == 0) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(number(count), color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
                Bar(count / most, part, Modifier.fillMaxWidth().height(8.dp))
            }
        }
    }
}

/** What is worth keeping of it, and what is handed on as a picture. */
@Composable
private fun Summary(recap: Recap) {
    val pictures = recap.pictures.take(6).chunked(3).filter { it.size == 3 }
    Halves({
        Big(recap.period.words().replaceFirstChar(Char::uppercase))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            Fact(number(recap.files), stringResource(R.string.recap_files), Modifier.weight(1f))
            Fact(LocalContext.current.size(recap.bytes), stringResource(R.string.info_size), Modifier.weight(1f))
            Fact(number(recap.pages.size), stringResource(R.string.recap_pages), Modifier.weight(1f))
        }
        Text("@${recap.pages.first().username}", color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }) {
        // The whole block gets smaller where there is little room, so that no picture is cut off.
        if (pictures.isNotEmpty()) Column(Modifier.weight(1f, fill = false).aspectRatio(2.4f / pictures.size), Arrangement.spacedBy(4.dp)) {
            pictures.forEach { row ->
                Row(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    row.forEach { MediaThumb(it, MediaType.IMAGE, Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(ThumbCorner)), badged = false) }
                }
            }
        }
    }
}

@Composable
private fun Fact(value: String, label: String, modifier: Modifier) = Column(modifier) {
    Big(value, most = 24, lines = 1)
    Text(label, color = Color.White, style = MaterialTheme.typography.bodySmall)
}
