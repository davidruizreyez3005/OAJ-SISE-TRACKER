package mx.sisetracker.ui.sentencias

import androidx.lifecycle.ViewModel
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.toRoute
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mx.sisetracker.container
import mx.sisetracker.core.SearchText
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.db.CaseSummary
import mx.sisetracker.data.db.SentenciaPassageEntity
import mx.sisetracker.data.sentencias.SavedSentencia
import mx.sisetracker.data.sentencias.SentenciaRepository
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.ui.SentenciaRoute

/** One paragraph of the text, and where it is. */
data class TextParagraph(val page: Int, val index: Int, val text: String) {
    fun isPassage(passage: SentenciaPassageEntity): Boolean = passage.page == page && passage.paragraph == index
}

data class SentenciaUiState(
    val loaded: Boolean = false,
    val saved: SavedSentencia? = null,
    val paragraphs: List<TextParagraph> = emptyList(),
    /** Every saved case, for "Es para…". */
    val cases: List<CaseSummary> = emptyList(),
    /** Tags on other sentencias, to reuse. */
    val otherTags: List<String> = emptyList(),
    val readingSize: Int = SettingsStore.DEFAULT_READING_SIZE,
) {
    val linkedCases: List<CaseSummary> get() = cases.filter { it.case.neun in saved?.cases.orEmpty() }
}

/** What "Buscar en esta sentencia" found: the paragraphs' positions, and the one being shown. */
data class FindState(val query: String = "", val words: List<String> = emptyList(), val found: List<Int> = emptyList(), val current: Int = 0) {
    val position: Int? get() = found.getOrNull(current)
}

/** One saved sentencia: its text to read and quote, and the user's work on it. Local only. */
class SentenciaViewModel(
    private val id: Long,
    private val sentencias: SentenciaRepository,
    cases: CaseRepository,
    private val settings: SettingsStore,
    query: String = "",
) : ViewModel() {
    private val paragraphs = sentencias.observePages(id).map { pages ->
        pages.flatMap { page -> SentenciaRepository.paragraphs(page).mapIndexed { index, text -> TextParagraph(page.page, index, text) } }
    }

    val state: StateFlow<SentenciaUiState> =
        combine(sentencias.observeAll(), paragraphs, cases.observeSummaries(), settings.readingSize) { all, paragraphs, summaries, size ->
            val saved = all.firstOrNull { it.sentencia.id == id }
            SentenciaUiState(
                loaded = true,
                saved = saved,
                paragraphs = paragraphs,
                cases = summaries,
                otherTags = (all.flatMap { it.tags }.distinct() - saved?.tags.orEmpty().toSet()).sortedBy { it.lowercase() },
                readingSize = size,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SentenciaUiState())

    private val findQuery = MutableStateFlow(query)
    private val findStep = MutableStateFlow(0)
    val find: StateFlow<FindState> =
        combine(paragraphs, findQuery, findStep) { paragraphs, query, step ->
            val words = SearchText.words(query)
            if (words.isEmpty()) return@combine FindState(query)
            val wordsIn = paragraphs.map { paragraph ->
                val folded = SearchText.words(paragraph.text)
                words.count { word -> folded.any { it.startsWith(word) } }
            }
            // The words together, or else wherever any of them is.
            val best = if (wordsIn.any { it == words.size }) words.size else 1
            val found = wordsIn.indices.filter { wordsIn[it] >= best }
            FindState(query, words, found, if (found.isEmpty()) 0 else step.mod(found.size))
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FindState(query))

    private val _deleted = MutableStateFlow(false)
    val deleted: StateFlow<Boolean> = _deleted.asStateFlow()

    val document: File get() = sentencias.document(id)

    fun onFindChange(query: String) {
        findStep.value = 0
        findQuery.value = query
    }

    /** The next place found, or the one before with -1; after the last comes the first. */
    fun onFindStep(by: Int) {
        findStep.value = find.value.current + by
    }

    /** The first place found from [page] on. */
    fun findFrom(page: Int) {
        val found = find.value.found
        val at = found.indexOfFirst { (state.value.paragraphs.getOrNull(it)?.page ?: 0) >= page }
        if (at >= 0) findStep.value = at
    }

    fun setReadingSize(size: Int) = launch { settings.setReadingSize(size) }

    fun saveNote(note: String) = launch { sentencias.setNote(id, note) }

    fun addTag(tag: String) = launch { sentencias.addTag(id, tag) }

    fun removeTag(tag: String) = launch { sentencias.removeTag(id, tag) }

    fun setCase(neun: String, linked: Boolean) = launch {
        if (linked) sentencias.linkCase(id, neun) else sentencias.unlinkCase(id, neun)
    }

    fun savePassage(paragraph: TextParagraph, comment: String) =
        launch { sentencias.savePassage(id, paragraph.page, paragraph.index, paragraph.text, comment) }

    fun deletePassage(passage: SentenciaPassageEntity) = launch { sentencias.deletePassage(passage.id) }

    fun delete() = launch {
        sentencias.delete(id)
        _deleted.value = true
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val route = createSavedStateHandle().toRoute<SentenciaRoute>()
                val container = this.container
                SentenciaViewModel(route.id, container.sentenciaRepository, container.caseRepository, container.settings, route.query.orEmpty())
            }
        }
    }
}
