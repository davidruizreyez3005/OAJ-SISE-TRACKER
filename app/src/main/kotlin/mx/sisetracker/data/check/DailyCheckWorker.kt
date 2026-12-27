package mx.sisetracker.data.check

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import mx.sisetracker.SiseApp

/** Runs [DailyCheck], then queues the next scheduled one. Never retries: a failed check waits for that one. */
class DailyCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as SiseApp).container
        container.dailyCheck.run()
        val settings = container.settings
        if (settings.dailyCheckEnabled.first()) {
            container.dailyCheckScheduler.queueNext(settings.checkSchedule.first(), settings.lastBackgroundCheckAt.first())
        }
        return Result.success()
    }
}

/**
 * Keeps one check queued for the next scheduled time, only with a network
 * connection. Each run queues the one after it, since a periodic job would
 * drift away from the chosen hour. Android may still start it late.
 */
class DailyCheckScheduler(
    private val zone: () -> ZoneId = ZoneId::systemDefault,
    private val now: () -> Long = System::currentTimeMillis,
    private val workManager: () -> WorkManager,
) {
    /** [replace] applies new settings; otherwise a queued check is kept. */
    fun apply(enabled: Boolean, schedule: CheckSchedule, lastRunAt: Long?, replace: Boolean) {
        val manager = workManager()
        manager.cancelUniqueWork(PERIODIC_WORK_NAME)
        if (enabled) {
            enqueue(schedule, lastRunAt, if (replace) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP)
        } else {
            manager.cancelUniqueWork(WORK_NAME)
        }
    }

    /** From the running check: the next one follows it (replacing would cancel the running one). */
    fun queueNext(schedule: CheckSchedule, lastRunAt: Long?) = enqueue(schedule, lastRunAt, ExistingWorkPolicy.APPEND_OR_REPLACE)

    fun nextRunAt(schedule: CheckSchedule, lastRunAt: Long?): LocalDateTime =
        schedule.nextAfter(local(now()), lastRunAt?.let(::local))

    private fun local(epochMillis: Long): LocalDateTime = Instant.ofEpochMilli(epochMillis).atZone(zone()).toLocalDateTime()

    private fun enqueue(schedule: CheckSchedule, lastRunAt: Long?, policy: ExistingWorkPolicy) {
        val delay = nextRunAt(schedule, lastRunAt).atZone(zone()).toInstant().toEpochMilli() - now()
        val request = OneTimeWorkRequestBuilder<DailyCheckWorker>()
            .setInitialDelay(delay.coerceAtLeast(0), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        workManager().enqueueUniqueWork(WORK_NAME, policy, request)
    }

    companion object {
        const val WORK_NAME = "update_check"

        /** The periodic job of versions before 0.3.0, cancelled on the first start. */
        private const val PERIODIC_WORK_NAME = "daily_check"
    }
}
