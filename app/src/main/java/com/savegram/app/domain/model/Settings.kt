package com.savegram.app.domain.model

import com.savegram.app.domain.FileNamer

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val folder: String = "SaveGram",
    val nameTemplate: String = FileNamer.DEFAULT_TEMPLATE,
    val parallel: Int = 3,
    val quality: Quality = Quality.BEST,
    val watermark: Boolean = false,
    val wifiOnly: Boolean = false,
    val autoDownloadOnShare: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val debugLog: Boolean = false,
)

data class Account(val platform: Platform, val userId: String, val username: String, val active: Boolean)
