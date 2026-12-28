package mx.sisetracker.ui.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mx.sisetracker.container
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.dates.DateDraft
import mx.sisetracker.data.settings.SettingsStore

data class AgendaItem(
    val neun: String,
    val expediente: String,
    val organoName: String,
    val label: String?,
    val date: CaseDate,
)

/** An active case to add a date to. */
data class AgendaCase(val neun: String, val expediente: String, val organoName: String, val label: String?)

data class AgendaUiState(
    val loaded: Boolean = false,
    /** From today on, soonest first. */
    val items: List<AgendaItem> = emptyList(),
    val cases: List<AgendaCase> = emptyList(),
    val reminders: Boolean = true,
    val now: LocalDateTime = LocalDateTime.now(),
) {
    val today: LocalDate get() = now.toLocalDate()
}

/**
 * Every active case's coming dates: the hearings in the saved "Captura de
 * Información" and the ones the user added. Makes no request.
 */
class AgendaViewModel(
    private val cases: CaseRepository,
    settings: SettingsStore,
    private val now: () -> LocalDateTime = { LocalDateTime.now(ZoneId.systemDefault()) },
) : ViewModel() {
    val state: StateFlow<AgendaUiState> =
        combine(cases.observeSummaries(), cases.observeDates(), settings.hearingReminders) { summaries, dates, reminders ->
            val now = now()
            val active = summaries.filterNot { it.isArchived }
            AgendaUiState(
                loaded = true,
                items = active
                    .flatMap { summary ->
                        dates[summary.case.neun]?.upcoming(now.toLocalDate()).orEmpty().map { date ->
                            AgendaItem(
                                neun = summary.case.neun,
                                expediente = summary.case.expediente,
                                organoName = summary.case.organoName,
                                label = summary.label?.takeIf { it.isNotEmpty() },
                                date = date,
                            )
                        }
                    }
                    .sortedWith(compareBy(CaseDate.order) { it.date }),
                cases = active.map {
                    AgendaCase(it.case.neun, it.case.expediente, it.case.organoName, it.label?.takeIf(String::isNotEmpty))
                },
                reminders = reminders,
                now = now,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AgendaUiState())

    fun saveDate(neun: String, draft: DateDraft) {
        viewModelScope.launch { cases.saveDate(neun, draft) }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer { AgendaViewModel(this.container.caseRepository, this.container.settings) }
        }
    }
}
