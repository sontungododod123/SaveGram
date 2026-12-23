package com.savegram.app.data

import android.content.Context
import android.os.Build
import android.os.CancellationSignal
import android.os.OperationCanceledException
import android.provider.MediaStore
import android.util.Size
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.Options
import coil3.size.pxOrElse
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * Small pictures of files in the gallery. Android keeps those ready, so lists need not open every photo and video, and for
 * videos it picks a frame from the middle: the first one is often black.
 */
class GalleryThumbs(private val context: Context) : Fetcher.Factory<Uri> {
    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || data.scheme != "content" || data.authority != MediaStore.AUTHORITY) return null
        val width = options.size.width.pxOrElse { Int.MAX_VALUE }
        val height = options.size.height.pxOrElse { Int.MAX_VALUE }
        // Anything larger is the file itself on the whole screen.
        return if (maxOf(width, height) <= MAX_PIXELS) load(data, Size(width, height)) else null
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun load(uri: Uri, size: Size) = Fetcher {
        coroutineScope {
            // What has been scrolled away must not go first. All threads are busy loading then, so the watcher must not need one.
            val signal = CancellationSignal()
            val watcher = launch(Dispatchers.Unconfined) { try { awaitCancellation() } finally { signal.cancel() } }
            try {
                ImageFetchResult(context.contentResolver.loadThumbnail(uri.toString().toUri(), size, signal).asImage(), isSampled = true, DataSource.DISK)
            } catch (_: IOException) {
                null // the file itself is opened then
            } catch (e: OperationCanceledException) {
                ensureActive()
                throw e
            } finally {
                watcher.cancel()
            }
        }
    }

    private companion object {
        const val MAX_PIXELS = 800
    }
}
