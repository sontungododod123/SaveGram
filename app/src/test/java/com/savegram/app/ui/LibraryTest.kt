package com.savegram.app.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.NavController
import com.savegram.app.R
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.fakeImages
import com.savegram.app.noDownloads
import com.savegram.app.ui.library.LibraryScreen
import com.savegram.app.ui.library.LibraryViewModel
import com.savegram.app.ui.library.Order
import com.savegram.app.ui.library.album
import com.savegram.app.ui.library.shelves
import com.savegram.app.ui.theme.SaveGramTheme
import java.io.File
import java.lang.reflect.Proxy
import java.time.ZoneOffset
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "vi-w411dp-h891dp")
class LibraryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val gone = mutableListOf<String>()
    private val liked = MutableStateFlow(emptySet<String>())
    private val downloads = object : DownloadRepository by unused() {
        override val downloadedKeys = MutableStateFlow(emptySet<String>())
        override suspend fun savedSince(millis: Long) = 0
        override val favourites = liked
        override val galleryChanges = MutableStateFlow(0)
        override suspend fun filesWith(query: String) = captions.filterValues { query in it }.keys
        override suspend fun hashtags() = listOf("#space" to 2)
        override suspend fun throwAway(uris: Collection<String>): Set<String> {
            val refused = uris.filterTo(mutableSetOf()) { it.substringAfterLast('/').toInt() in Gallery.locked }
            gone += uris - refused
            Gallery.rows.removeAll { row -> (uris - refused).any { it.endsWith("/${row.id}") } }
            galleryChanges.value++
            return refused
        }
    }
    private val captions = mutableMapOf<String, String>()
    private val stored = MutableStateFlow(AppSettings())
    private val settings = object : SettingsRepository {
        override val settings = stored
        override suspend fun update(change: (AppSettings) -> AppSettings) { stored.value = change(stored.value) }
    }
    private val pages = object : PageRepository by unused() { override val pages = flowOf(emptyList<PinnedPage>()) }
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ -> error("${method.name} not expected") } as T

    @Before fun prepare() {
        fakeImages()
        Gallery.rows = mutableListOf(
            Row(1, "images", "/storage/emulated/0/Pictures/SaveGram/Instagram/nasa/one.jpg", 300, 1_000),
            Row(2, "images", "/storage/emulated/0/Pictures/SaveGram/Instagram/nasa/two.jpg", 200, 5_000),
            Row(3, "video", "/storage/emulated/0/Movies/SaveGram/TikTok/demo/three.mp4", 100, 9_000),
        )
        Gallery.locked = emptySet()
        Robolectric.buildContentProvider(Gallery::class.java).create("media")
    }

    private fun file(name: String, user: String, type: MediaType, day: Int, size: Long) =
        LibraryFile("content://$name".toUri(), name, type, "", user, 1_760_000_000L - day * 86_400L, size)

    @Test fun filesAreShelvedByPageMonthOrSize() {
        Locale.setDefault(Locale.forLanguageTag("vi"))
        val files = listOf(
            file("a", "nasa", MediaType.IMAGE, 0, 5), file("b", "demo", MediaType.VIDEO, 1, 50),
            file("c", "nasa", MediaType.VIDEO, 40, 20), file("tiktok_d", "demo", MediaType.AUDIO, 41, 1),
        )
        fun shown(type: MediaType? = null, query: String = "", order: Order = Order.PAGE) =
            shelves(files, type, query, order, ZoneOffset.UTC).map { shelf -> shelf.title to shelf.files.joinToString("") { it.name.last().toString() } }
        assertEquals("the page with the latest file first", listOf("@nasa" to "ac", "@demo" to "bd"), shown())
        assertEquals(listOf("ab", "cd"), shown(order = Order.MONTH).map { it.second })
        assertTrue(shown(order = Order.MONTH).first().first, shown(order = Order.MONTH).first().first.startsWith("Tháng 10"))
        assertEquals(listOf("" to "bcad"), shown(order = Order.SIZE))
        assertEquals(listOf("@nasa" to "c", "@demo" to "b"), shown(MediaType.VIDEO).sortedByDescending { it.first })
        assertEquals("by page, as it is written on screen", listOf("@nasa" to "ac"), shown(query = " @NAS"))
        assertEquals("by file name", listOf("@demo" to "d"), shown(query = "TikTok_"))
        assertEquals(emptyList<Pair<String, String>>(), shown(MediaType.AUDIO, "nasa"))
    }

    /** Files are read on another thread, whose answer has to be fetched. */
    private fun until(condition: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); condition() }

    private fun text(id: Int) = compose.activity.getString(id)
    private fun open(): LibraryViewModel {
        val vm = LibraryViewModel(MediaSaver(compose.activity, settings, noDownloads), downloads, settings, pages, SavedStateHandle())
        compose.setContent { SaveGramTheme(ThemeMode.LIGHT) { LibraryScreen(Navigator(NavController(compose.activity)), vm) } }
        until { vm.files.value != null }
        compose.waitForIdle()
        return vm
    }

    @Test fun samePageNamesOnTwoPlatformsStayApart() {
        val files = listOf(
            file("a", "demo", MediaType.IMAGE, 0, 5).copy(platform = Platform.TIKTOK), file("b", "demo", MediaType.IMAGE, 1, 5).copy(platform = Platform.INSTAGRAM),
        )
        val shelves = shelves(files, null, "", Order.PAGE)
        assertEquals(listOf("@demo" to Platform.TIKTOK, "@demo" to Platform.INSTAGRAM), shelves.map { it.title to it.platform })
        assertEquals(files.map { it.album }, shelves.map { it.key })
    }

    @Test fun everyPageHasAnAlbum() {
        val vm = open()
        assertEquals(listOf(Platform.INSTAGRAM, Platform.INSTAGRAM, Platform.TIKTOK), vm.files.value!!.map { it.platform })
        compose.gone(hasContentDescription("one.jpg"))
        compose.seen(hasText("6,0\u00A0kB, 2 file", substring = true)).assertIsDisplayed()
        compose.seen(hasText("@nasa")).performClick()
        compose.waitForIdle()
        compose.seen(hasContentDescription("one.jpg")).assertIsDisplayed()
        compose.gone(hasContentDescription("three.mp4"))
        compose.gone(hasText("@demo"))
        compose.seen(hasContentDescription(text(R.string.back))).performClick()
        compose.waitForIdle()
        compose.seen(hasText("@demo")).assertIsDisplayed()

        // A held album is chosen as a whole, and what is deleted takes its album along.
        compose.seen(hasText("@demo")).performTouchInput { longClick() }
        assertEquals(1, vm.selected.value.size)
        compose.seen(hasText("@nasa")).performClick()
        assertEquals("a tap goes on selecting", 3, vm.selected.value.size)
        compose.seen(hasText("@nasa")).performClick()
        assertEquals(1, vm.selected.value.size)
        vm.unselect()
        compose.waitForIdle()
        compose.seen(hasText("@demo")).performClick()
        compose.waitForIdle()
        compose.seen(hasContentDescription("three.mp4")).assertIsDisplayed()
        Gallery.rows.removeAt(2)
        vm.refresh()
        until { vm.files.value!!.size == 2 }
        compose.seen(hasText("@nasa")).assertIsDisplayed()
        compose.gone(hasText("@demo"))
    }

    @Test fun onlyLikedFilesCanBeShown() {
        liked.value = setOf("content://media/external/images/media/2")
        open()
        compose.seen(hasText(text(R.string.order_month))).performClick()
        compose.seen(hasText(text(R.string.filter_liked))).performClick()
        compose.waitForIdle()
        compose.seen(hasContentDescription("two.jpg")).assertIsDisplayed()
        compose.gone(hasContentDescription("one.jpg"))
        liked.value = emptySet()
        compose.waitForIdle()
        compose.seen(hasText(text(R.string.liked_empty))).assertIsDisplayed()
        compose.seen(hasText(text(R.string.filter_liked))).performClick()
        compose.seen(hasContentDescription("one.jpg")).assertIsDisplayed()
        compose.gone(hasText(text(R.string.filter_liked)))
    }

    @Test fun severalFilesAreSharedAndDeletedTogether() {
        val vm = open()
        assertEquals(listOf(1_000L to 800, 5_000L to 800, 9_000L to 800), vm.files.value!!.map { it.size to it.width })
        compose.seen(hasText("@nasa")).performClick()
        compose.waitForIdle()
        compose.seen(hasContentDescription("one.jpg")).performTouchInput { longClick() }
        compose.seen(hasContentDescription("two.jpg")).performClick()
        assertEquals("a tap goes on selecting instead of opening", 2, vm.selected.value.size)

        compose.seen(hasContentDescription(text(R.string.share))).performClick()
        val send = shadowOf(compose.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE to "image/*", send.action to send.type)
        assertEquals(2, send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.size)

        Gallery.locked = setOf(2)
        compose.seen(hasContentDescription(text(R.string.delete))).performClick()
        until { vm.files.value!!.size == 2 && vm.files.value!!.any { it.name == "two.jpg" } }
        assertEquals("the locked one is still there and still counts as downloaded", listOf(2, 3), Gallery.rows.map { it.id })
        assertEquals(listOf("content://media/external/images/media/1"), gone)
        assertEquals(emptySet<Uri>(), vm.selected.value)
    }

    @Test fun whatWasDeletedElsewhereIsNoLongerSelected() {
        val vm = open()
        vm.select(vm.files.value!!.map { it.uri })
        Gallery.rows.removeAt(0)
        vm.refresh()
        until { vm.selected.value.size == 2 }
        compose.seen(hasText("@demo")).assertIsDisplayed()
    }

    @Test fun aFrameIsSavedWithAllTheOtherFiles() = runBlocking {
        val video = "content://media/external/video/media/3".toUri()
        val source = DataSource.toDataSource(compose.activity, video)
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_DURATION, "9000")
        ShadowMediaMetadataRetriever.addFrame(source, 2_500_000, Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888))
        val saver = MediaSaver(compose.activity, settings, noDownloads)
        val saved = saver.saveFrame(video, 2_500)
        assertEquals("three_2500ms.jpg", saved.name)
        assertEquals("DCIM/SaveGram", Gallery.inserted!!.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
        assertEquals("image/jpeg", Gallery.inserted!!.getAsString(MediaStore.MediaColumns.MIME_TYPE))
        assertTrue(File(compose.activity.cacheDir, "written").length() > 0)
        assertEquals("nothing is left behind", emptyList<String>(), compose.activity.cacheDir.list()!!.filter { it.startsWith("made") })
        assertEquals("three.mp4" to 9_000L, saver.find(video)!!.let { it.name to it.size })
    }

    class Row(val id: Int, val kind: String, var path: String, val addedAt: Long, val size: Long, var trashed: Boolean = false)

    /** As much of Android's gallery as the app talks to. */
    class Gallery : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor = list(uri, projection, trashed = false)
        override fun query(uri: Uri, projection: Array<String>?, extras: Bundle?, signal: CancellationSignal?): Cursor =
            list(uri, projection, extras?.getInt(MediaStore.QUERY_ARG_MATCH_TRASHED) == MediaStore.MATCH_ONLY)

        private fun list(uri: Uri, projection: Array<String>?, trashed: Boolean): Cursor {
            val columns = projection!!
            val id = uri.lastPathSegment!!.toIntOrNull()
            return MatrixCursor(columns).apply {
                rows.filter { it.kind == uri.pathSegments[1] && (id == null || it.id == id) && it.trashed == trashed }.forEach { row ->
                    addRow(
                        columns.map {
                            when (it) {
                                MediaStore.MediaColumns._ID -> row.id
                                MediaStore.MediaColumns.DISPLAY_NAME -> row.path.substringAfterLast('/')
                                MediaStore.MediaColumns.MIME_TYPE -> if (row.kind == "video") "video/mp4" else "image/jpeg"
                                MediaStore.MediaColumns.DATA -> row.path
                                MediaStore.MediaColumns.DATE_ADDED -> row.addedAt
                                MediaStore.MediaColumns.SIZE -> row.size
                                else -> 800
                            }
                        },
                    )
                }
            }
        }
        override fun delete(uri: Uri, s: String?, a: Array<String>?): Int {
            val id = uri.lastPathSegment!!.toInt()
            if (id in locked) throw SecurityException("not yours")
            return if (rows.removeAll { it.id == id }) 1 else 0
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri = "$uri/99".toUri().also { inserted = values }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            source?.takeIf { mode == "r" }?.let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) } ?: ParcelFileDescriptor.open(
                File(context!!.cacheDir, "written"), ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE,
            )
        override fun getType(uri: Uri) = "image/jpeg"
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = update(uri, v, null)
        override fun update(uri: Uri, values: ContentValues?, extras: Bundle?): Int {
            val id = uri.lastPathSegment!!.toInt()
            if (id in locked) throw SecurityException("not yours")
            return rows.filter { it.id == id }.onEach { row ->
                values!!.getAsInteger(MediaStore.MediaColumns.IS_TRASHED)?.let { row.trashed = it == 1 }
                values.getAsString(MediaStore.MediaColumns.RELATIVE_PATH)?.let { row.path = "/storage/emulated/0/$it/${row.path.substringAfterLast('/')}" }
            }.size
        }

        companion object {
            var rows = mutableListOf<Row>()
            var locked = emptySet<Int>()
            var inserted: ContentValues? = null

            /** What is in every file. */
            var source: File? = null
        }
    }
}
