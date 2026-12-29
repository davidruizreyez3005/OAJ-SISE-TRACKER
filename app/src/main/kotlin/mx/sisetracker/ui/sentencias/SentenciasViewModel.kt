package mx.sisetracker.ui.sentencias

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import mx.sisetracker.container
import mx.sisetracker.data.sentencias.SentenciaMatch
import mx.sisetracker.data.sentencias.SentenciaRepository

data class SentenciasUiState(
    val loaded: Boolean = false,
    val savedCount: Int = 0,
    val passageCount: Int = 0,
    /** Every tag in use, alphabetically. */
    val tags: List<String> = emptyList(),
    val tag: String? = null,
    /** What the words and the tag leave, newest first. */
    val matches: List<SentenciaMatch> = emptyList(),
)

/** "Sentencias": the saved ones, and a search over all their text. Local only. */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class SentenciasViewModel(private val sentencias: SentenciaRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()
    private val tag = MutableStateFlow<String?>(null)

    val state: StateFlow<SentenciasUiState> =
        combine(
            sentencias.observeAll(),
            // At once when it's empty: opening the tab, or clearing the search.
            _query.debounce { if (it.isEmpty()) 0L else DEBOUNCE_MILLIS },
            tag,
        ) { all, query, tag -> Triple(all, query, tag) }
            .mapLatest { (all, query, tag) ->
                val tags = all.flatMap { it.tags }.distinct().sortedBy { it.lowercase() }
                // Its last sentencia may have lost it.
                val chosen = tag?.takeIf { it in tags }
                SentenciasUiState(
                    loaded = true,
                    savedCount = all.size,
                    passageCount = all.sumOf { it.passages.size },
                    tags = tags,
                    tag = chosen,
                    matches = sentencias.search(all.filter { chosen == null || chosen in it.tags }, query),
                )
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SentenciasUiState())

    fun onQueryChange(text: String) {
        _query.value = text
    }

    fun onTagChange(chosen: String?) {
        tag.value = chosen
    }

    companion object {
        private const val DEBOUNCE_MILLIS = 250L

        val Factory = viewModelFactory { initializer { SentenciasViewModel(this.container.sentenciaRepository) } }
    }
}
