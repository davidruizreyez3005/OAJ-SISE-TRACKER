package mx.sisetracker.data.check

import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * When the automatic check runs (Ajustes → "Revisión automática"): twice a
 * day at [first] and [second], or at [first] every [everyDays] days.
 */
data class CheckSchedule(
    val everyDays: Int = 1,
    val twiceDaily: Boolean = false,
    val first: LocalTime = DEFAULT_FIRST,
    /** Only used when [twiceDaily]. */
    val second: LocalTime = DEFAULT_SECOND,
) {
    val times: List<LocalTime> get() = if (twiceDaily) listOf(first, second).sorted() else listOf(first)

    /**
     * The least time between two checks (hard rule 3). Shorter than the
     * interval itself, because Android may start a check late and the next
     * one is still due at its own hour.
     */
    val minGap: Duration
        get() = if (twiceDaily) Duration.ofHours(3) else Duration.ofDays(everyDays.toLong()).minusHours(10)

    /** Both times leave [MIN_APART] between checks, midnight included. */
    val timesAreApart: Boolean
        get() {
            if (!twiceDaily) return true
            val between = Duration.between(times[0], times[1])
            return between >= MIN_APART && Duration.ofDays(1) - between >= MIN_APART
        }

    /** The next scheduled time after [now] that also leaves [minGap] since [lastRun]. */
    fun nextAfter(now: LocalDateTime, lastRun: LocalDateTime?): LocalDateTime {
        val earliest = lastRun?.plus(minGap)
        return generateSequence(now.toLocalDate()) { it.plusDays(1) }
            .flatMap { day -> times.asSequence().map(day::atTime) }
            .first { it > now && (earliest == null || it >= earliest) }
    }

    companion object {
        val DEFAULT_FIRST: LocalTime = LocalTime.of(8, 0)
        val DEFAULT_SECOND: LocalTime = LocalTime.of(18, 0)
        val MIN_APART: Duration = Duration.ofHours(4)
    }
}
