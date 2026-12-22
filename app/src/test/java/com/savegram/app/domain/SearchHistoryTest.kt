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
        // Facebook keeps the number of a post behind the "?".
        val facebook = listOf(
            "https://www.facebook.com/watch/?v=1167305395752889", "https://www.facebook.com/photo/?fbid=1234567890",
            "https://www.facebook.com/profile.php?id=100000000001",
        )
        assertEquals(facebook, AppSettings().withSearches(facebook).searches)
        assertEquals(30, s.withSearches(List(50) { "https://www.tiktok.com/@user$it" }).searches.size)
    }
}
