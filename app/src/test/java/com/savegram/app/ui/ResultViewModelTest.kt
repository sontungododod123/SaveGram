package com.savegram.app.ui

import android.os.Looper
import androidx.lifecycle.SavedStateHandle
import com.savegram.app.data.download.toTask
import com.savegram.app.domain.link.LinkParser
import com.savegram.app.domain.link.LinkTarget
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaPost
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.DownloadRequest
import com.savegram.app.domain.repository.MediaRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.ui.result.ResultEvent
import com.savegram.app.ui.result.ResultViewModel
import java.lang.reflect.Proxy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val LINK = "https://www.instagram.com/p/AbCdEfGhIjK/"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ResultViewModelTest {
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    private val config = MutableStateFlow(AppSettings(autoDownloadOnShare = true))
    private val saved = MutableStateFlow(emptySet<String>())
    private val queued = mutableListOf<List<DownloadRequest>>()
    private var answer: () -> List<MediaPost> = { listOf(post()) }

    /** While set, the site takes its time. */
    private var hold: CompletableDeferred<Unit>? = null
    private var here = emptyList<DownloadTask>()
    private var lost = emptySet<String>()

    private fun post(): MediaPost {
        val video = MediaItem(Platform.INSTAGRAM, "p", 0, "demo", MediaType.VIDEO, listOf(MediaVariant("hd", 1080, 1920), MediaVariant("sd", 360, 640)), LINK)
        return MediaPost(Platform.INSTAGRAM, "p", "demo", "", "", 0, LINK, listOf(video, video.copy(index = 1, type = MediaType.IMAGE, variants = listOf(MediaVariant("photo")))))
    }

    private fun vm(input: String = LINK, shared: Boolean = true) = ResultViewModel(
        SavedStateHandle(mapOf("input" to input, "shared" to shared)),
        object : MediaRepository by unused() {
            override suspend fun resolve(input: String) = LinkParser.parse(input)!!
            override suspend fun extract(target: LinkTarget): List<MediaPost> {
                hold?.await()
                return answer()
            }
        },
        object : DownloadRepository by unused() {
            override val queue = MutableStateFlow(QueueSnapshot())
            override val downloadedKeys = saved
            override suspend fun missing(keys: Set<String>) = lost
            override suspend fun ofPost(platform: Platform, postId: String) = here
            override suspend fun enqueue(requests: List<DownloadRequest>, skipExisting: Boolean): Int = requests.size.also { queued += requests }
        },
        object : SettingsRepository {
            override val settings = config
            override suspend fun update(change: (AppSettings) -> AppSettings) { config.value = change(config.value) }
        },
    ).also { idle() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test fun whatIsSharedIsDownloadedWithoutAQuestion() {
        val vm = vm()
        assertEquals("the screen first asks for permissions", ResultEvent.Ready, vm.event.value)
        assertEquals(0, queued.size)
        vm.download(leave = true)
        idle()
        assertEquals(ResultEvent.Queued(2, leave = true), vm.event.value)
        assertEquals("a shared link is found again among the searches", listOf(LINK), config.value.searches)
    }

    @Test fun otherwiseThePersonDecides() {
        assertEquals("typed in the app", null, vm(shared = false).event.value)
        config.value = AppSettings()
        val vm = vm()
        assertEquals("not switched on", null, vm.event.value)
        vm.toggle(vm.ui.value.posts.single().items[1].key)
        vm.choose(vm.ui.value.posts.single().items[0], MediaVariant("sd", 360, 640))
        vm.download()
        idle()
        assertEquals(ResultEvent.Queued(1, leave = false), vm.event.value)
        assertEquals("the size that was chosen", "sd", queued.single().single().variant!!.url)
    }

    @Test fun nothingIsDownloadedTwiceOnItsOwn() {
        saved.value = post().items.map { it.key }.toSet()
        assertEquals("everything is here already", ResultEvent.AlreadySaved, vm().event.value)
        lost = saved.value
        assertEquals("the files are gone, so the person decides", null, vm().event.value)
        lost = emptySet()
        saved.value = emptySet()
        answer = { throw AppException(ErrorKind.DELETED) }
        val vm = vm()
        assertEquals(null to ErrorKind.DELETED, vm.event.value to vm.ui.value.failures.single().kind)
    }

    /** Whoever goes back to where the link came from still gets the files. */
    @Test fun nobodyHasToWaitForTheLookUp() {
        val answers = CompletableDeferred<Unit>()
        val before = answer
        hold = answers
        val vm = vm()
        assertEquals(1, vm.ui.value.remaining)
        vm.away = true
        answers.complete(Unit)
        idle()
        assertEquals(before().first().items.size, queued.single().size)
    }

    @Test fun aSavedPostIsShownWithoutAskingTheSite() {
        here = listOf(DownloadRequest(post().items[0], null).toTask(1).copy(status = DownloadStatus.DONE, outputUri = "content://a"))
        answer = { error("the site was asked") }
        val vm = vm()
        assertEquals(ResultEvent.AlreadySaved, vm.event.value)
        assertEquals(listOf("content://a"), vm.ui.value.known.single().files.map { it.outputUri })
        answer = { listOf(post()) }
        vm.again(vm.ui.value.known.single())
        idle()
        assertEquals("wanted all the same", 1 to 0, vm.ui.value.posts.size to vm.ui.value.known.size)
    }

    @Test fun aSharedPageIsOpened() {
        assertEquals(ResultEvent.OpenProfile(Platform.INSTAGRAM, "nasa"), vm("https://www.instagram.com/nasa/").event.value)
    }
}
