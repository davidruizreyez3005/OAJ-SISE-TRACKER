package mx.sisetracker.data.check

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first
import mx.sisetracker.core.Resumen
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.cases.RefreshResult
import mx.sisetracker.data.cases.SaveResult
import mx.sisetracker.data.net.PortalError
import mx.sisetracker.data.net.PortalResult
import mx.sisetracker.data.net.portalCall
import mx.sisetracker.data.settings.CheckReport
import mx.sisetracker.data.settings.SettingsStore

/**
 * The background check for new acuerdos (hard rule 3: at most one per day).
 * It refreshes each saved case through the polite queue, fetches the síntesis
 * of new acuerdos whose résumé is truncated, and notifies once per case.
 * Then it loads the imported links not loaded yet, one by one, and records
 * what it did for Ajustes.
 */
class DailyCheck(
    private val cases: CaseRepository,
    private val settings: SettingsStore,
    private val notifier: NewAcuerdosNotifier,
    private val now: () -> Long = System::currentTimeMillis,
    /** After a check that read pages: hearing dates may have changed (see HearingReminders). */
    private val afterCheck: suspend () -> Unit = {},
) {
    sealed interface Outcome {
        /** Disabled, or the last check was too recent. No requests were made. */
        data object Skipped : Outcome

        data class Done(val checkedCases: Int, val notifiedCases: Int, val loadedImports: Int = 0) : Outcome

        /** No connection, or an overloaded portal: the rest waits for the next check rather than retrying. */
        data class Stopped(val error: PortalError) : Outcome
    }

    suspend fun run(): Outcome {
        if (!settings.dailyCheckEnabled.first()) return Outcome.Skipped
        val intervalMillis = TimeUnit.DAYS.toMillis(settings.checkIntervalDays.first().toLong())
        val now = now()
        val last = settings.lastBackgroundCheckAt.first()
        // WorkManager can run a periodic job early in its window; the margin
        // still keeps two checks from happening within the same day.
        if (last != null && now - last < intervalMillis - EARLY_MARGIN_MILLIS) return Outcome.Skipped
        settings.setLastBackgroundCheckAt(now)

        val saved = cases.getCases()
        var checked = 0
        var notified = 0
        var loaded = 0
        suspend fun report(error: PortalError? = null) {
            settings.setLastCheckReport(CheckReport(now, now(), saved.size, checked, notified, loaded, error?.name))
            afterCheck()
        }
        suspend fun stop(error: PortalError): Outcome {
            report(error)
            return Outcome.Stopped(error)
        }
        // One slow case is skipped; several in a row mean the portal is
        // overloaded, and more requests would only add to it.
        var busyInARow = 0
        fun stops(result: PortalResult<*>): PortalError? {
            val error = (result as? PortalResult.Failed)?.error
            busyInARow = if (error == PortalError.BUSY) busyInARow + 1 else 0
            return error?.takeIf { it in STOPPING_ERRORS || busyInARow >= MAX_BUSY_IN_A_ROW }
        }

        for (case in saved) {
            val result = portalCall { cases.refresh(case.neun) }
            stops(result)?.let { return stop(it) }
            val refreshed = (result as? PortalResult.Ok)?.value ?: continue
            checked++
            val newAcuerdos = (refreshed as? RefreshResult.Updated)?.newAcuerdos.orEmpty()
            if (newAcuerdos.isEmpty()) continue

            notifier.notifyNewAcuerdos(case, cases.unseenOrdenes(case.neun).size)
            notified++
            for (acuerdo in newAcuerdos.filter { Resumen.isTruncated(it.resumen) }) {
                val sintesis = portalCall { cases.sintesis(case.neun, acuerdo.orden) }
                stops(sintesis)?.let { return stop(it) }
            }
        }
        // Imported links: one case page each, like a refresh. Their acuerdos aren't "new".
        for (pending in cases.getPendingToLoad()) {
            val result = portalCall { cases.loadPending(pending.caseUrl) }
            stops(result)?.let { return stop(it) }
            if ((result as? PortalResult.Ok)?.value is SaveResult.Saved) loaded++
        }
        report()
        return Outcome.Done(checked, notified, loaded)
    }

    companion object {
        /** Failures every later request would hit too: stop and retry another day. */
        private val STOPPING_ERRORS = setOf(PortalError.NETWORK, PortalError.SECURE_CONNECTION)

        const val MAX_BUSY_IN_A_ROW = 2

        val EARLY_MARGIN_MILLIS: Long = TimeUnit.HOURS.toMillis(4)
    }
}
