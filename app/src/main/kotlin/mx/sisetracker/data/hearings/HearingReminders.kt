package mx.sisetracker.data.hearings

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import mx.sisetracker.SiseApp
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.dates.DateType
import mx.sisetracker.data.dates.ReminderTime
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.settings.SettingsStore

/** Tells the user a saved case has a date coming up. */
fun interface DateNotifier {
    fun notifyDate(case: CaseEntity, date: CaseDate, today: LocalDate)
}

/** When [HearingReminders] runs next. */
interface ReminderScheduler {
    fun scheduleAt(epochMillis: Long, now: Long)

    fun cancel()
}

/** One unique job that waits for the next reminder time. */
class HearingReminderScheduler(private val workManager: () -> WorkManager) : ReminderScheduler {
    override fun scheduleAt(epochMillis: Long, now: Long) {
        val request = OneTimeWorkRequestBuilder<HearingReminderWorker>()
            .setInitialDelay((epochMillis - now).coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .build()
        workManager().enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
    }

    override fun cancel() {
        workManager().cancelUniqueWork(WORK_NAME)
    }

    companion object {
        const val WORK_NAME = "hearing_reminders"
    }
}

/** Posts the reminders that are due; [HearingReminders.update] schedules the next run. */
class HearingReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as SiseApp).container.hearingReminders.update()
        return Result.success()
    }
}

/**
 * Reminders for the dates of the active cases, from saved data only: no
 * portal requests.
 * - Hearings from "Captura de Información": at 9:00 the day before, while
 *   Ajustes → "Recordar audiencias" is on.
 * - The user's own dates: when each one says ([ReminderTime]), whatever that
 *   setting is. A reminder time already past when the date was written is
 *   skipped: the user has just typed it.
 *
 * Each date is announced once; one whose time has passed isn't.
 */
class HearingReminders(
    private val cases: CaseRepository,
    private val settings: SettingsStore,
    private val notifier: DateNotifier,
    private val scheduler: ReminderScheduler,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class Reminder(val case: CaseEntity, val date: CaseDate, val key: String, val at: Instant)

    /** Posts the reminders that are due and schedules the next one. Safe to call after any change. */
    suspend fun update() {
        val hearings = settings.hearingReminders.first()
        val zone = zone()
        val now = Instant.ofEpochMilli(now())
        val today = now.atZone(zone).toLocalDate()
        val reminders = reminders(today, zone)
        val reminded = settings.remindedHearings.first()
        val done = mutableSetOf<String>()
        var next: Instant? = null
        for (reminder in reminders) {
            val date = reminder.date
            if (reminder.key in reminded || (date.own == null && !hearings)) continue
            if (now < reminder.at) {
                next = next?.let { minOf(it, reminder.at) } ?: reminder.at
                continue
            }
            val startsAt = date.hora?.let { date.fecha.atTime(it).atZone(zone).toInstant() }
            if (startsAt == null || now < startsAt) notifier.notifyDate(reminder.case, date, today)
            done += reminder.key
        }
        // Hearings count here even while their reminders are off, so turning them on doesn't repeat one.
        val current = reminders.mapTo(mutableSetOf()) { it.key }
        if (done.isNotEmpty() || !current.containsAll(reminded)) settings.addRemindedHearings(done, current)
        next?.let { scheduler.scheduleAt(it.toEpochMilli(), now.toEpochMilli()) } ?: scheduler.cancel()
    }

    /** Every reminder of the active cases' dates from [today] on. */
    private suspend fun reminders(today: LocalDate, zone: ZoneId): List<Reminder> {
        val active = cases.getActiveCases().associateBy { it.neun }
        return cases.getDates().flatMap { (neun, sources) ->
            val case = active[neun] ?: return@flatMap emptyList()
            sources.upcoming(today).mapNotNull { date ->
                val own = date.own
                val days = if (own == null) 1 else own.remindDaysBefore ?: return@mapNotNull null
                val at = ReminderTime.of(date.fecha, date.hora, days).atZone(zone).toInstant()
                if (own != null && at.toEpochMilli() <= own.updatedAt) return@mapNotNull null
                Reminder(case, date, key(neun, date), at)
            }
        }
    }

    private fun key(neun: String, date: CaseDate): String {
        val own = date.own
        // Changing the user's date, hour or reminder announces it again.
        if (own != null) return "own|${own.id}|${own.fecha}|${own.hora}|${own.remindDaysBefore}"
        // The name this kind had in 0.3.0 and 0.4.0, whose keys are still stored.
        val tipo = if (date.type == DateType.AUDIENCIA) "OTRA" else date.type.name
        return SettingsStore.hearingKey(neun, tipo, date.fecha.toString())
    }
}
