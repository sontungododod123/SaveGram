package com.savegram.app.ui.social

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.PeopleAlt
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.savegram.app.R
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.Person
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Profile
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SocialRepository
import com.savegram.app.ui.Navigator
import com.savegram.app.ui.common.Avatar
import com.savegram.app.ui.common.BackButton
import com.savegram.app.ui.common.EmptyView
import com.savegram.app.ui.common.ErrorView
import com.savegram.app.ui.common.Motion
import com.savegram.app.ui.common.Pick
import com.savegram.app.ui.common.QuietButton
import com.savegram.app.ui.common.SearchField
import com.savegram.app.ui.common.arriving
import com.savegram.app.ui.common.pressable
import com.savegram.app.ui.common.rememberEntrance
import com.savegram.app.ui.common.skeleton
import com.savegram.app.ui.common.toast
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One of the lists that can be asked for: all of them, or those Instagram finds for [query]. */
data class Asked(val followers: Boolean, val query: String = "")

data class People(val people: List<Person> = emptyList(), val cursor: String? = null, val loading: Boolean = false, val end: Boolean = false, val problem: AppException? = null)

@HiltViewModel
class PeopleViewModel @Inject constructor(state: SavedStateHandle, private val social: SocialRepository, private val pages: PageRepository) : ViewModel() {
    val lists = mutableStateMapOf<Asked, People>()
    var asked by mutableStateOf(Asked(state["followers"] ?: false))
        private set

    /** What is being typed. It only filters those that are here already; every question to Instagram costs a request. */
    var text by mutableStateOf("")
        private set
    val pinned = pages.pages.map { list -> list.filter { it.platform == Platform.INSTAGRAM }.mapTo(mutableSetOf()) { it.username.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** Set when there is no room for another pinned page; the screen says so and sets it back. */
    val full = MutableStateFlow(false)

    init { more() }

    fun show(followers: Boolean) = open(asked.copy(followers = followers))
    fun type(new: String) {
        text = new
        if (asked.query.isNotEmpty() && asked.query != new.trim()) open(asked.copy(query = ""))
    }

    fun search() = open(asked.copy(query = text.trim()))

    private fun open(to: Asked) {
        asked = to
        if (lists[to] == null) more()
    }

    fun more(again: Boolean = false) {
        val what = asked
        val now = lists[what] ?: People()
        if (now.loading || now.end || (now.problem != null && !again)) return
        lists[what] = now.copy(loading = true, problem = null)
        viewModelScope.launch {
            lists[what] = try {
                val page = social.people(what.followers, what.query, now.cursor)
                val all = (now.people + page.people).distinctBy { it.id }
                // The same people again would go on for ever.
                People(all, page.nextCursor, end = page.nextCursor == null || all.size == now.people.size)
            } catch (e: AppException) {
                now.copy(loading = false, problem = e)
            }
        }
    }

    fun togglePin(person: Person) {
        viewModelScope.launch {
            if (person.username.lowercase() in pinned.value) pages.unpin(Platform.INSTAGRAM, person.username)
            else full.value = !pages.pin(person.username, Profile(Platform.INSTAGRAM, person.id, person.username, person.fullName, "", person.avatarUrl, -1, -1, -1, person.isPrivate), null)
        }
    }
}

/** Whom the logged-in person follows, and who follows them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(go: Navigator, vm: PeopleViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val pinned by vm.pinned.collectAsStateWithLifecycle()
    val full by vm.full.collectAsStateWithLifecycle()
    LaunchedEffect(full) {
        if (full) context.toast(resources.getString(R.string.pins_full, PinnedPage.MAX))
        vm.full.value = false
    }
    LaunchedEffect(Unit) {
        // Back from the login.
        if (go.loggedIn == Platform.INSTAGRAM) {
            go.loggedIn = null
            vm.more(again = true)
        }
    }
    val asked = vm.asked
    val state = vm.lists[asked] ?: People()
    val text = vm.text.trim()
    val shown = remember(state.people, text, asked) {
        if (asked.query.isNotEmpty() || text.isEmpty()) state.people else state.people.filter { it.username.contains(text, ignoreCase = true) || it.fullName.contains(text, ignoreCase = true) }
    }
    val list = rememberLazyListState()
    val entrance = rememberEntrance()
    LaunchedEffect(asked) { list.scrollToItem(0) }
    val near by remember { derivedStateOf { list.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: 0) >= totalItemsCount - 8 } } }
    // While somebody filters, the end is always near.
    LaunchedEffect(near, state.people.size, text.isEmpty()) { if (near && state.people.isNotEmpty() && (text.isEmpty() || asked.query.isNotEmpty())) vm.more() }

    Scaffold(topBar = { TopAppBar({ Text(stringResource(if (asked.followers) R.string.stat_followers else R.string.stat_following), style = MaterialTheme.typography.titleLarge) }, navigationIcon = { BackButton(go::back) }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(6.dp)) {
                SearchField(vm.text, vm::type, stringResource(R.string.people_search))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pick(!asked.followers, stringResource(R.string.stat_following)) { vm.show(false) }
                    Pick(asked.followers, stringResource(R.string.stat_followers)) { vm.show(true) }
                }
            }
            LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(top = 6.dp, bottom = 32.dp)) {
                itemsIndexed(shown, key = { _, it -> it.id }) { index, person ->
                    PersonRow(person, person.username.lowercase() in pinned, Modifier.animateItem(Motion.rowIn, Motion.rowMove, Motion.rowOut).arriving(entrance, index), { vm.togglePin(person) }) {
                        go.profile(Platform.INSTAGRAM, person.username)
                    }
                }
                if (state.loading) items(if (state.people.isEmpty()) 8 else 2) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Box(Modifier.size(52.dp).skeleton(CircleShape))
                        Box(Modifier.size(170.dp, 18.dp).skeleton())
                    }
                }
                state.problem?.let { e ->
                    item("problem") { ErrorView(e.kind, retryAt = e.retryAt, onRetry = { vm.more(again = true) }, onLogin = { go.login(Platform.INSTAGRAM) }) }
                }
                // Not everybody is here yet, so Instagram may know more.
                if (text.length > 1 && asked.query.isEmpty() && !state.end && !state.loading) item("ask") {
                    QuietButton(stringResource(R.string.people_ask, text), Icons.Default.Search, vm::search, Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                } else if (shown.isEmpty() && !state.loading && state.problem == null) item("none") { EmptyView(R.string.people_none, icon = Icons.Outlined.PeopleAlt) }
            }
        }
    }
}

@Composable
private fun PersonRow(person: Person, pinned: Boolean, modifier: Modifier, onPin: () -> Unit, onOpen: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    Row(modifier.fillMaxWidth().pressable(onClick = onOpen).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Avatar(person.avatarUrl, person.username, Modifier.size(52.dp))
        Column(Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("@${person.username}", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (person.isPrivate) Icon(Icons.Default.Lock, stringResource(R.string.people_private), Modifier.size(14.dp), MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (person.fullName.isNotBlank()) Text(person.fullName, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconToggleButton(pinned, { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onPin() }) {
            Icon(
                if (pinned) Icons.Default.PushPin else Icons.Outlined.PushPin, stringResource(if (pinned) R.string.people_unpin else R.string.people_pin, person.username),
                tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
