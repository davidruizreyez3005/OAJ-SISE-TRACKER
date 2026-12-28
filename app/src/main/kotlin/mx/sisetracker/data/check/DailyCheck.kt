package mx.sisetracker.data.check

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
 * The scheduled background check for new acuerdos (hard rule 3: at most
 * twice a day, when the user chose that). It refreshes each active case
 * through the polite queue, fetches the síntesis of new acuerdos whose
 * résumé is truncated, and notifies once per case. Then it loads the
 * imported links not loaded yet, one by one, says which cases it couldn't
 * update, and records what it did for Ajustes.
 */
class DailyCheck(
    private val cases: CaseRepository,
    private val settings: SettingsStore,
    private val notifier: NewAcuerdosNotifier,
    private val failures: FailedUpdatesNotifier = FailedUpdatesNotifier { _, _ -> },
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

        /** [BUDGET_MILLIS] ran out: the next check starts with the rest. */
        data object OutOfTime : Outcome
    }

    suspend fun run(): Outcome {
        if (!settings.dailyCheckEnabled.first()) return Outcome.Skipped
        val startedAt = now()
        val last = settings.lastBackgroundCheckAt.first()
        // The schedule already spaces the checks; this also holds if a job runs twice.
        if (last != null && startedAt - last < settings.checkSchedule.first().minGap.toMillis()) return Outcome.Skipped
        settings.setLastBackgroundCheckAt(startedAt)
        return Run(startedAt, settings.lastCheckReport.first()?.resumeAfter).check()
    }

    /** One check: what it has done so far, and whether to go on. */
    private inner class Run(private val startedAt: Long, private val resumeAfter: String?) {
        private var checked = 0
        private var notified = 0
        private var loaded = 0
        private val failed = mutableListOf<String>()
        private var lastError: PortalError? = null

        // One slow case is skipped; several in a row mean the portal is
        // overloaded, and more requests would only add to it.
        private var busyInARow = 0

        /** Why the check has to end after [result], or null to go on. */
        private fun endsAfter(result: PortalResult<*>): Outcome? {
            val error = (result as? PortalResult.Failed)?.error
            busyInARow = if (error == PortalError.BUSY) busyInARow + 1 else 0
            if (error != null) lastError = error
            return when {
                error != null && (error in STOPPING_ERRORS || busyInARow >= MAX_BUSY_IN_A_ROW) -> Outcome.Stopped(error)
                now() - startedAt >= BUDGET_MILLIS -> Outcome.OutOfTime
                else -> null
            }
        }

        suspend fun check(): Outcome {
            val saved = cases.getActiveCases()
            val start = saved.indexOfFirst { it.neun == resumeAfter } + 1
            val queue = saved.drop(start) + saved.take(start)
            val pending = cases.getPendingToLoad()

            queue.forEachIndexed { index, case ->
                val result = portalCall { cases.refresh(case.neun) }
                var end = endsAfter(result)
                val refreshed = (result as? PortalResult.Ok)?.value
                // Not found: a saved case that the portal no longer shows wasn't updated either.
                if (refreshed == null || refreshed == RefreshResult.NotFound) failed += case.expediente else checked++
                val newAcuerdos = (refreshed as? RefreshResult.Updated)?.newAcuerdos.orEmpty()
                if (newAcuerdos.isNotEmpty()) {
                    notifier.notifyNewAcuerdos(case, cases.unseenOrdenes(case.neun).size)
                    notified++
                    for (acuerdo in newAcuerdos.filter { Resumen.isTruncated(it.resumen) }) {
                        if (end != null) break
                        end = endsAfter(portalCall { cases.sintesis(case.neun, acuerdo.orden) })
                    }
                }
                val rest = queue.drop(index + 1).map { it.expediente } + pending.map { it.expediente }
                if (end != null && (rest.isNotEmpty() || end is Outcome.Stopped)) {
                    failed += rest
                    return finish(saved.size, end, resumeAfter = case.neun)
                }
            }
            // Imported links: one case page each, like a refresh. Their acuerdos aren't "new".
            pending.forEachIndexed { index, link ->
                val result = portalCall { cases.loadPending(link.caseUrl) }
                if ((result as? PortalResult.Ok)?.value is SaveResult.Saved) loaded++ else failed += link.expediente
                val rest = pending.drop(index + 1).map { it.expediente }
                val end = endsAfter(result)
                if (end != null && (rest.isNotEmpty() || end is Outcome.Stopped)) {
                    failed += rest
                    return finish(saved.size, end)
                }
            }
            return finish(saved.size, Outcome.Done(checked, notified, loaded))
        }

        private suspend fun finish(total: Int, outcome: Outcome, resumeAfter: String? = null): Outcome {
            val stoppedBy = (outcome as? Outcome.Stopped)?.error
            settings.setLastCheckReport(
                CheckReport(startedAt, now(), total, checked, notified, loaded, stoppedBy?.name, failed.toList(), resumeAfter),
            )
            failures.notifyFailedUpdates(failed.toList(), stoppedBy ?: lastError)
            afterCheck()
            return outcome
        }
    }

    companion object {
        /** Failures every later request would hit too: stop and wait for the next check. */
        private val STOPPING_ERRORS = setOf(PortalError.NETWORK, PortalError.SECURE_CONNECTION)

        const val MAX_BUSY_IN_A_ROW = 2

        /** WorkManager stops a job after 10 minutes. */
        const val BUDGET_MILLIS = 8 * 60_000L
    }
}
