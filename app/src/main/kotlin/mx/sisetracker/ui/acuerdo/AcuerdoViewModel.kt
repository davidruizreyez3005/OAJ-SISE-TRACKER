package mx.sisetracker.ui.acuerdo

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.toRoute
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mx.sisetracker.container
import mx.sisetracker.core.ParseLocation
import mx.sisetracker.core.Resumen
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.db.AcuerdoEntity
import mx.sisetracker.data.net.PortalError
import mx.sisetracker.data.net.PortalResult
import mx.sisetracker.data.net.portalCall
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.ui.AcuerdoRoute

data class AcuerdoUiState(
    val loaded: Boolean = false,
    val acuerdo: AcuerdoEntity? = null,
    val expediente: String = "",
    val organoName: String = "",
    val loadingSintesis: Boolean = false,
    val sintesisError: PortalError? = null,
    val sintesisErrorLocation: ParseLocation? = null,
    /** The acuerdos before and after this one, by orden; null at either end. */
    val previous: Int? = null,
    val next: Int? = null,
    /** Counting from the case's first acuerdo. */
    val position: Int = 0,
    val count: Int = 0,
    /** An index into [SettingsStore.READING_SCALES]. */
    val readingSize: Int = SettingsStore.DEFAULT_READING_SIZE,
) {
    /** Whether [text] is the whole síntesis rather than the grid's truncated résumé. */
    val isComplete: Boolean
        get() = acuerdo != null && (acuerdo.sintesis != null || !Resumen.isTruncated(acuerdo.resumen))

    val text: String get() = acuerdo?.let { it.sintesis ?: it.resumen }.orEmpty()
}

private data class FetchState(
    val orden: Int,
    val loading: Boolean = false,
    val error: PortalError? = null,
    val location: ParseLocation? = null,
)

/**
 * One acuerdo's síntesis, and the ones before and after it. A truncated
 * résumé is replaced by the full síntesis, fetched once and stored (and
 * indexed) when the user gets to it; a complete résumé needs no request.
 */
class AcuerdoViewModel(
    private val neun: String,
    orden: Int,
    private val cases: CaseRepository,
    private val settings: SettingsStore,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    /** The acuerdo on screen: it changes with "Anterior" and "Siguiente". */
    private val current = savedState.getStateFlow(CURRENT, orden)
    private val fetch = MutableStateFlow(FetchState(orden))
    private var fetchJob: Job? = null

    val state: StateFlow<AcuerdoUiState> =
        combine(
            cases.observeAcuerdos(neun),
            cases.observeCase(neun),
            current,
            fetch,
            settings.readingSize,
        ) { newestFirst, case, orden, fetch, readingSize ->
            val index = newestFirst.indexOfFirst { it.orden == orden }
            val shown = fetch.takeIf { it.orden == orden }
            AcuerdoUiState(
                loaded = true,
                acuerdo = newestFirst.getOrNull(index),
                expediente = case?.expediente.orEmpty(),
                organoName = case?.organoName.orEmpty(),
                loadingSintesis = shown?.loading == true,
                sintesisError = shown?.error,
                sintesisErrorLocation = shown?.location,
                previous = if (index >= 0) newestFirst.getOrNull(index + 1)?.orden else null,
                next = if (index > 0) newestFirst[index - 1].orden else null,
                position = newestFirst.size - index,
                count = newestFirst.size,
                readingSize = readingSize,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AcuerdoUiState())

    init {
        loadSintesis()
    }

    /** "Anterior" or "Siguiente". A síntesis still loading for the one left behind is dropped. */
    fun show(orden: Int) {
        if (orden == current.value) return
        savedState[CURRENT] = orden
        fetchJob?.cancel()
        fetch.value = FetchState(orden)
        loadSintesis()
    }

    fun loadSintesis() {
        val orden = current.value
        if (fetch.value.loading) return
        fetchJob = viewModelScope.launch {
            val acuerdo = cases.observeAcuerdo(neun, orden).first() ?: return@launch
            if (acuerdo.sintesis != null || !Resumen.isTruncated(acuerdo.resumen)) return@launch
            fetch.value = FetchState(orden, loading = true)
            val result = portalCall { cases.sintesis(neun, orden) }
            val failed = result as? PortalResult.Failed
            fetch.value = FetchState(orden, error = failed?.error, location = failed?.location)
        }
    }

    fun setReadingSize(size: Int) {
        viewModelScope.launch { settings.setReadingSize(size) }
    }

    companion object {
        private const val CURRENT = "current_orden"

        val Factory = viewModelFactory {
            initializer {
                val handle = createSavedStateHandle()
                val route = handle.toRoute<AcuerdoRoute>()
                AcuerdoViewModel(route.neun, route.orden, this.container.caseRepository, this.container.settings, handle)
            }
        }
    }
}
