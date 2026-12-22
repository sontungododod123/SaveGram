package com.savegram.app.domain

import java.text.Normalizer

private val ACCENTS = Regex("""\p{Mn}+""")

/** Small letters without accents, so that "dep" finds "Đẹp". */
fun String.plain(): String = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(ACCENTS, "").replace('đ', 'd')
