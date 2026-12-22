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
import android.os.Build
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.savegram.app.MainActivity
import com.savegram.app.R
import com.savegram.app.data.db.DownloadDao
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.QueueSnapshot
import com.savegram.app.domain.repository.DownloadRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the process alive while [DownloadEngine] empties the queue, and shows how far it is. */
@HiltWorker
class DownloadWorker @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val engine: DownloadEngine,
    private val dao: DownloadDao,
) : CoroutineWorker(context, params) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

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
            ticker.cancel()
            notifications.cancel(NOTIFICATION_ID)
        }
        if (complete) announce()
        if (complete) Result.success() else Result.retry()
    }

    /** Whoever is in the app sees the result there already. */
    private fun announce() {
        val (title, text) = summary(context, engine.takeResults()) ?: return
        val process = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        if (process.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_DONE, context.getString(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT),
        )
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        notifications.notify(
            DONE_ID,
            NotificationCompat.Builder(context, CHANNEL_DONE).setSmallIcon(R.drawable.ic_download).setContentTitle(title).setContentText(text)
                .setContentIntent(open).setAutoCancel(true).build(),
        )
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
            NotificationChannel(CHANNEL, context.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW),
        )
        val known = state.progress.values.filter { it.total > 0 }
        val percent = if (known.isEmpty()) null else (known.sumOf { it.bytes } * 100 / known.sumOf { it.total }).toInt()
        val speed = Formatter.formatShortFileSize(context, state.bytesPerSecond)
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val pause = PendingIntent.getBroadcast(context, 1, Intent(context, PauseReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(context.resources.getQuantityString(R.plurals.notif_left, left, left))
            .setContentText(if (percent == null) "$speed/s" else "$percent% · $speed/s")
            .setProgress(100, percent ?: 0, percent == null)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, context.getString(R.string.pause_all), pause)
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
