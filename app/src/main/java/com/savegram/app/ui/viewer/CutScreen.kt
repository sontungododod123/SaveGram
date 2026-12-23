package com.savegram.app.ui.viewer

import android.content.Context
import android.graphics.Bitmap
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.RangeSliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.savegram.app.R
import com.savegram.app.data.download.Frames
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.data.download.isNoSpace
import com.savegram.app.data.log.AppLog
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.MainButton
import com.savegram.app.ui.common.toast
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A part shorter than this is more likely a slip of the finger. */
private const val SHORTEST = 1_000_000L

/**
 * What becomes of [range] when its ends are moved to [from] and [to]. The beginning jumps from one complete picture to the next;
 * neither end can pass the other.
 */
internal fun Frames.fit(range: LongRange, from: Long, to: Long): LongRange {
    val shortest = minOf(SHORTEST, length)
    // Less than a millisecond is what gets lost on the way through the slider, not a movement.
    return if (abs(from - range.first) < 1_000 && abs(to - range.last) < 1_000) range
    else if (abs(from - range.first) > abs(to - range.last)) {
        val start = starts.filter { it <= range.last - shortest }.minByOrNull { abs(it - from) } ?: range.first
        start..range.last
    } else {
        range.first..to.coerceIn((range.first + shortest).coerceAtMost(length), length)
    }
}

@HiltViewModel
class CutViewModel @Inject constructor(state: SavedStateHandle, private val saver: MediaSaver) : ViewModel() {
    val uri = state.get<String>("uri")!!.toUri()

    /** Null until the video has been read. */
    val frames = MutableStateFlow<Frames?>(null)

    /** Small pictures from all over the video, as far as they are there. */
    val strip = MutableStateFlow(List<Bitmap?>(PICTURES) { null })
    val saving = MutableStateFlow(false)

    /** String resource of how it ended; the screen shows it and leaves. */
    val result = MutableStateFlow<Int?>(null)

    init {
        viewModelScope.launch {
            attempt {
                val read = saver.frames(uri)
                check(read.starts.isNotEmpty()) { "no picture to start with" }
                frames.value = read
                saver.pictures(uri, read.length, PICTURES) { index, picture -> strip.update { it.toMutableList().apply { set(index, picture) } } }
            }
        }
    }

    fun save(range: LongRange) {
        val all = frames.value ?: return
        if (saving.value) return
        saving.value = true
        viewModelScope.launch {
            attempt {
                saver.saveCut(uri, all, range.first, range.last)
                result.value = R.string.cut_saved
            }
            saving.value = false
        }
    }

    private suspend fun attempt(block: suspend () -> Unit) = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLog.d("cut", "failed", e)
        result.value = if (isNoSpace(e)) R.string.error_no_space else R.string.cut_failed
    }

    private companion object {
        const val PICTURES = 8
    }
}

/** Keeps one part of a saved video. The video itself stays as it is. */
@OptIn(UnstableApi::class)
@Composable
fun CutScreen(go: Navigator, moving: Boolean, vm: CutViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val frames by vm.frames.collectAsStateWithLifecycle()
    val strip by vm.strip.collectAsStateWithLifecycle()
    val saving by vm.saving.collectAsStateWithLifecycle()
    val result by vm.result.collectAsStateWithLifecycle()
    LaunchedEffect(result) {
        val text = result ?: return@LaunchedEffect
        vm.result.value = null
        context.toast(text)
        go.leave("cut")
    }
    var from by rememberSaveable { mutableLongStateOf(0L) }
    var to by rememberSaveable { mutableLongStateOf(Long.MAX_VALUE) }
    var position by remember { mutableLongStateOf(0L) }
    val player = remember { looping(context, vm.uri.toString()) }
    DisposableEffect(player) { onDispose { player.release() } }
    LifecycleResumeEffect(player) { onPauseOrDispose { player.pause() } }
    LaunchedEffect(player, from, to) {
        while (true) {
            position = player.currentPosition * 1000
            // The player goes round the whole video, so before the part is where it comes from after the end.
            if (player.isPlaying && (position >= to || position < from - 100_000)) player.seekTo(from / 1000)
            delay(33)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(go::back) { Icon(Icons.Default.Close, stringResource(R.string.close), tint = Color.White) }
            Text(stringResource(R.string.cut_title), Modifier.padding(start = 4.dp).semantics { heading() }, Color.White, style = MaterialTheme.typography.titleLarge)
        }
        val picture = @Composable { modifier: Modifier ->
            Box(modifier, contentAlignment = Alignment.Center) {
                if (!moving) AndroidView(
                    { playerView(it).apply { this.player = player } },
                    Modifier.fillMaxSize().clickable(onClickLabel = stringResource(R.string.play_pause)) { if (player.isPlaying) player.pause() else player.play() },
                )
                if (frames == null) CircularProgressIndicator(color = Color.White)
            }
        }
        val controls = @Composable {
            frames?.let { all ->
                val range = maxOf(from, all.starts.first())..minOf(to, all.length)
                CutControls(
                    all, strip, range, { position }, saving,
                    onRange = { new ->
                        player.pause()
                        player.isScrubbingModeEnabled = true
                        player.seekTo((if (new.first != range.first) new.first else new.last - 1) / 1000)
                        from = new.first
                        to = new.last
                    },
                    onDone = {
                        player.isScrubbingModeEnabled = false
                        player.seekTo(from / 1000)
                        player.play()
                    },
                ) { vm.save(range) }
            }
        }
        // One below the other, nothing would be left for the video in a low window.
        if (LocalConfiguration.current.screenHeightDp < 480) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            picture(Modifier.weight(1f).fillMaxHeight())
            Box(Modifier.weight(1f).verticalScroll(rememberScrollState())) { controls() }
        } else {
            picture(Modifier.weight(1f).fillMaxWidth())
            controls()
        }
    }
}

private fun looping(context: Context, uri: String) = ExoPlayer.Builder(context).setAudioAttributes(AudioAttributes.DEFAULT, true).setHandleAudioBecomingNoisy(true).build().apply {
    setMediaItem(MediaItem.fromUri(uri))
    repeatMode = Player.REPEAT_MODE_ONE
    playWhenReady = true
    prepare()
}

@kotlin.OptIn(ExperimentalMaterial3Api::class) // the other OptIn here is the one of Media3
@Composable
internal fun CutControls(
    frames: Frames, strip: List<Bitmap?>, range: LongRange, position: () -> Long, saving: Boolean,
    onRange: (LongRange) -> Unit, onDone: () -> Unit, onSave: () -> Unit,
) {
    val length = frames.length
    val slider = remember(length) { RangeSliderState(range.first / 1000f, range.last / 1000f, trackRange = 0f..length / 1000f) }
    Column(Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(clock(range.first), color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.cut_length, "%.1f".format((range.last - range.first) / 1e6)), Modifier.weight(1f), Color.White.copy(alpha = 0.88f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
            )
            Text(clock(range.last), color = Color.White, style = MaterialTheme.typography.titleMedium)
        }
        RangeSlider(
            slider,
            onValueChange = {
                val new = frames.fit(range, (it.start * 1000).toLong(), (it.endInclusive * 1000).toLong())
                slider.startValue = new.first / 1000f
                slider.endValue = new.last / 1000f
                if (new != range) onRange(new)
            },
            modifier = Modifier.fillMaxWidth(), enabled = !saving, onValueChangeFinished = onDone,
            startThumb = { Handle() }, endThumb = { Handle() },
            track = {
                Row(
                    Modifier.fillMaxWidth().height(STRIP).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.12f)).drawWithContent {
                        drawContent()
                        val start = size.width * range.first / length
                        val end = size.width * range.last / length
                        drawRect(Color.Black.copy(alpha = 0.7f), size = Size(start, size.height))
                        drawRect(Color.Black.copy(alpha = 0.7f), Offset(end, 0f), Size(size.width - end, size.height))
                        val line = 3.dp.toPx()
                        drawRect(Color.White, Offset(start, 0f), Size(end - start, line))
                        drawRect(Color.White, Offset(start, size.height - line), Size(end - start, line))
                        drawRect(Color.White, Offset((size.width * position() / length).coerceIn(start, end) - line / 2, 0f), Size(line, size.height))
                    },
                ) {
                    strip.forEach { picture ->
                        Box(Modifier.weight(1f).fillMaxHeight()) {
                            if (picture != null) Image(remember(picture) { picture.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                }
            },
        )
        Text(
            stringResource(if (frames.starts.size > 1) R.string.cut_hint else R.string.cut_hint_end),
            color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall,
        )
        MainButton(
            stringResource(if (saving) R.string.cut_saving else R.string.cut_save), Icons.Default.ContentCut, onSave, enabled = !saving,
            color = Color.White, onColor = Color.Black,
        )
    }
}

private val STRIP = 64.dp

@Composable
private fun Handle() = Box(Modifier.size(18.dp, STRIP).clip(RoundedCornerShape(6.dp)).background(Color.White), contentAlignment = Alignment.Center) {
    Box(Modifier.size(3.dp, 22.dp).clip(RoundedCornerShape(2.dp)).background(Color.Black.copy(alpha = 0.5f)))
}

/** Minutes, seconds and tenths. */
private fun clock(micros: Long): String {
    val tenths = (micros + 50_000) / 100_000
    return "%d:%04.1f".format(tenths / 600, tenths % 600 / 10f)
}
