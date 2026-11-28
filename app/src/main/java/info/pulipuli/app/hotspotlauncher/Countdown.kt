package info.pulipuli.app.hotspotlauncher

internal const val DEFAULT_MINUTES = 240
internal const val MAX_MINUTES = 24 * 60

internal fun countdownDeadline(minutes: Int, now: Long): Long =
    if (minutes == 0) 0 else now + minutes * 60_000L

internal fun customMinutes(hours: Int, minutes: Int): Int? {
    if (hours !in 0..24 || minutes !in 0..59) return null
    return (hours * 60 + minutes).takeIf { it in 1..MAX_MINUTES }
}

internal fun remainingSeconds(deadline: Long, now: Long): Long =
    if (deadline > now) (deadline - now + 999) / 1000 else 0
