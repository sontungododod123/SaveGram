package com.savegram.app.data.net

import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Platform
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/** Spaces out API calls per platform, and stops them altogether for a while once the platform complains. */
@Singleton
class RequestGate @Inject constructor() {
    private class Lane {
        val mutex = Mutex()
        var lastCall = 0L
        @Volatile var blockedUntil = 0L
        @Volatile var reason = ErrorKind.RATE_LIMITED
    }

    private val lanes = Platform.entries.associateWith { Lane() }

    /** [guest] requests carry no account, so a pause that protects the account does not hold them back. */
    suspend fun await(platform: Platform, gapMs: LongRange = NORMAL, guest: Boolean = false) = lanes.getValue(platform).run {
        mutex.withLock {
            if (!guest && System.currentTimeMillis() < blockedUntil) throw AppException(reason, "paused after ${reason.name}")
            delay((lastCall + gapMs.random() - System.currentTimeMillis()).coerceAtLeast(0))
            lastCall = System.currentTimeMillis()
        }
    }

    fun block(platform: Platform, reason: ErrorKind) {
        AppLog.d("gate", "$platform blocked for ${COOL_DOWN_MS / 60_000} min: $reason")
        lanes.getValue(platform).let {
            it.reason = reason
            it.blockedUntil = System.currentTimeMillis() + COOL_DOWN_MS
        }
    }

    fun reset(platform: Platform) {
        lanes.getValue(platform).blockedUntil = 0
    }

    companion object {
        val NORMAL = 800L..2_000L
        val PROFILE_PAGE = 2_000L..5_000L
        private const val COOL_DOWN_MS = 10 * 60_000L
    }
}
