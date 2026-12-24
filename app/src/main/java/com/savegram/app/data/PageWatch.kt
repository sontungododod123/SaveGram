package com.savegram.app.data

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.savegram.app.MainActivity
import com.savegram.app.R
import com.savegram.app.data.db.PageDao
import com.savegram.app.data.download.inChosenLanguage
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.ChangeKind
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.repository.PageRepository
import com.savegram.app.domain.repository.SettingsRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/** Looks at the pinned pages while nobody is in the app, and says what is different. */
@HiltWorker
class PageWatch @AssistedInject constructor(
    @Assisted private val context: Context,
    @Assisted params: WorkerParameters,
    private val pages: PageRepository,
    private val settings: SettingsRepository,
    private val dao: PageDao,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Whoever is in the app has it looked at from the home screen, and a page they have open must not be taken away.
        if (inFront()) return Result.success()
        val config = settings.settings.first()
        if (config.watchHours == 0) return Result.success()
        val before = dao.lastChange()
        val problem = pages.check(config.checkStories, dueBefore(config.watchHours)) { _, _ -> }
        AppLog.d("watch", "looked at the pinned pages: ${problem?.kind ?: "fine"}")
        val found = pages.changes.first().filter { it.id > before && !it.seen }
        if (found.isNotEmpty() && !inFront()) tell(found, secret = config.locked)
        return Result.success()
    }

    private fun inFront() = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState).importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    private fun tell(found: List<PageChange>, secret: Boolean) {
        val strings = context.inChosenLanguage()
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, strings.getString(R.string.channel_changes), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 5, Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN).putExtra(MainActivity.EXTRA_TASK, MainActivity.TASK_CHANGES),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val lines = lines(strings, found)
        val count = lines.size
        val builder = NotificationCompat.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_download).setContentIntent(open).setAutoCancel(true)
            .setContentTitle(strings.resources.getQuantityString(R.plurals.changes_on_pages, count, count))
        // Whoever locks the app does not want its pages named on the outside.
        if (!secret) builder.setContentText(lines[0]).setStyle(NotificationCompat.InboxStyle().also { style -> lines.take(6).forEach(style::addLine) })
        notifications.notify(NOTIFICATION_ID, builder.build())
    }

    companion object {
        private const val CHANNEL = "changes"
        private const val NOTIFICATION_ID = 3
        private const val WORK = "pages"

        /** A little less than the time between two rounds, as Android does not keep to it exactly. */
        fun dueBefore(hours: Int) = System.currentTimeMillis() - hours * 3_600_000L * 3 / 4

        /** One line for each page: "@name: 2 new posts, new bio". */
        internal fun lines(context: Context, found: List<PageChange>): List<String> = found.groupBy { it.platform to it.username.lowercase() }.values.map { changes ->
            "@${changes[0].username}: " + ChangeKind.entries.mapNotNull { kind -> changes.count { it.kind == kind }.takeIf { it > 0 }?.let { context.words(kind, it) } }.joinToString(", ")
        }

        fun schedule(context: Context, hours: Int, wifiOnly: Boolean) {
            val work = WorkManager.getInstance(context)
            if (hours == 0) {
                work.cancelUniqueWork(WORK)
                return
            }
            val needs = Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()
            work.enqueueUniquePeriodicWork(
                WORK, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<PageWatch>(hours.toLong(), TimeUnit.HOURS).setInitialDelay(hours.toLong(), TimeUnit.HOURS).setConstraints(needs).build(),
            )
        }
    }
}

/** "2 new posts", "new bio". */
fun Context.words(kind: ChangeKind, count: Int): String = when (kind) {
    ChangeKind.POST -> resources.getQuantityString(R.plurals.news_posts, count, count)
    ChangeKind.STORY -> resources.getQuantityString(R.plurals.news_stories, count, count)
    ChangeKind.HIGHLIGHT -> resources.getQuantityString(R.plurals.change_highlights, count, count)
    ChangeKind.HIGHLIGHT_TITLE -> getString(R.string.change_highlight_title)
    ChangeKind.CAPTION -> getString(R.string.change_caption)
    ChangeKind.BIO -> getString(R.string.change_bio)
    ChangeKind.NAME -> getString(R.string.change_name)
    ChangeKind.PICTURE -> getString(R.string.change_picture)
}
