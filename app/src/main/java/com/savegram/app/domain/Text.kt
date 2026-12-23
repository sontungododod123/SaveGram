package com.savegram.app.domain

import java.text.Normalizer

private val ACCENTS = Regex("""\p{Mn}+""")

/** Small letters without accents, so that "dep" finds "Đẹp". */
fun String.plain(): String = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(ACCENTS, "").replace('đ', 'd')

/** What a search for a saved file goes through. */
fun words(username: String, caption: String, fileName: String?): String = listOfNotNull(username, caption, fileName).joinToString("\n").plain()

private val HASHTAG = Regex("#[\\p{L}\\p{N}\\p{M}_]+")

fun hashtags(caption: String): List<String> = HASHTAG.findAll(caption).map { it.value }.distinct().toList()
