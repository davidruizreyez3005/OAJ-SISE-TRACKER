package mx.sisetracker.data.hearings

import android.Manifest
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.dates.DateDraft
import mx.sisetracker.data.dates.DateType
import mx.sisetracker.data.dates.ReminderTime
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.testing.FakeSiseClient
import mx.sisetracker.testing.Fixtures
import mx.sisetracker.testing.InMemoryPreferences
import mx.sisetracker.testing.inMemoryDatabase
import mx.sisetracker.testing.parseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/**
 * 1183/2025's Captura de Información sets the audiencia incidental for
 * 05/12/2025 at 11:03 (the constitucional one was already held), so its
 * reminder is due at 9:00 on 04/12/2025.
 */
@RunWith(RobolectricTestRunner::class)
class HearingRemindersTest {
    private val zone = ZoneId.of("America/Mexico_City")
    private val client = FakeSiseClient()
    private val settings = SettingsStore(InMemoryPreferences())
    private val reminded = mutableListOf<Pair<String, CaseDate>>()
    private val scheduler = object : ReminderScheduler {
        var at: Long? = null
        var cancelled = false

        override fun scheduleAt(epochMillis: Long, now: Long) {
            at = epochMillis
            cancelled = false
        }

        override fun cancel() {
            at = null
            cancelled = true
        }
    }
    private var now = millis(2025, 12, 4, 8, 0)
    private lateinit var db: SiseDatabase
    private lateinit var cases: CaseRepository
    private lateinit var reminders: HearingReminders

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Before
    fun setUp() = runTest {
        db = inMemoryDatabase()
        cases = CaseRepository(db, client, LookupRepository(client), now = { now })
        cases.save(CaseUrl("1", "767", "1183/2025", "0"), parseCase(Fixtures.CASE_1183))
        reminders = HearingReminders(
            cases,
            settings,
            { case, date, _ -> reminded += case.expediente to date },
            scheduler,
            zone = { zone },
            now = { now },
        )
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `waits for 9 the day before, then reminds once`() = runTest {
        reminders.update()
        assertTrue(reminded.isEmpty())
        assertEquals(millis(2025, 12, 4, 9, 0), scheduler.at)

        now = millis(2025, 12, 4, 9, 0)
        reminders.update()
        reminders.update()

        assertEquals(
            listOf("1183/2025" to CaseDate(DateType.INCIDENTAL, LocalDate.of(2025, 12, 5), LocalTime.of(11, 3))),
            reminded,
        )
        assertNull(scheduler.at)
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun `a hearing whose time has passed isn't announced`() = runTest {
        now = millis(2025, 12, 5, 11, 30)

        reminders.update()

        assertTrue(reminded.isEmpty())
        assertTrue(scheduler.cancelled)
    }

    @Test
    fun `turning reminders off cancels them`() = runTest {
        settings.setHearingReminders(false)
        now = millis(2025, 12, 4, 10, 0)

        reminders.update()

        assertTrue(reminded.isEmpty())
        assertTrue(scheduler.cancelled)
    }

    private fun deadline(days: Int?, hora: LocalTime? = null) =
        DateDraft(DateType.VENCIMIENTO, LocalDate.of(2026, 1, 15), hora, "Contestar la demanda", days)

    @Test
    fun `the user's date is announced when it says, even with hearing reminders off`() = runTest {
        settings.setHearingReminders(false)
        cases.saveDate(NEUN, deadline(days = 3))
        reminders.update()
        assertEquals(millis(2026, 1, 12, 9, 0), scheduler.at)

        now = millis(2026, 1, 12, 9, 1)
        reminders.update()
        reminders.update()

        assertEquals(listOf(DateType.VENCIMIENTO), reminded.map { it.second.type })
        assertNull(scheduler.at)
    }

    @Test
    fun `changing the user's date announces it again, and one without a reminder never is`() = runTest {
        now = millis(2026, 1, 1, 8, 0)
        cases.saveDate(NEUN, deadline(days = 1))
        now = millis(2026, 1, 14, 10, 0)
        reminders.update()
        assertEquals(1, reminded.size)

        val id = db.caseDao().getDates(NEUN).single().id
        cases.saveDate(NEUN, deadline(days = 1).copy(fecha = LocalDate.of(2026, 1, 20)), id)
        reminders.update()
        assertEquals(millis(2026, 1, 19, 9, 0), scheduler.at)

        cases.saveDate(NEUN, deadline(days = null), id)
        reminders.update()
        assertTrue(scheduler.cancelled)
        assertEquals(1, reminded.size)
    }

    @Test
    fun `a date written after its reminder time isn't announced on the spot`() = runTest {
        now = millis(2026, 1, 14, 15, 0)
        cases.saveDate(NEUN, deadline(days = 1))

        reminders.update()

        assertTrue(reminded.isEmpty())
        assertTrue(scheduler.cancelled)
    }

    @Test
    fun `an archived case isn't announced until it's active again`() = runTest {
        cases.saveDate(NEUN, deadline(days = 1))
        cases.setArchived(NEUN, true)
        now = millis(2025, 12, 4, 9, 0)
        reminders.update()
        assertTrue(reminded.isEmpty())
        assertTrue(scheduler.cancelled)

        cases.setArchived(NEUN, false)
        reminders.update()
        assertEquals(listOf(DateType.INCIDENTAL), reminded.map { it.second.type })
        assertEquals(millis(2026, 1, 14, 9, 0), scheduler.at)
    }

    @Test
    fun `turning reminders off and on again doesn't repeat one`() = runTest {
        now = millis(2025, 12, 4, 9, 0)
        reminders.update()
        settings.setHearingReminders(false)
        reminders.update()
        settings.setHearingReminders(true)
        reminders.update()

        assertEquals(1, reminded.size)
    }

    @Test
    fun `a same-day reminder comes before an early date`() {
        val day = LocalDate.of(2026, 1, 15)
        assertEquals(day.atTime(9, 0), ReminderTime.of(day, LocalTime.of(12, 0), 0))
        assertEquals(day.atTime(9, 0), ReminderTime.of(day, null, 0))
        assertEquals(day.atTime(7, 30), ReminderTime.of(day, LocalTime.of(8, 30), 0))
        assertEquals(day.minusDays(1).atTime(23, 30), ReminderTime.of(day, LocalTime.of(0, 30), 0))
        assertEquals(day.minusDays(7).atTime(9, 0), ReminderTime.of(day, LocalTime.of(8, 30), 7))
    }

    @Test
    fun `the reminder of the user's date never shows their words`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        cases.saveDate(NEUN, deadline(days = 1, hora = LocalTime.of(14, 0)))
        val case = checkNotNull(db.caseDao().getCase(NEUN))

        SystemHearingNotifier(context).notifyDate(
            case,
            CaseDate(db.caseDao().getDates(NEUN).single()),
            today = LocalDate.of(2026, 1, 14),
        )

        val notification = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("Vencimiento mañana a las 14:00", notification.extras.getString(NotificationCompat.EXTRA_TITLE))
        assertTrue("Contestar" !in notification.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, notification.visibility)
    }

    @Test
    fun `the reminder shows the hearing, expediente and organo only, privately`() = runTest {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val case = checkNotNull(db.caseDao().getCase("40612904"))

        SystemHearingNotifier(context).notifyDate(
            case,
            CaseDate(DateType.INCIDENTAL, LocalDate.of(2025, 12, 5), LocalTime.of(11, 3)),
            today = LocalDate.of(2025, 12, 4),
        )

        val notification = shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertEquals("Audiencia incidental mañana a las 11:03", notification.extras.getString(NotificationCompat.EXTRA_TITLE))
        assertEquals(
            "1183/2025 · Juzgado Sexto de Distrito en Materia Penal en la Ciudad de México",
            notification.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString(),
        )
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals(SystemHearingNotifier.CHANNEL_ID, notification.channelId)
    }

    private companion object {
        const val NEUN = "40612904"
    }
}
