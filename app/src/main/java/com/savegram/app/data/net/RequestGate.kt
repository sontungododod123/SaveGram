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
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Spaces out API calls per platform, and stops them altogether for a while once the platform complains. */
@Singleton
class RequestGate @Inject constructor(private val settings: SettingsRepository) {
    /** What a pause covers. Lists and avatars are limited on their own, which says nothing about stories or single posts. */
    enum class Area { ACCOUNT, LISTS, AVATAR }

    private class Pause(val since: Long, val reason: ErrorKind)

    private class Lane {
        val mutex = Mutex()
        var lastCall = 0L
        val pauses = ConcurrentHashMap<Area, Pause>()
    }

    private val lanes = Platform.entries.associateWith { Lane() }

    /** [guest] requests carry no account, so a pause that protects the account does not hold them back. */
    suspend fun await(
        platform: Platform, gapMs: LongRange = NORMAL, guest: Boolean = false, area: Area = Area.ACCOUNT,
    ) = lanes.getValue(platform).run {
        mutex.withLock {
            val pause = if (guest) null else setOf(Area.ACCOUNT, area).mapNotNull { pauses[it] }.maxByOrNull { it.since }
            if (pause != null && System.currentTimeMillis() < end(pause)) throw paused(pause)
            // Not longer than the gap itself: the phone's clock may have been set back since.
            delay((lastCall + gapMs.random() - System.currentTimeMillis()).coerceIn(0, gapMs.last))
            lastCall = System.currentTimeMillis()
        }
    }

    /** Worked out on every call, so a changed setting also counts for a pause that has already begun. */
    private suspend fun end(pause: Pause): Long = pause.since + settings.settings.first().coolDownMinutes * 60_000L

    private suspend fun paused(pause: Pause) = AppException(pause.reason, "paused after ${pause.reason}", retryAt = end(pause))

    /** Starts a pause and returns the error to throw. A checkpoint concerns the account as a whole, whatever led to it. */
    suspend fun block(platform: Platform, reason: ErrorKind, area: Area = Area.ACCOUNT): AppException {
        val covered = if (reason == ErrorKind.CHECKPOINT) Area.ACCOUNT else area
        AppLog.d("gate", "$platform $covered paused: $reason")
        val pause = Pause(System.currentTimeMillis(), reason)
        lanes.getValue(platform).pauses[covered] = pause
        return paused(pause)
    }

    fun reset(platform: Platform) {
        lanes.getValue(platform).pauses.clear()
    }

    companion object {
        val NORMAL = 800L..2_000L
        val PROFILE_PAGE = 2_000L..5_000L
    }
}
