package com.defang.launcher.service.accessibility

/** What [DefangAccessibilityService] should do with a session row found open on reconnect. */
sealed interface RecoveryAction {
    /** App still in front with time left — resume the HUD for [remainingMs],
     *  with the dead time added to the row's paused total. */
    data class Resume(val remainingMs: Long, val pausedMs: Long) : RecoveryAction

    /** App still in front and the limit was already used up. */
    data object ExpireNow : RecoveryAction

    /** App no longer in front, or the service was down past the resume grace —
     *  close the row at [endTime], no end card, no cooldown. */
    data class Close(val endTime: Long) : RecoveryAction
}

/**
 * Decides how to treat a session left open by process death (issue #20) or a
 * leaked row (issue #44). An open row alone says nothing about whether the
 * user is still in that app — trusting it showed a days-long session on the
 * end card after a reinstall — so the live foreground app decides.
 *
 * Time after the row's lastSeenAt is never use (issue #110): the service was
 * dead and can't know what was in front. It is treated like a pause.
 */
object SessionRecovery {

    /**
     * [pausedMs] is time the row already spent paused (issue #60); it never
     * counts against the limit. [lastSeenAt] is 0 on rows from before v11,
     * which count up to [now]. A gap longer than [graceMs] ends the session
     * like an equally long pause does, so killing the service doesn't keep an
     * unlocked session around forever.
     */
    fun decide(
        startTime: Long,
        limitMs: Long,
        now: Long,
        appInForeground: Boolean,
        pausedMs: Long = 0L,
        lastSeenAt: Long = 0L,
        graceMs: Long = Long.MAX_VALUE,
    ): RecoveryAction {
        val close = RecoveryAction.Close(cappedEnd(startTime, limitMs, now, pausedMs, lastSeenAt))
        if (!appInForeground) return close
        val seen = lastUse(startTime, now, lastSeenAt)
        val remaining = limitMs - (seen - startTime - pausedMs)
        val deadMs = now - seen
        return when {
            remaining <= 0L -> RecoveryAction.ExpireNow
            deadMs > graceMs -> close
            else -> RecoveryAction.Resume(remaining, pausedMs + deadMs)
        }
    }

    /** A stale row never counts for more than its limit — the HUD would have ended it there. */
    fun cappedEnd(
        startTime: Long,
        limitMs: Long,
        now: Long,
        pausedMs: Long = 0L,
        lastSeenAt: Long = 0L,
    ): Long = minOf(lastUse(startTime, now, lastSeenAt), startTime + limitMs + pausedMs)

    /** The last moment that can count as use. Clamped in case the clock was changed. */
    private fun lastUse(startTime: Long, now: Long, lastSeenAt: Long): Long =
        if (lastSeenAt == 0L) now else lastSeenAt.coerceIn(startTime, maxOf(startTime, now))
}
