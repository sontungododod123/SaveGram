package com.savegram.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import com.savegram.app.data.db.DownloadDao
import java.io.IOException

/** Every address becomes a coloured picture with the number that is in it. Addresses with "gone" cannot be loaded. */
fun fakeImages() = SingletonImageLoader.setUnsafe { context ->
    ImageLoader.Builder(context).components {
        add(Fetcher.Factory<coil3.Uri> { data, _, _ ->
            Fetcher {
                if ("gone" in data.toString()) throw IOException("gone")
                val number = data.toString().filter(Char::isDigit).takeLast(3).ifEmpty { "1" }.toInt()
                val wide = number % 3 == 0
                val bitmap = Bitmap.createBitmap(if (wide) 800 else 600, if (wide) 600 else 900, Bitmap.Config.ARGB_8888)
                fun color(turn: Float, light: Float) = Color.HSVToColor(floatArrayOf((number * 47 + turn) % 360, .75f, light))
                Canvas(bitmap).apply {
                    val shader = LinearGradient(0f, 0f, width.toFloat(), height.toFloat(), color(0f, .95f), color(60f, .4f), Shader.TileMode.CLAMP)
                    drawPaint(Paint().apply { this.shader = shader })
                    drawCircle(width / 2f, height / 2f, 180f, Paint().apply { this.color = Color.WHITE })
                    drawText("$number", width / 2f - 80, height / 2f + 50, Paint().apply { textSize = 150f })
                }
                ImageFetchResult(bitmap.asImage(), false, DataSource.MEMORY)
            }
        })
    }.build()
}

/** For screens that need to know nothing about downloads. */
val noDownloads = java.lang.reflect.Proxy.newProxyInstance(DownloadDao::class.java.classLoader, arrayOf(DownloadDao::class.java)) { _, method, _ ->
    if (method.name == "owners") emptyList<Any>() else error("${method.name} not expected")
} as DownloadDao
