package com.savegram.app.domain

import com.savegram.app.domain.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {
    @Test fun latestFirstWithoutDuplicates() {
        val s = AppSettings()
            .withSearches(listOf("https://www.instagram.com/demo/?igsh=abc"))
            .withSearches(listOf("https://www.tiktok.com/@demo"))
            .withSearches(listOf("instagram.com/demo"))
        assertEquals(listOf("instagram.com/demo", "https://www.tiktok.com/@demo"), s.searches)
        assertEquals(30, s.withSearches(List(50) { "https://www.tiktok.com/@user$it" }).searches.size)
    }
}
