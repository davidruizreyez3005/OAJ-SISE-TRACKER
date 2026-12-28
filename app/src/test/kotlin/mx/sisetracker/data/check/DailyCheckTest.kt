package mx.sisetracker.data.check

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import androidx.core.app.NotificationCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.data.net.PortalBusyException
import mx.sisetracker.data.net.PortalError
import mx.sisetracker.data.net.SiseHttpException
import mx.sisetracker.data.settings.CheckReport
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.testing.FakeSiseClient
import mx.sisetracker.testing.Fixtures
import mx.sisetracker.testing.InMemoryPreferences
import mx.sisetracker.testing.inMemoryDatabase
import mx.sisetracker.testing.parseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class DailyCheckTest {
    private val neun = "40612904"
    private val url = CaseUrl("1", "767", "1183/2025", "0")
    private val page = parseCase(Fixtures.CASE_1183)
    private val caseGet = "GET ${url.toUrl()}"
    private val sintesis38 =
        "GET https://www.dgej.cjf.gob.mx/siseinternet/Actuaria/VerAcuerdo.aspx?listaAcOrd=38&listaCatOrg=767&listaNeun=40612904&listaAsuId=1&listaExped=1183/2025&listaFAuto=31/08/2026&listaFPublicacion=01/09/2026"

    private val client = FakeSiseClient().apply {
        onGet = { if ("VerAcuerdo" in it) Fixtures.load(Fixtures.SINTESIS_1183_38) else Fixtures.load(Fixtures.CASE_1183) }
    }
    private val settings = SettingsStore(InMemoryPreferences())
    private val notified = mutableListOf<Pair<String, Int>>()
    private var now = TimeUnit.DAYS.toMillis(100)
    private lateinit var db: SiseDatabase
    private lateinit var repository: CaseRepository
    private lateinit var check: DailyCheck

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        repository = CaseRepository(db, client, LookupRepository(client))
        check = DailyCheck(repository, settings, { case, count -> notified += case.expediente to count }, now = { now })
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `new acuerdos are notified once per case and truncated ones get their sintesis`() = runTest {
        // Saved before ordenes 4 (complete résumé) and 38 (truncated) were published.
        repository.save(url, page.copy(acuerdos = page.acuerdos.filterNot { it.orden == 4 || it.orden == 38 }))

        val outcome = check.run()

        assertEquals(DailyCheck.Outcome.Done(checkedCases = 1, notifiedCases = 1), outcome)
        assertEquals(listOf("1183/2025" to 2), notified)
        // One case page, then only the truncated new acuerdo's síntesis.
        assertEquals(listOf(caseGet, sintesis38), client.requests)
        assertTrue(db.caseDao().getAcuerdo(neun, 38)?.sintesis.orEmpty().startsWith("Ciudad de México"))
        assertEquals(now, settings.lastBackgroundCheckAt.first())
    }

    @Test
    fun `imported links load one by one after the saved cases, without notifying`() = runTest {
        repository.importLinks(listOf(url))

        val outcome = check.run()

        assertEquals(DailyCheck.Outcome.Done(checkedCases = 0, notifiedCases = 0, loadedImports = 1), outcome)
        assertEquals(listOf(caseGet), client.requests)
        assertTrue(notified.isEmpty())
        assertTrue(repository.observePending().first().isEmpty())
        assertEquals("1183/2025", db.caseDao().getCase(neun)?.expediente)
    }

    @Test
    fun `the check records what it did for Ajustes, and then updates the hearing reminders`() = runTest {
        var hearingsUpdated = 0
        check = DailyCheck(repository, settings, { _, _ -> }, now = { now }, afterCheck = { hearingsUpdated++ })
        repository.save(url, page.copy(acuerdos = page.acuerdos.filterNot { it.orden == 4 }))

        check.run()

        assertEquals(
            CheckReport(startedAt = now, finishedAt = now, total = 1, checked = 1, notified = 1, loaded = 0, error = null),
            settings.lastCheckReport.first(),
        )
        assertEquals(1, hearingsUpdated)
    }

    @Test
    fun `a stopped check records the error`() = runTest {
        repository.save(url, page)
        client.onGet = { throw IOException("offline") }

        check.run()

        val report = settings.lastCheckReport.first()
        assertEquals(PortalError.NETWORK.name, report?.error)
        assertEquals(0, report?.checked)
        assertEquals(1, report?.total)
    }

    @Test
    fun `no new acuerdos means no notification and no sintesis requests`() = runTest {
        repository.save(url, page)

        check.run()

        assertTrue(notified.isEmpty())
        assertEquals(listOf(caseGet), client.requests)
    }

    @Test
    fun `at most one check per day`() = runTest {
        repository.save(url, page)
        check.run()
        now += TimeUnit.HOURS.toMillis(12)

        assertEquals(DailyCheck.Outcome.Skipped, check.run())
        assertEquals(1, client.requests.size)

        now += TimeUnit.HOURS.toMillis(12)
        check.run()
        assertEquals(2, client.requests.size)
    }

    @Test
    fun `the interval setting spaces checks further`() = runTest {
        repository.save(url, page)
        settings.setCheckSchedule(CheckSchedule(everyDays = 3))
        check.run()
        now += TimeUnit.DAYS.toMillis(2)

        assertEquals(DailyCheck.Outcome.Skipped, check.run())
        assertEquals(1, client.requests.size)
    }

    @Test
    fun `a disabled check makes no requests`() = runTest {
        repository.save(url, page)
        settings.setDailyCheckEnabled(false)

        assertEquals(DailyCheck.Outcome.Skipped, check.run())
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun `no connection stops the run instead of trying every case`() = runTest {
        repository.save(url, page)
        repository.save(CaseUrl("11", "18", "293/2026", "0"), page.copy(neun = "42423129", expediente = "293/2026"))
        client.onGet = { throw IOException("offline") }

        assertEquals(DailyCheck.Outcome.Stopped(PortalError.NETWORK), check.run())
        assertEquals(1, client.requests.size)
    }

    @Test
    fun `one slow case is skipped, two in a row stop the check`() = runTest {
        repository.save(url, page)
        val urls = listOf(url, CaseUrl("11", "18", "293/2026", "0"), CaseUrl("11", "18", "294/2026", "0"))
        repository.save(urls[1], page.copy(neun = "2", expediente = "293/2026"))
        repository.save(urls[2], page.copy(neun = "3", expediente = "294/2026"))
        val order = repository.getCases().map { "GET ${it.caseUrl}" }

        client.onGet = { if ("GET $it" == order[0]) throw SocketTimeoutException("timeout") else throw SiseHttpException(500, it) }
        assertEquals(DailyCheck.Outcome.Done(checkedCases = 0, notifiedCases = 0), check.run())
        assertEquals(order, client.requests)

        client.requests.clear()
        now += TimeUnit.DAYS.toMillis(1)
        client.onGet = { throw PortalBusyException("slow") }
        assertEquals(DailyCheck.Outcome.Stopped(PortalError.BUSY), check.run())
        assertEquals(order.take(2), client.requests)
        assertEquals(PortalError.BUSY.name, settings.lastCheckReport.first()?.error)
    }

    @Test
    fun `the notification shows only expediente, organo and count, privately`() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val case = CaseEntity(
            neun, "767", "1", "0", "1183/2025",
            "Juzgado Sexto de Distrito en Materia Penal en la Ciudad de México", "Amparo Indirecto",
            "", 5, url.toUrl(), 0, 0,
        )

        SystemNewAcuerdosNotifier(context).notifyNewAcuerdos(case, 2)

        val manager = context.getSystemService(NotificationManager::class.java)
        val notification = shadowOf(manager).allNotifications.single()
        val extras = notification.extras
        assertEquals("2 acuerdos nuevos en 1183/2025", extras.getString(NotificationCompat.EXTRA_TITLE))
        assertEquals(case.organoName, extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, notification.visibility)
        assertEquals(null, notification.publicVersion)
        assertFalse(extras.keySet().any { it == NotificationCompat.EXTRA_BIG_TEXT })
    }

    @Test
    fun `several cases with news are grouped under one summary`() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifier = SystemNewAcuerdosNotifier(context)
        val case = CaseEntity(neun, "767", "1", "0", "1183/2025", "Juzgado Sexto", "Amparo Indirecto", "", 5, url.toUrl(), 0, 0)

        notifier.notifyNewAcuerdos(case, 2)
        notifier.notifyNewAcuerdos(case.copy(neun = "42423129", expediente = "293/2026"), 1)

        val manager = context.getSystemService(NotificationManager::class.java)
        val summary = shadowOf(manager).allNotifications.single { it.flags and Notification.FLAG_GROUP_SUMMARY != 0 }
        assertEquals("2 expedientes con acuerdos nuevos", summary.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, summary.visibility)
        assertEquals(3, shadowOf(manager).allNotifications.size)
    }

    @Test
    fun `a check twice a day can run again in the afternoon`() = runTest {
        repository.save(url, page)
        settings.setCheckSchedule(CheckSchedule(twiceDaily = true))
        check.run()
        now += TimeUnit.HOURS.toMillis(10)

        assertEquals(DailyCheck.Outcome.Done(checkedCases = 1, notifiedCases = 0), check.run())
        now += TimeUnit.HOURS.toMillis(2)
        assertEquals(DailyCheck.Outcome.Skipped, check.run())
    }

    private suspend fun saveThree(): List<String> {
        listOf("293/2026" to "2", "294/2026" to "3").forEach { (expediente, id) ->
            repository.save(CaseUrl("11", "18", expediente, "0"), page.copy(neun = id, expediente = expediente))
        }
        repository.save(url, page)
        return repository.getCases().map { it.expediente }
    }

    private fun checkWithFailures(failures: MutableList<Pair<List<String>, PortalError?>>) =
        DailyCheck(repository, settings, { _, _ -> }, { expedientes, error -> failures += expedientes to error }, now = { now })

    @Test
    fun `cases that couldn't be updated are reported, a clean check clears the notice`() = runTest {
        repository.save(url, page)
        repository.save(CaseUrl("11", "18", "293/2026", "0"), page.copy(neun = "2", expediente = "293/2026"))
        val failures = mutableListOf<Pair<List<String>, PortalError?>>()
        client.onGet = { if ("293/2026" in it) Fixtures.load(Fixtures.CASE_NOT_FOUND) else Fixtures.load(Fixtures.CASE_1183) }

        checkWithFailures(failures).run()
        assertEquals(listOf(listOf("293/2026") to null), failures)
        assertEquals(listOf("293/2026"), settings.lastCheckReport.first()?.failed)

        repository.delete("2")
        now += TimeUnit.DAYS.toMillis(1)
        checkWithFailures(failures).run()
        assertEquals(emptyList<String>() to null, failures.last())
    }

    @Test
    fun `a stopped check reports the cases it didn't reach, and the next one starts with them`() = runTest {
        val expedientes = saveThree()
        val failures = mutableListOf<Pair<List<String>, PortalError?>>()
        client.onGet = { throw PortalBusyException("slow") }

        checkWithFailures(failures).run()
        assertEquals(expedientes.toSet(), failures.single().first.toSet())
        assertEquals(PortalError.BUSY, failures.single().second)

        client.requests.clear()
        now += TimeUnit.DAYS.toMillis(1)
        checkWithFailures(failures).run()
        assertTrue(expedientes[2] in client.requests.first())
    }

    @Test
    fun `a check that runs out of time leaves the rest for the next one`() = runTest {
        saveThree()
        client.onGet = {
            now += DailyCheck.BUDGET_MILLIS
            throw SiseHttpException(500, it)
        }

        assertEquals(DailyCheck.Outcome.OutOfTime, check.run())
        assertEquals(1, client.requests.size)
        assertEquals(3, settings.lastCheckReport.first()?.failed?.size)
    }

    @Test
    fun `the failure notice shows expedientes and the reason, privately, and goes away`() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifier = SystemFailedUpdatesNotifier(context)

        notifier.notifyFailedUpdates(listOf("1183/2025", "293/2026"), PortalError.BUSY)

        val manager = shadowOf(context.getSystemService(NotificationManager::class.java))
        val notification = manager.allNotifications.single()
        assertEquals("2 expedientes no se actualizaron", notification.extras.getString(NotificationCompat.EXTRA_TITLE))
        assertEquals("1183/2025, 293/2026", notification.extras.getCharSequence(NotificationCompat.EXTRA_TEXT).toString())
        assertTrue("saturado" in notification.extras.getCharSequence(NotificationCompat.EXTRA_BIG_TEXT).toString())
        assertEquals(NotificationCompat.VISIBILITY_PRIVATE, notification.visibility)

        notifier.notifyFailedUpdates(emptyList(), null)
        assertTrue(manager.allNotifications.isEmpty())
    }

    @Test
    fun `the check is queued for its hour, needs a network, replaces the old periodic job and can be turned off`() {
        val context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val workManager = WorkManager.getInstance(context)
        val zone = ZoneId.of("America/Mexico_City")
        val sevenThirty = LocalDateTime.of(2027, 1, 4, 7, 30).atZone(zone).toInstant().toEpochMilli()
        val scheduler = DailyCheckScheduler(zone = { zone }, now = { sevenThirty }) { workManager }
        fun work(name: String) = workManager.getWorkInfosForUniqueWork(name).get()
        workManager.enqueueUniquePeriodicWork(
            "daily_check",
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DailyCheckWorker>(1, TimeUnit.DAYS).setInitialDelay(1, TimeUnit.DAYS).build(),
        ).result.get()

        scheduler.apply(enabled = true, CheckSchedule(first = LocalTime.of(8, 0)), lastRunAt = null, replace = false)
        val info = work(DailyCheckScheduler.WORK_NAME).single()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertEquals(TimeUnit.MINUTES.toMillis(30), info.initialDelayMillis)
        assertEquals(WorkInfo.State.CANCELLED, work("daily_check").single().state)

        // Opening the app again keeps it.
        scheduler.apply(enabled = true, CheckSchedule(first = LocalTime.of(8, 0)), lastRunAt = null, replace = false)
        assertEquals(info.id, work(DailyCheckScheduler.WORK_NAME).single().id)

        scheduler.apply(enabled = false, CheckSchedule(), lastRunAt = null, replace = true)
        assertEquals(WorkInfo.State.CANCELLED, work(DailyCheckScheduler.WORK_NAME).single().state)
    }

    @Test
    fun `archived cases aren't requested`() = runTest {
        repository.save(url, page)
        repository.save(CaseUrl("11", "18", "293/2026", "0"), page.copy(neun = "2", expediente = "293/2026"))
        repository.setArchived("2", true)
        client.onGet = { Fixtures.load(Fixtures.CASE_1183) }
        client.requests.clear()

        checkWithFailures(mutableListOf()).run()

        assertEquals(listOf("GET ${url.toUrl()}"), client.requests)
        assertEquals(1, settings.lastCheckReport.first()?.total)
    }
}
