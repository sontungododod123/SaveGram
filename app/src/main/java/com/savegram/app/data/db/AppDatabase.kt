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
import com.savegram.app.domain.model.PinnedPage
import com.savegram.app.domain.model.Platform
import kotlinx.coroutines.flow.Flow

@Database(
    entities = [DownloadTask::class, PinnedPage::class], version = 4,
    autoMigrations = [AutoMigration(1, 2), AutoMigration(2, 3), AutoMigration(3, 4)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun downloads(): DownloadDao
    abstract fun pages(): PageDao
}

@Dao
interface PageDao {
    /** The ones with something new come first. */
    @Query("SELECT * FROM pages ORDER BY fresh > 0 DESC, pinnedAt DESC, rowid DESC")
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
}

@Dao
interface DownloadDao {
    @Insert
    suspend fun insert(tasks: List<DownloadTask>)

    @Query("SELECT mediaKey FROM downloads WHERE status IN ('QUEUED','RUNNING','PAUSED','DONE')")
    suspend fun knownKeys(): List<String>

    @Query("SELECT mediaKey FROM downloads WHERE status IN ('QUEUED','RUNNING')")
    suspend fun activeKeys(): List<String>

    /** Rows that may still go on with a partial file. */
    @Query("SELECT id FROM downloads WHERE status IN ('QUEUED','RUNNING','PAUSED','FAILED')")
    suspend fun openIds(): List<Long>

    /** Puts the files of a post in the place of the row that stood for all of them, unless that was paused or cancelled. */
    @Transaction
    suspend fun expand(id: Long, files: List<DownloadTask>) {
        if (status(id) != DownloadStatus.RUNNING) return
        delete(id)
        val known = knownKeys().toSet()
        insert(files.filter { it.mediaKey !in known })
    }

    @Query("SELECT DISTINCT mediaKey FROM downloads WHERE status = 'DONE'")
    fun doneKeys(): Flow<List<String>>

    @Query(
        """SELECT * FROM downloads ORDER BY
           CASE status WHEN 'RUNNING' THEN 0 WHEN 'QUEUED' THEN 1 WHEN 'PAUSED' THEN 1 ELSE 2 END,
           CASE WHEN status IN ('QUEUED','PAUSED') THEN id ELSE -id END LIMIT 30""",
    )
    fun recent(): Flow<List<DownloadTask>>

    @Query("SELECT * FROM downloads WHERE status = 'DONE' ORDER BY finishedAt DESC, id DESC LIMIT 12")
    fun saved(): Flow<List<DownloadTask>>

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED','RUNNING')")
    fun left(): Flow<Int>

    @Query("SELECT * FROM downloads WHERE outputUri = :uri AND status = 'DONE' ORDER BY id DESC LIMIT 1")
    suspend fun byFile(uri: String): DownloadTask?

    // shortcut: the list stops at 1000 rows, older ones are reachable through search; use Paging if that is not enough.
    @Query(
        """SELECT * FROM downloads WHERE (:platform IS NULL OR platform = :platform)
           AND (username LIKE '%' || :query || '%' OR caption LIKE '%' || :query || '%' OR fileName LIKE '%' || :query || '%')
           ORDER BY id DESC LIMIT 1000""",
    )
    fun history(query: String, platform: Platform?): Flow<List<DownloadTask>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun get(id: Long): DownloadTask?

    @Query("SELECT status FROM downloads WHERE id = :id")
    suspend fun status(id: Long): DownloadStatus?

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED','RUNNING')")
    suspend fun pending(): Int

    @Query("SELECT * FROM downloads WHERE status = 'QUEUED' ORDER BY id LIMIT 1")
    suspend fun nextQueued(): DownloadTask?

    @Transaction
    suspend fun claimNext(): DownloadTask? = nextQueued()?.also { setStatus(it.id, DownloadStatus.RUNNING) }

    @Query("UPDATE downloads SET status = :status, error = NULL WHERE id = :id")
    suspend fun setStatus(id: Long, status: DownloadStatus)

    /** Only a row that is still running may finish or fail; a pause or cancel that came first wins. */
    @Query("UPDATE downloads SET status = :status, error = :error WHERE id = :id AND status = 'RUNNING'")
    suspend fun leaveRunning(id: Long, status: DownloadStatus, error: ErrorKind?)

    @Query(
        """UPDATE downloads SET status = 'DONE', error = NULL, fileName = :fileName, mime = :mime, outputUri = :uri,
           totalBytes = :bytes, finishedAt = :now WHERE id = :id""",
    )
    suspend fun setDone(id: Long, fileName: String, mime: String, uri: String, bytes: Long, now: Long)

    @Query("UPDATE downloads SET totalBytes = :total WHERE id = :id")
    suspend fun setTotal(id: Long, total: Long)

    @Query("UPDATE downloads SET url = :url, audioUrl = :audioUrl, variant = :variant WHERE id = :id")
    suspend fun setUrl(id: Long, url: String, audioUrl: String?, variant: String?)

    /** Rows left behind by a worker that was stopped or killed. */
    @Query("UPDATE downloads SET status = 'QUEUED' WHERE status = 'RUNNING'")
    suspend fun requeueRunning()

    @Query("UPDATE downloads SET status = 'PAUSED' WHERE status IN ('QUEUED','RUNNING')")
    suspend fun pauseAll()

    @Query("UPDATE downloads SET status = 'QUEUED' WHERE status = 'PAUSED'")
    suspend fun resumeAll()

    @Query("UPDATE downloads SET status = 'QUEUED', error = NULL WHERE status = 'FAILED' AND error NOT IN (:hopeless)")
    suspend fun retryFailed(hopeless: Set<ErrorKind>)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM downloads WHERE outputUri IN (:uris) AND status = 'DONE'")
    suspend fun deleteFiles(uris: List<String>)

    @Query("DELETE FROM downloads WHERE status IN ('DONE','FAILED','CANCELED')")
    suspend fun deleteFinished()
}
