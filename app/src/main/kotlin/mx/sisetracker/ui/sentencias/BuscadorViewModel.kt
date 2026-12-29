package mx.sisetracker.ui.sentencias

import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.toRoute
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mx.sisetracker.container
import mx.sisetracker.core.AcuerdoOficial
import mx.sisetracker.core.ExpedienteOficial
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.cases.OfficialFileResult
import mx.sisetracker.data.download.SavedFiles
import mx.sisetracker.data.net.PortalError
import mx.sisetracker.data.net.PortalResult
import mx.sisetracker.data.net.portalCall
import mx.sisetracker.data.sentencias.BuscadorSession
import mx.sisetracker.data.sentencias.ExportedFile
import mx.sisetracker.data.sentencias.FoundSentencia
import mx.sisetracker.data.sentencias.NotADocumentException
import mx.sisetracker.data.sentencias.SentenciaRepository
import mx.sisetracker.ui.BuscadorRoute

/** Why the document couldn't be saved. */
sealed interface SaveError {
    data class Portal(val error: PortalError) : SaveError

    /** What came wasn't a PDF or a Word file. */
    data object NoDocument : SaveError
}

/** The sentencia the user opened on the official page, in a sheet over it. */
data class FoundState(
    val found: FoundSentencia,
    val saving: Boolean = false,
    /** Its id once it's saved, now or before. */
    val savedId: Long? = null,
    /** It was in the library already. */
    val already: Boolean = false,
    val error: SaveError? = null,
)

/** An Excel file the user exported on the page, in a sheet over it. */
data class ExportState(
    val file: ExportedFile,
    /** What its saved case got from it. */
    val result: OfficialFileResult = OfficialFileResult(),
    val saving: Boolean = false,
    val saved: SavedFiles? = null,
    val failed: Boolean = false,
)

/**
 * "Buscar en el portal": the official search page, where the user searches
 * and opens sentencias. What they open is offered here to be saved; nothing
 * is saved, or requested, by itself.
 */
class BuscadorViewModel(
    private val sentencias: SentenciaRepository,
    private val cases: CaseRepository,
    /** The case the user is looking for sentencias for, if they came from one. */
    private val forCase: String?,
    private val saveFile: suspend (ExportedFile) -> SavedFiles?,
) : ViewModel() {
    private val session = BuscadorSession()
    private val _found = MutableStateFlow<FoundState?>(null)
    val found: StateFlow<FoundState?> = _found.asStateFlow()

    private val _export = MutableStateFlow<ExportState?>(null)
    val export: StateFlow<ExportState?> = _export.asStateFlow()

    private val _caseName = MutableStateFlow<String?>(null)

    /** That case's expediente, to say where the sentencia will be. */
    val caseName: StateFlow<String?> = _caseName.asStateFlow()

    init {
        if (forCase != null) viewModelScope.launch { _caseName.value = cases.observeCase(forCase).first()?.expediente }
    }

    /** From the page's script (see Buscador.SCRIPT). */
    fun onPageMessage(message: String) {
        when (val find = session.onMessage(message) ?: return) {
            is FoundSentencia -> onOpened(find)
            is ExportedFile -> onExported(find)
        }
    }

    private fun onExported(file: ExportedFile) {
        viewModelScope.launch {
            val official = withContext(Dispatchers.Default) { if (file.neun == null) emptyList() else acuerdos(file) }
            val result = file.neun?.let { cases.useOfficialFile(it, official) } ?: OfficialFileResult()
            _export.value = ExportState(file, result)
        }
    }

    /** None if the file isn't as expected: it's kept as it came either way. */
    private fun acuerdos(file: ExportedFile): List<AcuerdoOficial> = try {
        ExpedienteOficial.acuerdos(file.bytes)
    } catch (e: IOException) {
        emptyList()
    }

    fun onSaveFile() {
        val state = _export.value ?: return
        if (state.saving || state.saved != null) return
        _export.value = state.copy(saving = true, failed = false)
        viewModelScope.launch {
            val saved = saveFile(state.file)
            _export.update { it?.copy(saving = false, saved = saved, failed = saved == null) }
        }
    }

    fun onDismissFile() {
        _export.value = null
    }

    private fun onOpened(opened: FoundSentencia) {
        // A double tap on the page asks for the document twice.
        if (_found.value?.saving == true) return
        viewModelScope.launch {
            val saved = sentencias.find(opened)
            _found.value = FoundState(opened, savedId = saved?.id, already = saved != null)
            if (saved != null && forCase != null) sentencias.linkCase(saved.id, forCase)
        }
    }

    fun onSave() {
        val state = _found.value ?: return
        if (state.saving || state.savedId != null) return
        _found.value = state.copy(saving = true, error = null)
        viewModelScope.launch {
            var notADocument = false
            val result = portalCall {
                try {
                    sentencias.save(state.found, forCase)
                } catch (e: NotADocumentException) {
                    notADocument = true
                    throw e
                }
            }
            _found.update { current ->
                when (result) {
                    is PortalResult.Ok -> current?.copy(saving = false, savedId = result.value)
                    is PortalResult.Failed -> current?.copy(
                        saving = false,
                        error = if (notADocument) SaveError.NoDocument else SaveError.Portal(result.error),
                    )
                }
            }
        }
    }

    fun onDismiss() {
        _found.value = null
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val route = createSavedStateHandle().toRoute<BuscadorRoute>()
                val container = this.container
                BuscadorViewModel(container.sentenciaRepository, container.caseRepository, route.neun, container.exportedFileSaver::save)
            }
        }
    }
}
