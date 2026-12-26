package com.savegram.app.data.net

import android.content.Context
import androidx.core.content.edit
import com.savegram.app.data.log.AppLog
import com.savegram.app.domain.model.AppException
import com.savegram.app.domain.model.ErrorKind
import com.savegram.app.domain.model.Platform
import com.savegram.app.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Spaces out API calls per platform, and stops them altogether for a while once the platform complains. */
@Singleton
class RequestGate @Inject constructor(private val settings: SettingsRepository, @ApplicationContext context: Context) {
    /** What a pause covers. Lists and avatars are limited on their own, which says nothing about stories or single posts. */
    enum class Area { ACCOUNT, LISTS, PEOPLE, AVATAR }

    private class Pause(val since: Long, val reason: ErrorKind)

    private class Lane {
        val mutex = Mutex()
        var lastCall = 0L
        var lastGuestCall = 0L
        val pauses = ConcurrentHashMap<Area, Pause>()
    }

    /** Android ends apps in the background all the time, and a pause must not end along with them. */
    private val stored by lazy { context.getSharedPreferences("pauses", Context.MODE_PRIVATE) }
    private fun name(platform: Platform, area: Area) = "$platform/$area"

    private val lanes by lazy {
        Platform.entries.associateWith { platform ->
            Lane().apply {
                Area.entries.forEach { area ->
                    val (since, reason) = stored.getString(name(platform, area), null)?.split(' ')?.takeIf { it.size == 2 } ?: return@forEach
                    pauses[area] = Pause((since.toLongOrNull() ?: 0).coerceAtMost(System.currentTimeMillis()), ErrorKind.entries.find { it.name == reason } ?: ErrorKind.RATE_LIMITED)
                }
            }
        }
    }

    /** Changes whenever a pause begins or is lifted. */
    private val changes = MutableStateFlow(0)

    /** The platforms whose account rests, and until when, in epoch milliseconds. The end may have passed already. */
    val resting: Flow<Map<Platform, Long>> = combine(changes, settings.settings.map { it.coolDownMinutes }.distinctUntilChanged()) { _, minutes ->
        lanes.mapNotNull { (platform, lane) -> lane.pauses[Area.ACCOUNT]?.let { platform to it.since + minutes * 60_000L } }.toMap()
    }

    /** [guest] requests carry no account, so a pause that protects the account does not hold them back. */
    suspend fun await(
        platform: Platform, gapMs: LongRange = NORMAL, guest: Boolean = false, area: Area = Area.ACCOUNT,
    ) = lanes.getValue(platform).run {
        mutex.withLock {
            val pause = if (guest) null else setOf(Area.ACCOUNT, area).mapNotNull { pauses[it] }.maxByOrNull { it.since }
            if (pause != null && System.currentTimeMillis() < end(pause)) throw paused(pause)
            // The gaps protect the account, so what a guest asked just before is no reason for it to wait.
            val before = if (guest) lastGuestCall else lastCall
            // Not longer than the gap itself: the phone's clock may have been set back since.
            delay((before + gapMs.random() - System.currentTimeMillis()).coerceIn(0, gapMs.last))
            if (guest) lastGuestCall = System.currentTimeMillis() else lastCall = System.currentTimeMillis()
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
        stored.edit { putString(name(platform, covered), "${pause.since} ${pause.reason}") }
        changes.update { it + 1 }
        return paused(pause)
    }

    fun reset(platform: Platform) {
        lanes.getValue(platform).pauses.clear()
        stored.edit { Area.entries.forEach { remove(name(platform, it)) } }
        changes.update { it + 1 }
    }

    companion object {
        val NORMAL = 800L..2_000L
        val PROFILE_PAGE = 2_000L..5_000L
    }
}
