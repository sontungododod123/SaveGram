package com.savegram.app.data.download

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.LocaleList
import android.text.format.DateFormat
import android.text.format.Formatter
import android.util.Size
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.savegram.app.MainActivity
import com.savegram.app.R
import com.savegram.app.data.db.DownloadDao
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.domain.repository.DownloadRepository
import com.savegram.app.ui.common.shareIntent
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Before Android 13 only activities know the language that was chosen in the app. */
internal fun Context.inChosenLanguage(): Context {
    val chosen = AppCompatDelegate.getApplicationLocales()
    if (chosen.isEmpty) return this
    return createConfigurationContext(Configuration(resources.configuration).apply { setLocales(LocaleList.forLanguageTags(chosen.toLanguageTags())) })
}

/** Keeps the process alive while [DownloadEngine] empties the queue, and shows how far it is. */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val engine: DownloadEngine,
    private val dao: DownloadDao,
) : CoroutineWorker(context, params) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private val strings: Context get() = context.inChosenLanguage()

    override suspend fun doWork(): Result = coroutineScope {
        if (dao.pending() == 0) return@coroutineScope Result.success()
        // Android 12+ refuses this when the app is in the background; the work then simply runs without the notification.
        runCatching { setForeground(getForegroundInfo()) }.onFailure { AppLog.d("worker", "no foreground", it) }
        val ticker = launch {
            while (true) {
                delay(1_000)
                notifications.notify(NOTIFICATION_ID, notification(engine.state.value, dao.pending()))
            }
        }
        val complete = try {
            engine.drain()
        } finally {
            // Waited for: a notification it was just about to show would never go away again.
            withContext(NonCancellable) { ticker.cancelAndJoin() }
            notifications.cancel(NOTIFICATION_ID)
        }
        if (complete) announce()
        if (complete) Result.success() else Result.retry()
    }

    /** Whoever is in the app sees the result there already. */
    private suspend fun announce() {
        val results = engine.takeResults()
        val (title, text) = summary(strings, results) ?: return
        val process = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (process.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, strings.getString(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT),
        )
        // A single file is shown and opened itself, several are found in the library.
        val file = if (results.first == 1) dao.saved().first().firstOrNull() else null
        // The reason and another try are on the home screen.
        val goal = if (results.second > 0) MainActivity.TASK_QUEUE else file?.id ?: MainActivity.TASK_LIBRARY
        val intent = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN).putExtra(MainActivity.EXTRA_TASK, goal)
        val open = PendingIntent.getActivity(context, 3, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val picture = file?.let(::picture)
        val share = file?.outputUri?.toUri()?.takeIf { it.scheme == "content" }?.let { uri ->
            val chooser = Intent.createChooser(shareIntent(uri, file.mime ?: "*/*"), null)
            PendingIntent.getActivity(context, 4, chooser, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        notifications.notify(
            DONE_ID,
            NotificationCompat.Builder(context, CHANNEL_DONE).setSmallIcon(R.drawable.ic_download).setContentTitle(title).setContentText(text ?: file?.let { "@${it.username}" })
                .setLargeIcon(picture).setStyle(picture?.let { NotificationCompat.BigPictureStyle().bigPicture(it).bigLargeIcon(null as Bitmap?) })
                .setContentIntent(open).setAutoCancel(true).apply { if (share != null) addAction(0, strings.getString(R.string.share), share) }.build(),
        )
    }

    private fun picture(file: DownloadTask): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || file.type == MediaType.AUDIO) return null
        return runCatching { context.contentResolver.loadThumbnail(file.outputUri!!.toUri(), Size(720, 720), null) }.getOrNull()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val notification = notification(engine.state.value, dao.pending())
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    private fun notification(state: QueueSnapshot, left: Int): Notification {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, strings.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW),
        )
        val percent = state.share(left)?.takeIf { it > 0f }?.let { (it * 100).toInt() }
        val speed = Formatter.formatShortFileSize(context, state.bytesPerSecond)
        // Nothing moves then, and it should not look as if something was wrong.
        val rest = state.resting.entries.firstOrNull { it.value > System.currentTimeMillis() && state.progress.isEmpty() }
            ?.let { (platform, until) -> strings.getString(R.string.waiting_rest, platform.label, DateFormat.getTimeFormat(context).format(Date(until))) }
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val pause = PendingIntent.getBroadcast(context, 1, Intent(context, PauseReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(strings.resources.getQuantityString(R.plurals.notif_left, left, left))
            .setContentText(rest ?: if (percent == null) "$speed/s" else "$percent%, $speed/s")
            .setProgress(100, percent ?: 0, percent == null)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, strings.getString(R.string.pause_all), pause)
            // From Android 16 on it can stand beside the clock, as long as the person has nothing against it.
            .setRequestPromotedOngoing(true)
            .setShortCriticalText(percent?.let { "$it%" })
            .build()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val CHANNEL_DONE = "done"
        private const val NOTIFICATION_ID = 1
        private const val DONE_ID = 2

        /** Title and text about [results], the numbers of saved and of failed files. Null when there is nothing to tell. */
        internal fun summary(context: Context, results: Pair<Int, Int>): Pair<String, String?>? {
            val (done, failed) = results
            fun count(text: Int, n: Int) = context.resources.getQuantityString(text, n, n)
            val failures = if (failed > 0) count(R.plurals.notif_failed, failed) else null
            return when {
                done > 0 -> count(R.plurals.notif_done, done) to failures
                failures != null -> failures to context.getString(R.string.notif_failed_hint)
                else -> null
            }
        }
    }
}

@AndroidEntryPoint
class PauseReceiver : BroadcastReceiver() {
    @Inject lateinit var downloads: DownloadRepository

    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                downloads.pauseAll()
            } finally {
                result.finish()
            }
        }
    }
}
