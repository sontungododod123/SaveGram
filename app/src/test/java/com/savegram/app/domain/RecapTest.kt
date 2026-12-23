package com.savegram.app.domain

import android.net.Uri
import com.savegram.app.data.download.LibraryFile
import com.savegram.app.domain.model.DownloadStatus
import com.savegram.app.domain.model.DownloadTask
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.Platform
import com.savegram.app.ui.library.twins
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RecapTest {
    private fun row(n: Int, day: LocalDate, name: String, caption: String, type: MediaType = MediaType.IMAGE, post: String = "p$n") = DownloadTask(
        id = n.toLong(), mediaKey = "k$n", platform = Platform.TIKTOK, username = name, postId = post, itemIndex = 0, type = type, extractAudio = false,
        url = "", sourceUrl = "", thumbnailUrl = null, caption = caption, takenAt = 0, createdAt = 0, status = DownloadStatus.DONE, outputUri = "content://$n", totalBytes = 10,
        finishedAt = day.atTime(23, 30).toInstant(ZoneOffset.UTC).toEpochMilli(),
    )

    @Test fun lookedBackAtIsTheEndingYearOtherwiseTheMonthBefore() {
        fun at(year: Int, month: Int, day: Int) = Period.at(LocalDate.of(year, month, day)).key
        assertEquals(listOf("2026-10-01", "2026", "2026", "2026-12-01", "2027-02-01"), listOf(at(2026, 11, 5), at(2026, 12, 23), at(2027, 1, 20), at(2027, 1, 21), at(2027, 3, 31)))
        assertEquals(LocalDate.of(2027, 1, 1), Period(LocalDate.of(2026, 1, 1), year = true).end)
    }

    @Test fun aYearIsCountedByPageMonthAndHashtag() {
        val year = Period(LocalDate.of(2026, 1, 1), year = true)
        // Six files of one post have its caption six times, which is one meeting with the hashtag.
        val rows = List(6) { row(it, LocalDate.of(2026, 3, 31), "Lan", "#Bien #bien", post = "album") } +
            List(4) { row(10 + it, LocalDate.of(2026, 12, 31), if (it == 0) "lan" else "minh", "#nui", if (it == 3) MediaType.AUDIO else MediaType.VIDEO) }
        val recap = Recap.of(rows, year, liked = setOf("content://2"), ZoneOffset.UTC)!!
        assertEquals(listOf("Lan" to 7, "minh" to 3), recap.pages.map { it.username to it.files })
        assertEquals(6 to 4, recap.steps[2] to recap.steps[11])
        assertEquals(2, recap.best)
        assertEquals(listOf("#nui" to 4, "#bien" to 1), recap.hashtags)
        assertEquals("content://2", recap.pictures.first())
        assertEquals(9, recap.pictures.size) // a sound cannot be looked at
        assertEquals(100L, recap.bytes)
        assertNull(Recap.of(rows.take(Recap.ENOUGH - 1), year, emptySet(), ZoneOffset.UTC))
    }

    /** What is listed here is about to be deleted, so one of each kind always has to stay. */
    @Test fun theOldestOfEqualFilesIsKept() = runBlocking {
        fun file(name: String, size: Long, at: Long) = LibraryFile(Uri.parse("content://$name"), name, MediaType.IMAGE, "", "nasa", at, size)
        val files = listOf(file("a-new", 5, 30), file("a-old", 5, 10), file("a-mid", 5, 20), file("b", 5, 5), file("c", 7, 1), file("unread-1", 9, 1), file("unread-2", 9, 2), file("empty-1", 0, 1), file("empty-2", 0, 2))
        val asked = mutableListOf<String>()
        val found = twins(files) { file ->
            asked += file.name
            file.name.substringBefore('-').takeIf { it != "unread" }
        }
        assertEquals(listOf("a-mid", "a-new"), found.map { it.name })
        assertEquals("only files with an equal size are read", false, "c" in asked || "empty-1" in asked)
    }
}
