package com.savegram.app.domain

import com.savegram.app.domain.model.MediaItem
import com.savegram.app.domain.model.MediaType
import com.savegram.app.domain.model.MediaVariant
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.model.Quality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class FileNamerTest {
    private fun name(template: String, user: String = "abc", taken: Long = 1_700_000_000, id: String = "123") =
        FileNamer.name(template, Platform.TIKTOK, user, taken, id, 0, now = 0, zone = ZoneOffset.UTC)

    @Test fun defaultTemplate() = assertEquals("TikTok_abc_20231114_123_1", name(FileNamer.DEFAULT_TEMPLATE))

    @Test fun missingDateFallsBackToNow() = assertEquals("19700101", name("{date}", taken = 0))

    @Test fun theOwnerIsReadFromTheUsualName() {
        assertEquals(Platform.TIKTOK to "a_b__", FileNamer.owner(name(FileNamer.DEFAULT_TEMPLATE, user = "a_b__") + "_2500ms.jpg"))
        assertEquals(null, FileNamer.owner("holiday_20250101_1.jpg"))
    }

    @Test fun unknownTokenIsKept() = assertEquals("{foo}_abc", name("{foo}_{username}"))

    @Test fun valuesAreNotExpandedAgain() = assertEquals("{id}", name("{username}", user = "{id}"))

    @Test fun cannotEscapeTheFolder() {
        val result = name("../../{username}/x", user = "..\\a:b?")
        assertFalse(result.contains('/') || result.contains('\\') || result.startsWith("."))
    }

    @Test fun emptyTemplateStillGivesAName() = assertEquals("TikTok_123_1", name("  "))

    @Test fun longNamesAreCut() = assertTrue(name("{username}", user = "x".repeat(500)).length <= 120)

    @Test fun qualityPick() {
        fun v(w: Int, h: Int, mark: Boolean = false) = MediaVariant("u$w$mark", w, h, watermark = mark)
        val item = MediaItem(
            Platform.TIKTOK, "1", 0, "a", MediaType.VIDEO,
            listOf(v(1080, 1920), v(720, 1280), v(540, 960), v(540, 960, mark = true)), "s",
        )
        assertEquals("u1080false", item.pick(Quality.BEST, false)?.url)
        assertEquals("u720false", item.pick(Quality.HD720, false)?.url)
        assertEquals("u540false", item.pick(Quality.SMALLEST, false)?.url)
        assertEquals("u540true", item.pick(Quality.BEST, true)?.url)
    }
}
