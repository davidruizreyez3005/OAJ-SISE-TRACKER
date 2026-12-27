package mx.sisetracker.data.check

import java.time.LocalDateTime
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckScheduleTest {
    private val eight = LocalTime.of(8, 0)
    private val six = LocalTime.of(18, 0)

    private fun day(day: Int, hour: Int, minute: Int = 0) = LocalDateTime.of(2027, 1, day, hour, minute)

    @Test
    fun `once a day runs at its hour`() {
        val schedule = CheckSchedule(first = eight)

        assertEquals(day(4, 8), schedule.nextAfter(day(4, 7), lastRun = null))
        assertEquals(day(5, 8), schedule.nextAfter(day(4, 8), lastRun = day(4, 8)))
        // Android started it hours late: the next one is still at its hour.
        assertEquals(day(5, 8), schedule.nextAfter(day(4, 17, 30), lastRun = day(4, 17, 25)))
    }

    @Test
    fun `twice a day alternates between both times`() {
        val schedule = CheckSchedule(twiceDaily = true, first = eight, second = six)

        assertEquals(day(4, 18), schedule.nextAfter(day(4, 8, 5), lastRun = day(4, 8)))
        assertEquals(day(5, 8), schedule.nextAfter(day(4, 18, 5), lastRun = day(4, 18)))
    }

    @Test
    fun `every few days counts from the last check`() {
        val schedule = CheckSchedule(everyDays = 3, first = eight)

        assertEquals(day(7, 8), schedule.nextAfter(day(4, 8, 5), lastRun = day(4, 8, 1)))
        assertEquals(day(4, 8), schedule.nextAfter(day(4, 7), lastRun = null))
    }

    @Test
    fun `changing the hour doesn't add a second check the same day`() {
        val afternoon = CheckSchedule(first = LocalTime.of(14, 0))

        assertEquals(day(5, 14), afternoon.nextAfter(day(4, 9), lastRun = day(4, 8)))
    }

    @Test
    fun `two daily checks need four hours between them, across midnight too`() {
        fun apart(first: LocalTime, second: LocalTime) = CheckSchedule(twiceDaily = true, first = first, second = second).timesAreApart

        assertTrue(apart(eight, six))
        assertTrue(apart(six, eight))
        assertFalse(apart(eight, LocalTime.of(11, 59)))
        assertFalse(apart(LocalTime.of(23, 0), LocalTime.of(1, 0)))
        assertTrue(CheckSchedule(first = eight, second = eight).timesAreApart)
    }
}
