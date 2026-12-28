package mx.sisetracker.ui.agenda

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import mx.sisetracker.container
import mx.sisetracker.core.Audiencia
import mx.sisetracker.core.Audiencias
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.settings.SettingsStore

data class AgendaItem(
    val neun: String,
    val expediente: String,
    val organoName: String,
    val label: String?,
    val audiencia: Audiencia,
)

data class AgendaUiState(
    val loaded: Boolean = false,
    /** From today on, soonest first. */
    val items: List<AgendaItem> = emptyList(),
    val savedCount: Int = 0,
    val reminders: Boolean = true,
    val today: LocalDate = LocalDate.now(),
)

/** Every saved case's coming hearings, from the saved "Captura de Información". Makes no request. */
class AgendaViewModel(
    cases: CaseRepository,
    settings: SettingsStore,
    private val today: () -> LocalDate = { LocalDate.now(ZoneId.systemDefault()) },
) : ViewModel() {
    val state: StateFlow<AgendaUiState> =
        combine(cases.observeSummaries(), cases.observeHearings(), settings.hearingReminders) { summaries, hearings, reminders ->
            val today = today()
            AgendaUiState(
                loaded = true,
                items = summaries
                    .flatMap { summary ->
                        Audiencias.upcoming(hearings[summary.case.neun].orEmpty(), today).map { audiencia ->
                            AgendaItem(
                                neun = summary.case.neun,
                                expediente = summary.case.expediente,
                                organoName = summary.case.organoName,
                                label = summary.label?.takeIf { it.isNotEmpty() },
                                audiencia = audiencia,
                            )
                        }
                    }
                    .sortedWith(compareBy({ it.audiencia.fecha }, { it.audiencia.hora })),
                savedCount = summaries.size,
                reminders = reminders,
                today = today,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AgendaUiState())

    companion object {
        val Factory = viewModelFactory {
            initializer { AgendaViewModel(this.container.caseRepository, this.container.settings) }
        }
    }
}
