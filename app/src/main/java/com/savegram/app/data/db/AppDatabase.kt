package com.savegram.app.data.db

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Favourite
import com.savegram.app.domain.model.Origin
import com.savegram.app.domain.model.PageChange
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import kotlinx.coroutines.flow.Flow

@Database(
    entities = [DownloadTask::class, PinnedPage::class, PageChange::class, Favourite::class], version = 7,
    autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4), AutoMigration(4, 5), AutoMigration(5, 6), AutoMigration(6, 7)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloads(): DownloadDao
    abstract fun pages(): PageDao
}

@Dao
interface PageDao {
    /** The ones with something new come first. */
    @Query("SELECT * FROM pages ORDER BY fresh + freshStories > 0 DESC, pinnedAt DESC, rowid DESC")
    fun all(): Flow<List<PinnedPage>>

    @Query("SELECT COUNT(*) FROM pages")
    suspend fun count(): Int

    @Query("SELECT * FROM pages WHERE platform = :platform AND username = :username")
    suspend fun get(platform: Platform, username: String): PinnedPage?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(page: PinnedPage)

    @Update
    suspend fun update(page: PinnedPage)

    @Query("DELETE FROM pages WHERE platform = :platform AND username = :username")
    suspend fun delete(platform: Platform, username: String)

    /** Whatever was told before is left out. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun tell(changes: List<PageChange>)

    @Query("SELECT * FROM changes ORDER BY at DESC, id DESC LIMIT 400")
    fun changes(): Flow<List<PageChange>>

    @Query("SELECT COALESCE(MAX(id), 0) FROM changes")
    suspend fun lastChange(): Long

    @Query("UPDATE changes SET seen = 1 WHERE seen = 0")
    suspend fun seeAll()

    @Query("UPDATE changes SET seen = 1 WHERE platform = :platform AND username = :username AND (kind = 'STORY') = :stories")
    suspend fun see(platform: Platform, username: String, stories: Boolean)

    @Query("DELETE FROM changes WHERE platform = :platform AND username = :username")
    suspend fun forget(platform: Platform, username: String)

    @Query("DELETE FROM changes WHERE seen = 1 AND at < :before")
    suspend fun forgetBefore(before: Long)
}

/** Where a saved file is. Null when it was deleted, or when it was only read from a backup. */
data class SavedAt(val mediaKey: String, val outputUri: String?)

/** Whose a file is. */
data class Owner(val outputUri: String?, val fileName: String, val platform: Platform, val username: String)

/** A row whose [DownloadTask.words] are still missing. */
data class Unworded(val id: Long, val username: String, val caption: String, val fileName: String?)

@Dao
interface DownloadDao {
    @Insert
    suspend fun insert(tasks: List<DownloadTask>)

    @Query("SELECT mediaKey FROM downloads WHERE status IN ('QUEUED','RUNNING','PAUSED','DONE')")
    suspend fun knownKeys(): List<String>

    @Query("SELECT mediaKey FROM downloads WHERE status IN ('QUEUED','RUNNING','PAUSED')")
    suspend fun openKeys(): List<String>

    /** A new try takes the place of one that failed. */
    @Query("DELETE FROM downloads WHERE mediaKey IN (:keys) AND status IN ('FAILED','CANCELED')")
    suspend fun deleteFailed(keys: List<String>)

    @Query("UPDATE downloads SET ahead = 1 WHERE mediaKey IN (:keys) AND status = 'QUEUED'")
    suspend fun moveAhead(keys: List<String>)

    /** Returns how many were paused. */
    @Query("UPDATE downloads SET ahead = 1, status = 'QUEUED' WHERE mediaKey IN (:keys) AND status = 'PAUSED'")
    suspend fun resumeAhead(keys: List<String>): Int

    /** Rows that may still go on with a partial file. */
    @Query("SELECT id FROM downloads WHERE status IN ('QUEUED','RUNNING','PAUSED','FAILED')")
    suspend fun openIds(): List<Long>

    /** Puts the files of a post in the place of the row that stood for all of them, unless that was paused or cancelled. */
    @Transaction
    suspend fun expand(id: Long, files: List<DownloadTask>) {
        if (status(id) != DownloadStatus.RUNNING) return
        delete(id)
        val known = knownKeys().toSet()
        val new = files.filter { it.mediaKey !in known }
        deleteFailed(new.map { it.mediaKey })
        insert(new)
    }

    /** Of the files that are on the phone, as far as the app knows. */
    @Query("SELECT DISTINCT mediaKey FROM downloads WHERE status = 'DONE' AND thrown = 0 AND outputUri IS NOT NULL")
    fun doneKeys(): Flow<List<String>>

    /** The same with those that have been deleted since. */
    @Query("SELECT DISTINCT mediaKey FROM downloads WHERE status = 'DONE'")
    suspend fun savedKeys(): List<String>

    @Query("SELECT * FROM downloads WHERE status = 'DONE' ORDER BY id")
    suspend fun finished(): List<DownloadTask>

    /** Of deleted files as well: they may be in the trash, and something made of them may still be there. */
    @Query("SELECT outputUri, fileName, platform, username FROM downloads WHERE status = 'DONE' AND fileName IS NOT NULL ORDER BY id")
    suspend fun owners(): List<Owner>

    @Query("SELECT mediaKey, CASE WHEN thrown THEN NULL ELSE outputUri END AS outputUri FROM downloads WHERE status = 'DONE'")
    suspend fun savedAt(): List<SavedAt>

    @Query("DELETE FROM downloads WHERE mediaKey IN (:keys) AND status = 'DONE'")
    suspend fun deleteSaved(keys: List<String>)

    /** The files of one post, the way they were saved. */
    @Query("SELECT * FROM downloads WHERE platform = :platform AND postId = :postId AND status = 'DONE' AND thrown = 0 AND outputUri IS NOT NULL ORDER BY itemIndex, id")
    suspend fun ofPost(platform: Platform, postId: String): List<DownloadTask>

    @Query("SELECT outputUri, platform, username, postId, itemIndex, type, takenAt FROM downloads WHERE status = 'DONE' AND thrown = 0 AND outputUri IS NOT NULL")
    suspend fun origins(): List<Origin>

    @Query("SELECT * FROM downloads WHERE mediaKey IN (:keys) ORDER BY id")
    fun watch(keys: List<String>): Flow<List<DownloadTask>>

    /** Finished from [from] until before [to], both in milliseconds. */
    @Query("SELECT * FROM downloads WHERE status = 'DONE' AND thrown = 0 AND outputUri IS NOT NULL AND finishedAt >= :from AND finishedAt < :to ORDER BY finishedAt")
    suspend fun savedBetween(from: Long, to: Long): List<DownloadTask>

    @Query("SELECT caption FROM downloads WHERE status = 'DONE' AND thrown = 0 AND outputUri IS NOT NULL AND caption LIKE '%#%'")
    suspend fun taggedCaptions(): List<String>

    /** [words] as in [DownloadTask.words], ready for LIKE. */
    @Query("SELECT outputUri FROM downloads WHERE status = 'DONE' AND thrown = 0 AND outputUri IS NOT NULL AND words LIKE '%' || :words || '%' ESCAPE '\\'")
    suspend fun filesWith(words: String): List<String>

    @Query("SELECT id, username, caption, fileName FROM downloads WHERE words IS NULL LIMIT 500")
    suspend fun unworded(): List<Unworded>

    @Query("UPDATE downloads SET words = :words WHERE id = :id")
    suspend fun setWords(id: Long, words: String)

    @Transaction
    suspend fun setWords(all: List<Pair<Long, String>>) = all.forEach { (id, words) -> setWords(id, words) }

    @Query("SELECT uri FROM favourites")
    fun favourites(): Flow<List<String>>

    @Query("SELECT * FROM favourites")
    suspend fun likes(): List<Favourite>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun favour(file: Favourite)

    @Query("DELETE FROM favourites WHERE uri IN (:uris)")
    suspend fun unfavour(uris: List<String>)

    /** What is not finished, and for a week what has failed. */
    @Query(
        """SELECT * FROM downloads WHERE status IN ('QUEUED','RUNNING','PAUSED')
           OR (status = 'FAILED' AND createdAt > (CAST(strftime('%s', 'now') AS INTEGER) - 604800) * 1000) ORDER BY
           CASE status WHEN 'RUNNING' THEN 0 WHEN 'QUEUED' THEN 1 WHEN 'PAUSED' THEN 1 ELSE 2 END,
           CASE WHEN status IN ('QUEUED','PAUSED') THEN -ahead ELSE 0 END,
           CASE WHEN status IN ('QUEUED','PAUSED') THEN id ELSE -id END LIMIT 30""",
    )
    fun recent(): Flow<List<DownloadTask>>

    @Query("SELECT * FROM downloads WHERE status = 'DONE' AND hidden = 0 AND thrown = 0 AND outputUri IS NOT NULL ORDER BY finishedAt DESC, id DESC LIMIT 12")
    fun saved(): Flow<List<DownloadTask>>

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED','RUNNING')")
    fun left(): Flow<Int>

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'DONE' AND thrown = 0 AND finishedAt >= :millis")
    suspend fun savedSince(millis: Long): Int

    @Query("SELECT COUNT(*) FROM downloads WHERE status = 'QUEUED' AND platform IN (:platforms)")
    suspend fun queuedOf(platforms: Set<Platform>): Int

    @Query("SELECT * FROM downloads WHERE outputUri = :uri AND status = 'DONE' ORDER BY id DESC LIMIT 1")
    suspend fun byFile(uri: String): DownloadTask?

    /** [words] as in [filesWith]; empty for everything. */
    @Query(
        """SELECT * FROM downloads WHERE hidden = 0 AND thrown = 0 AND (:platform IS NULL OR platform = :platform)
           AND (:words = '' OR words LIKE '%' || :words || '%' ESCAPE '\') ORDER BY id DESC LIMIT :limit""",
    )
    fun history(words: String, platform: Platform?, limit: Int): Flow<List<DownloadTask>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: Long): DownloadTask?

    @Query("SELECT status FROM downloads WHERE id = :id")
    suspend fun status(id: Long): DownloadStatus?

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED','RUNNING')")
    suspend fun pending(): Int

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' AND platform NOT IN (:resting) ORDER BY ahead DESC, id LIMIT 1")
    suspend fun nextQueued(resting: Set<Platform>): DownloadTask?

    /** Files of the platforms that are [resting] stay where they are. */
    @Transaction
    suspend fun claimNext(resting: Set<Platform> = emptySet()): DownloadTask? = nextQueued(resting)?.also { setStatus(it.id, DownloadStatus.RUNNING) }

    /** What is saved stays saved: the row on screen is a moment behind this table. */
    @Query("UPDATE downloads SET status = :status, error = NULL WHERE id = :id AND status != 'DONE'")
    suspend fun setStatus(id: Long, status: DownloadStatus)

    /** Somebody wants this one now. */
    @Query("UPDATE downloads SET status = 'QUEUED', error = NULL, ahead = 1 WHERE id = :id")
    suspend fun queueFirst(id: Long)

    /** Only a row that is still running may finish or fail; a pause or cancel that came first wins. */
    @Query("UPDATE downloads SET status = :status, error = :error WHERE id = :id AND status = 'RUNNING'")
    suspend fun leaveRunning(id: Long, status: DownloadStatus, error: ErrorKind?)

    @Query(
        """UPDATE downloads SET status = 'DONE', error = NULL, fileName = :fileName, mime = :mime, outputUri = :uri,
           totalBytes = :bytes, finishedAt = :now, words = :words WHERE id = :id""",
    )
    suspend fun setDone(id: Long, fileName: String, mime: String, uri: String, bytes: Long, now: Long, words: String)

    @Query("UPDATE downloads SET totalBytes = :total WHERE id = :id")
    suspend fun setTotal(id: Long, total: Long)

    @Query("UPDATE downloads SET url = :url, audioUrl = :audioUrl, variant = :variant WHERE id = :id")
    suspend fun setUrl(id: Long, url: String, audioUrl: String?, variant: String?)

    /** Rows left behind by a worker that was stopped or killed. */
    @Query("UPDATE downloads SET status = 'QUEUED' WHERE status = 'RUNNING'")
    suspend fun requeueRunning()

    @Query("UPDATE downloads SET status = 'PAUSED' WHERE status IN ('QUEUED','RUNNING')")
    suspend fun pauseAll()

    @Query("UPDATE downloads SET status = 'PAUSED' WHERE status = 'QUEUED' AND platform = :platform")
    suspend fun pauseAll(platform: Platform)

    @Query("UPDATE downloads SET status = 'QUEUED' WHERE status = 'PAUSED'")
    suspend fun resumeAll()

    @Query("UPDATE downloads SET status = 'QUEUED', error = NULL WHERE status = 'FAILED' AND error NOT IN (:hopeless)")
    suspend fun retryFailed(hopeless: Set<ErrorKind>)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)

    /** Takes a saved file out of the history. */
    @Query("UPDATE downloads SET hidden = 1 WHERE id = :id")
    suspend fun hide(id: Long)

    /** The files at [uris] were deleted, or are back again. */
    @Query("UPDATE downloads SET thrown = :thrown WHERE outputUri IN (:uris) AND status = 'DONE'")
    suspend fun setThrown(uris: List<String>, thrown: Boolean)

    /** Those that are to be downloaded once more. */
    @Query("DELETE FROM downloads WHERE mediaKey IN (:keys) AND status = 'DONE' AND (thrown = 1 OR outputUri IS NULL)")
    suspend fun deleteThrown(keys: List<String>)

    @Query("DELETE FROM downloads WHERE status IN ('PAUSED','CANCELED')")
    suspend fun deletePaused()

    @Query("DELETE FROM downloads WHERE status IN ('FAILED','CANCELED')")
    suspend fun deleteFailed()

    @Query("UPDATE downloads SET hidden = 1 WHERE status = 'DONE'")
    suspend fun hideFinished()

    /** Of a file that is gone nothing has to be known any more but that it was here. */
    @Query("UPDATE downloads SET caption = '', words = '', sourceUrl = '', thumbnailUrl = NULL WHERE status = 'DONE' AND thrown = 1")
    suspend fun forgetThrown()

    @Transaction
    suspend fun clearHistory() {
        deleteFailed()
        hideFinished()
        forgetThrown()
    }
}
