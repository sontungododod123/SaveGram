package com.savegram.app.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.net.toUri
import androidx.navigation.NavController
import com.savegram.app.R
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.data.download.MediaSaver
import com.savegram.app.domain.model.AppSettings
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.ThemeMode
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.domain.repository.SettingsRepository
import com.savegram.app.fakeImages
import com.savegram.app.ui.library.LibraryScreen
import com.savegram.app.ui.library.LibraryViewModel
import com.savegram.app.ui.library.Order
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
    private val downloads = object : DownloadRepository by unused() {
        override val downloadedKeys = MutableStateFlow(emptySet<String>())
        override suspend fun forgetFiles(uris: List<String>) { gone += uris }
    }
    private val settings = object : SettingsRepository by unused() { override val settings = flowOf(AppSettings()) }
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
        val vm = LibraryViewModel(MediaSaver(compose.activity, settings), downloads)
        compose.setContent { SaveGramTheme(ThemeMode.LIGHT) { LibraryScreen(Navigator(NavController(compose.activity)), vm) } }
        until { vm.files.value != null }
        compose.waitForIdle()
        return vm
    }

    @Test fun severalFilesAreSharedAndDeletedTogether() {
        val vm = open()
        assertEquals(listOf(1_000L to 800, 5_000L to 800, 9_000L to 800), vm.files.value!!.map { it.size to it.width })
        compose.onNodeWithContentDescription("one.jpg").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("two.jpg").performClick()
        assertEquals("a tap goes on selecting instead of opening", 2, vm.selected.value.size)

        compose.onNodeWithContentDescription(text(R.string.share)).performClick()
        val send = shadowOf(compose.activity).nextStartedActivity.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE to "image/*", send.action to send.type)
        assertEquals(2, send.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.size)

        Gallery.locked = setOf(2)
        compose.onNodeWithContentDescription(text(R.string.delete)).performClick()
        assertEquals("only after the question", 3, Gallery.rows.size)
        compose.onNodeWithText(text(R.string.delete)).performClick()
        until { vm.files.value!!.size == 2 }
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
        compose.onNodeWithContentDescription("three.mp4").assertIsDisplayed()
    }

    @Test fun aFrameIsSavedNextToTheOtherFilesOfThatPerson() = runBlocking {
        val video = "content://media/external/video/media/3".toUri()
        val source = DataSource.toDataSource(compose.activity, video)
        ShadowMediaMetadataRetriever.addMetadata(source, MediaMetadataRetriever.METADATA_KEY_DURATION, "9000")
        ShadowMediaMetadataRetriever.addFrame(source, 2_500_000, Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888))
        val saver = MediaSaver(compose.activity, settings)
        val saved = saver.saveFrame(video, 2_500)
        assertEquals("three_2500ms.jpg", saved.name)
        assertEquals("Pictures/SaveGram/TikTok/demo", Gallery.inserted!!.getAsString(MediaStore.MediaColumns.RELATIVE_PATH))
        assertEquals("image/jpeg", Gallery.inserted!!.getAsString(MediaStore.MediaColumns.MIME_TYPE))
        assertTrue(File(compose.activity.cacheDir, "written").length() > 0)
        assertEquals("nothing is left behind", emptyList<String>(), compose.activity.cacheDir.list()!!.filter { it.startsWith("frame") })
        assertEquals("three.mp4" to 9_000L, saver.find(video)!!.let { it.name to it.size })
    }

    class Row(val id: Int, val kind: String, val path: String, val addedAt: Long, val size: Long)

    /** As much of Android's gallery as the app talks to. */
    class Gallery : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
            val columns = projection!!
            val id = uri.lastPathSegment!!.toIntOrNull()
            return MatrixCursor(columns).apply {
                rows.filter { it.kind == uri.pathSegments[1] && (id == null || it.id == id) }.forEach { row ->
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
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(
            File(context!!.cacheDir, "written"), ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_READ_WRITE,
        )
        override fun getType(uri: Uri) = "image/jpeg"
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 1

        companion object {
            var rows = mutableListOf<Row>()
            var locked = emptySet<Int>()
            var inserted: ContentValues? = null
        }
    }
}
