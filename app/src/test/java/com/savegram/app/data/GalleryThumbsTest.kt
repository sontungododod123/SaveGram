package com.savegram.app.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import coil3.size.Size
import coil3.toUri
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileNotFoundException

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class GalleryThumbsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val loader = ImageLoader(context)
    private fun fetcher(uri: String, side: Int) = GalleryThumbs(context).create(uri.toUri(), Options(context, size = Size(side, side)), loader)

    @Test fun onlySmallPicturesOfTheGalleryComeFromThere() {
        assertNull("the whole screen", fetcher("content://media/external/video/media/1", 1080))
        assertNull("the web", fetcher("https://img/1", 200))
        assertNull("another app", fetcher("content://other/1", 200))
        assertNull("without a size", GalleryThumbs(context).create("content://media/1".toUri(), Options(context, size = Size.ORIGINAL), loader))
    }

    @Test fun androidIsAskedForThem() = runBlocking {
        Robolectric.buildContentProvider(Gallery::class.java).create("media")
        val result = fetcher("content://media/external/video/media/1", 200)!!.fetch() as ImageFetchResult
        assertEquals("a large view may not reuse it", true, result.isSampled)
        assertTrue(result.image.width in 1..400)
        assertNull("no such file: the usual way finds out", fetcher("content://media/external/video/media/2", 200)!!.fetch())
    }

    class Gallery : ContentProvider() {
        override fun onCreate() = true
        override fun openTypedAssetFile(uri: Uri, mimeTypeFilter: String, opts: Bundle?, signal: CancellationSignal?): AssetFileDescriptor {
            if (!uri.path!!.endsWith("/1")) throw FileNotFoundException()
            val file = File(context!!.cacheDir, "thumb.png")
            file.outputStream().use { Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
            return AssetFileDescriptor(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY), 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
        override fun getType(uri: Uri) = "image/png"
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    }
}
