package com.savegram.app.ui.changes

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.HistoryToggleOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.savegram.app.R
import com.savegram.app.data.words
import com.savegram.app.domain.model.ChangeKind
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.PartTitle
import com.savegram.app.ui.common.ThumbCorner
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.history.day
import com.savegram.app.ui.history.name
import com.savegram.app.ui.theme.Brand
import com.savegram.app.ui.theme.isDark
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One entry of the list: a single change, or the posts or stories that were found in the same look. */
class Told(val changes: List<PageChange>) {
    val first get() = changes[0]
}

internal fun told(changes: List<PageChange>): List<Told> = changes.groupBy {
    val one = if (it.kind == ChangeKind.POST || it.kind == ChangeKind.STORY) it.at else -it.id
    Triple(it.platform to it.username.lowercase(), it.kind, one)
}.values.map(::Told)

@HiltViewModel
class ChangesViewModel @Inject constructor(private val pages: PageRepository) : ViewModel() {
    /** Null until it has been read. */
    val told = pages.changes.map(::told).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val pictures = pages.pages.map { list -> list.associate { (it.platform to it.username.lowercase()) to it.avatarUrl } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** What was new when the screen opened. Being here means having seen it, but it stays marked until the screen closes. */
    var new by mutableStateOf<Set<Long>>(emptySet())
        private set

    init {
        viewModelScope.launch {
            new = pages.changes.first().filterNot { it.seen }.mapTo(mutableSetOf()) { it.id }
            pages.seeChanges()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangesScreen(go: Navigator, vm: ChangesViewModel = hiltViewModel()) {
    val told by vm.told.collectAsStateWithLifecycle()
    val pictures by vm.pictures.collectAsStateWithLifecycle()
    val entrance = rememberEntrance()
    val days = remember(told) { told.orEmpty().groupBy { day(it.first.at) } }
    Scaffold(topBar = { TopAppBar({ Text(stringResource(R.string.changes), style = MaterialTheme.typography.titleLarge) }, navigationIcon = { BackButton(go::back) }) }) { padding ->
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (told?.isEmpty() == true) item { EmptyView(R.string.changes_empty, icon = Icons.Outlined.Notifications, subtitle = R.string.changes_empty_hint) }
            var before = 0
            days.forEach { (day, list) ->
                val first = before
                before += list.size
                item(day.toString()) { PartTitle(name(day)) }
                itemsIndexed(list, key = { _, it -> it.first.id }) { index, entry ->
                    val change = entry.first
                    Entry(
                        entry, pictures[change.platform to change.username.lowercase()], entry.changes.any { it.id in vm.new },
                        Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, first + index),
                    ) {
                        if (change.kind == ChangeKind.STORY && change.platform == Platform.INSTAGRAM) go.stories(change.username) else go.profile(change.platform, change.username)
                    }
                }
            }
        }
    }
}

private val ChangeKind.icon: ImageVector
    get() = when (this) {
        ChangeKind.POST -> Icons.Default.GridOn
        ChangeKind.STORY -> Icons.Default.HistoryToggleOff
        ChangeKind.HIGHLIGHT, ChangeKind.HIGHLIGHT_TITLE -> Icons.Default.Star
        ChangeKind.CAPTION, ChangeKind.BIO, ChangeKind.NAME -> Icons.Default.Edit
        ChangeKind.PICTURE -> Icons.Default.AccountCircle
    }

@Composable
private fun Entry(told: Told, avatar: String?, new: Boolean, modifier: Modifier, onOpen: () -> Unit) {
    val context = LocalContext.current
    val change = told.first
    val dark = MaterialTheme.colorScheme.isDark
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(MaterialTheme.shapes.large)
            .then(if (new) Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)) else Modifier).pressable(onClick = onOpen).padding(10.dp),
        Arrangement.spacedBy(14.dp),
    ) {
        Box {
            Avatar(avatar, change.username, Modifier.size(52.dp))
            Box(
                Modifier.align(Alignment.BottomEnd).background(MaterialTheme.colorScheme.surface, CircleShape).padding(2.dp)
                    .background(Brand.field(change.platform, dark).base, CircleShape).padding(4.dp),
            ) { Icon(change.kind.icon, null, Modifier.size(13.dp), Color.White) }
        }
        Column(Modifier.weight(1f).padding(vertical = 2.dp), Arrangement.spacedBy(3.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("@${change.username}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(ago(change.at), Modifier.widthIn(max = 130.dp), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
            Text(title(context, told), style = MaterialTheme.typography.bodyMedium)
            when (change.kind) {
                ChangeKind.POST -> Pictures(told.changes)
                ChangeKind.STORY -> Unit
                ChangeKind.PICTURE -> AsyncImage(change.picture, null, Modifier.padding(top = 6.dp).size(96.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                ChangeKind.HIGHLIGHT -> Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Avatar(change.picture, change.after, Modifier.size(44.dp))
                    Text(change.after, style = MaterialTheme.typography.titleSmall)
                }
                else -> Words(change.before, change.after)
            }
        }
    }
}

private fun title(context: Context, told: Told) = context.words(told.first.kind, told.changes.size).replaceFirstChar(Char::uppercase)

/** "3 hours ago", in the language of the phone. */
@Composable
internal fun ago(millis: Long): String = remember(millis) { DateUtils.getRelativeTimeSpanString(millis, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString() }

@Composable
private fun Pictures(changes: List<PageChange>) = Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(4.dp)) {
    changes.take(4).forEach { AsyncImage(it.picture, null, Modifier.weight(1f, fill = false).widthIn(max = 84.dp).aspectRatio(0.8f).clip(RoundedCornerShape(ThumbCorner)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentScale = ContentScale.Crop) }
}

/** The text before and after, with the words that make the difference. */
@Composable
private fun Words(before: String, after: String) {
    val (gone, come) = remember(before, after) { difference(before, after) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val struck = SpanStyle(MaterialTheme.colorScheme.error, textDecoration = TextDecoration.LineThrough)
    val added = SpanStyle(MaterialTheme.colorScheme.onTertiaryContainer, fontWeight = FontWeight.Bold, background = MaterialTheme.colorScheme.tertiaryContainer)
    Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(6.dp)) {
        Text(marked(gone, struck), color = quiet, style = MaterialTheme.typography.bodySmall, maxLines = 6, overflow = TextOverflow.Ellipsis)
        Text(marked(come, added), style = MaterialTheme.typography.bodyMedium, maxLines = 8, overflow = TextOverflow.Ellipsis)
    }
}

private fun marked(words: List<Pair<String, Boolean>>, style: SpanStyle): AnnotatedString = buildAnnotatedString {
    words.forEachIndexed { index, (word, different) ->
        if (index > 0) append(' ')
        if (different) withStyle(style) { append(word) } else append(word)
    }
}

/** The words of both texts, each with whether the other one does not have it in this place. */
internal fun difference(before: String, after: String): Pair<List<Pair<String, Boolean>>, List<Pair<String, Boolean>>> {
    fun words(text: String) = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(MAX_WORDS)
    val old = words(before)
    val new = words(after)
    // The longest row of words that both have.
    val common = Array(old.size + 1) { IntArray(new.size + 1) }
    for (i in old.indices.reversed()) for (j in new.indices.reversed()) {
        common[i][j] = if (old[i] == new[j]) common[i + 1][j + 1] + 1 else maxOf(common[i + 1][j], common[i][j + 1])
    }
    val gone = BooleanArray(old.size) { true }
    val come = BooleanArray(new.size) { true }
    var i = 0
    var j = 0
    while (i < old.size && j < new.size) {
        if (old[i] == new[j]) {
            gone[i++] = false
            come[j++] = false
        } else if (common[i + 1][j] >= common[i][j + 1]) i++ else j++
    }
    return old.zip(gone.toList()) to new.zip(come.toList())
}

private const val MAX_WORDS = 400
