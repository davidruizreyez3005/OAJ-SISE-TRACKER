package mx.sisetracker.ui.cases

import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.toRoute
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mx.sisetracker.container
import mx.sisetracker.core.CapturaEntry
import mx.sisetracker.core.ParseLocation
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.cases.RefreshResult
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.dates.DateDraft
import mx.sisetracker.data.dates.DateSources
import mx.sisetracker.data.db.AcuerdoEntity
import mx.sisetracker.data.db.AsuntoRelacionadoEntity
import mx.sisetracker.data.db.CapturaEntryEntity
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.db.CaseNoteEntity
import mx.sisetracker.data.db.OfficialAcuerdoEntity
import mx.sisetracker.data.db.OwnDateEntity
import mx.sisetracker.data.db.ResolucionEntity
import mx.sisetracker.data.db.SentenciaEntity
import mx.sisetracker.data.download.CaseDownloads
import mx.sisetracker.data.download.DownloadState
import mx.sisetracker.data.net.PortalError
import mx.sisetracker.data.net.PortalResult
import mx.sisetracker.data.net.portalCall
import mx.sisetracker.ui.CaseRoute

sealed interface CaseMessage {
    data class Refreshed(val newCount: Int) : CaseMessage

    data object NotFoundOnPortal : CaseMessage

    data class Failed(val error: PortalError, val location: ParseLocation? = null) : CaseMessage

    /** Undone with [CaseViewModel.onUndo], like [DateDeleted]. */
    data object Archived : CaseMessage

    data class DateDeleted(val date: OwnDateEntity) : CaseMessage
}

data class CaseUiState(
    val loaded: Boolean = false,
    val case: CaseEntity? = null,
    /** Newest first. */
    val acuerdos: List<AcuerdoEntity> = emptyList(),
    /** Acuerdos to badge as "Nuevo" during this visit. */
    val newOrdenes: Set<Int> = emptySet(),
    val resoluciones: List<ResolucionEntity> = emptyList(),
    val relacionados: List<AsuntoRelacionadoEntity> = emptyList(),
    /** Acuerdos the case page doesn't list, from the official file. */
    val official: List<OfficialAcuerdoEntity> = emptyList(),
    val sentencias: List<SentenciaEntity> = emptyList(),
    val captura: List<CapturaEntryEntity> = emptyList(),
    /** The portal's hearings and the user's dates from [today] on, soonest first. */
    val dates: List<CaseDate> = emptyList(),
    /** The user's dates before [today], latest first. */
    val pastDates: List<OwnDateEntity> = emptyList(),
    val now: LocalDateTime = LocalDateTime.now(),
    /** Put away by the user: no automatic check, no reminders. */
    val archived: Boolean = false,
    /** The user's label and note. */
    val note: CaseNoteEntity? = null,
    val savedNeuns: Set<String> = emptySet(),
    val refreshing: Boolean = false,
    val message: CaseMessage? = null,
    val deleted: Boolean = false,
    /** "Descargar expediente completo": idle unless it's running, or ended during this visit. */
    val download: DownloadState = DownloadState.Idle,
) {
    val today: LocalDate get() = now.toLocalDate()

    /** An archived case doesn't announce what's coming. */
    val nextDate: CaseDate? get() = dates.firstOrNull().takeIf { !archived }
}

private data class VisitState(
    val newOrdenes: Set<Int> = emptySet(),
    val refreshing: Boolean = false,
    val message: CaseMessage? = null,
    val deleted: Boolean = false,
    /** A download ran while the screen was open, so its end is worth showing. */
    val followedDownload: Boolean = false,
)

/**
 * One saved case. Opening it marks its new acuerdos as seen (they keep their
 * "Nuevo" badge for this visit). Pull to refresh is one request.
 */
class CaseViewModel(
    private val neun: String,
    private val cases: CaseRepository,
    private val downloads: CaseDownloads? = null,
    sentencias: Flow<List<SentenciaEntity>> = flowOf(emptyList()),
    private val now: () -> LocalDateTime = { LocalDateTime.now(ZoneId.systemDefault()) },
) : ViewModel() {
    private val visit = MutableStateFlow(VisitState())

    private val page = combine(
        cases.observeCase(neun),
        cases.observeAcuerdos(neun),
        cases.observeResoluciones(neun),
        cases.observeRelacionados(neun),
        cases.observeCaptura(neun),
    ) { case, acuerdos, resoluciones, relacionados, captura ->
        CaseUiState(
            loaded = true,
            case = case,
            acuerdos = acuerdos,
            resoluciones = resoluciones,
            relacionados = relacionados,
            captura = captura,
        )
    }

    private val stored = combine(page, sentencias, cases.observeOfficialAcuerdos(neun)) { page, sentencias, official ->
        page.copy(sentencias = sentencias, official = official)
    }

    /** What the user added to the case. */
    private val own = combine(cases.observeNote(neun), cases.observeOwnDates(neun), cases.observeArchived(neun), ::Triple)

    val state: StateFlow<CaseUiState> =
        combine(
            stored,
            own,
            cases.observeSavedNeuns(),
            visit,
            downloads?.observe(neun) ?: flowOf(DownloadState.Idle),
        ) { stored, (note, dates, archived), saved, visit, download ->
            val now = now()
            val today = now.toLocalDate()
            val hearings = stored.captura.map { CapturaEntry(it.section, it.group, it.label, it.value) }
            stored.copy(
                note = note,
                dates = DateSources(hearings, dates).upcoming(today),
                pastDates = dates.filter { it.fecha < today }.reversed(),
                now = now,
                archived = archived,
                savedNeuns = saved,
                newOrdenes = visit.newOrdenes,
                refreshing = visit.refreshing,
                message = visit.message,
                deleted = visit.deleted,
                download = if (download.isActive || visit.followedDownload) download else DownloadState.Idle,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CaseUiState())

    init {
        viewModelScope.launch {
            val unseen = cases.unseenOrdenes(neun)
            visit.update { it.copy(newOrdenes = it.newOrdenes + unseen) }
            cases.markSeen(neun)
        }
        viewModelScope.launch {
            downloads?.observe(neun)?.filter { it.isActive }?.collect {
                visit.update { it.copy(followedDownload = true) }
            }
        }
    }

    private val DownloadState.isActive: Boolean get() = this is DownloadState.Queued || this is DownloadState.Running

    /** The whole case as files, only when the user asks: it goes on in the background. */
    fun startDownload() {
        downloads?.start(neun)
    }

    fun cancelDownload() {
        downloads?.cancel(neun)
    }

    fun onDownloadDismissed() {
        visit.update { it.copy(followedDownload = false) }
    }

    fun refresh() {
        if (visit.value.refreshing) return
        visit.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            val message = when (val result = portalCall { cases.refresh(neun) }) {
                is PortalResult.Failed -> CaseMessage.Failed(result.error, result.location)
                is PortalResult.Ok -> when (val refreshed = result.value) {
                    is RefreshResult.Updated -> {
                        val ordenes = refreshed.newAcuerdos.map { it.orden }
                        visit.update { it.copy(newOrdenes = it.newOrdenes + ordenes) }
                        cases.markSeen(neun)
                        CaseMessage.Refreshed(ordenes.size)
                    }
                    RefreshResult.NotFound -> CaseMessage.NotFoundOnPortal
                    RefreshResult.NotSaved -> null
                }
            }
            visit.update { it.copy(refreshing = false, message = message) }
        }
    }

    fun onMessageShown() {
        visit.update { it.copy(message = null) }
    }

    /** Both blank removes the label and note. */
    fun saveNote(label: String, note: String) {
        viewModelScope.launch { cases.setNote(neun, label, note) }
    }

    /** Adds a date, or changes [id]. */
    fun saveDate(draft: DateDraft, id: Long = 0) {
        viewModelScope.launch { cases.saveDate(neun, draft, id) }
    }

    fun deleteDate(date: OwnDateEntity) {
        viewModelScope.launch {
            cases.deleteDate(date.id)
            visit.update { it.copy(message = CaseMessage.DateDeleted(date)) }
        }
    }

    fun setArchived(archived: Boolean) {
        viewModelScope.launch {
            cases.setArchived(neun, archived)
            if (archived) visit.update { it.copy(message = CaseMessage.Archived) }
        }
    }

    /** "Deshacer" on [message]. */
    fun onUndo(message: CaseMessage) {
        viewModelScope.launch {
            when (message) {
                CaseMessage.Archived -> cases.setArchived(neun, false)
                is CaseMessage.DateDeleted -> cases.restoreDate(message.date)
                else -> Unit
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            cases.delete(neun)
            visit.update { it.copy(deleted = true) }
        }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val neun = createSavedStateHandle().toRoute<CaseRoute>().neun
                val container = this.container
                CaseViewModel(neun, container.caseRepository, container.caseDownloads, container.sentenciaRepository.observeForCase(neun))
            }
        }
    }
}
