package com.savegram.app.data.extractor

import javax.inject.Inject

/** The only part of the extractors the settings screen may touch. */
class FallbackUpdater @Inject internal constructor(private val extractor: YtDlpFallbackExtractor) {
    suspend fun update(): String? = extractor.update()
}
