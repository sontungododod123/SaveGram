package com.savegram.app.data.net

import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.SettingsRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Spaces out API calls per platform, and stops them altogether for a while once the platform complains. */
@Singleton
class RequestGate @Inject constructor(private val settings: SettingsRepository) {
    private class Lane {
        val mutex = Mutex()
        var lastCall = 0L
        @Volatile var blockedAt = 0L
        @Volatile var reason = ErrorKind.RATE_LIMITED
    }

    private val lanes = Platform.entries.associateWith { Lane() }

    /** [guest] requests carry no account, so a pause that protects the account does not hold them back. */
    suspend fun await(platform: Platform, gapMs: LongRange = NORMAL, guest: Boolean = false) = lanes.getValue(platform).run {
        mutex.withLock {
            if (!guest && System.currentTimeMillis() < blockedUntil(blockedAt)) throw AppException(reason, "paused after ${reason.name}")
            delay((lastCall + gapMs.random() - System.currentTimeMillis()).coerceAtLeast(0))
            lastCall = System.currentTimeMillis()
        }
    }

    /** Worked out on every call, so a changed setting also counts for a pause that has already begun. */
    private suspend fun blockedUntil(blockedAt: Long): Long =
        if (blockedAt == 0L) 0 else blockedAt + settings.settings.first().coolDownMinutes * 60_000L

    fun block(platform: Platform, reason: ErrorKind) {
        AppLog.d("gate", "$platform paused: $reason")
        lanes.getValue(platform).let {
            it.reason = reason
            it.blockedAt = System.currentTimeMillis()
        }
    }

    fun reset(platform: Platform) {
        lanes.getValue(platform).blockedAt = 0
    }

    companion object {
        val NORMAL = 800L..2_000L
        val PROFILE_PAGE = 2_000L..5_000L
    }
}
