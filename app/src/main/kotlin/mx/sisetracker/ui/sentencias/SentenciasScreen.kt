package mx.sisetracker.ui.sentencias

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.sisetracker.R
import mx.sisetracker.core.SiseDates
import mx.sisetracker.data.db.SentenciaEntity
import mx.sisetracker.data.db.SentenciaHit
import mx.sisetracker.data.sentencias.SentenciaMatch
import mx.sisetracker.ui.components.EmptyState
import mx.sisetracker.ui.components.InfoChip
import mx.sisetracker.ui.components.ScreenTitle
import mx.sisetracker.ui.components.SearchField
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SiseCard
import mx.sisetracker.ui.components.StatusBarSpace
import mx.sisetracker.ui.components.StepRow
import mx.sisetracker.ui.components.cardNameLines
import mx.sisetracker.ui.components.highlightedSnippet

/** The sentencias saved to use in the user's cases, with a search over their whole text. */
@Composable
fun SentenciasScreen(
    onSearchPortal: () -> Unit,
    onOpen: (id: Long) -> Unit,
    /** Opens the text at a page where the words of the search are. */
    onOpenHit: (id: Long, page: Int, query: String) -> Unit,
    viewModel: SentenciasViewModel = viewModel(factory = SentenciasViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()

    Scaffold(topBar = { StatusBarSpace() }) { padding ->
        if (!state.loaded) return@Scaffold
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "title") {
                ScreenTitle(stringResource(R.string.sentencias_title), subtitle = summary(state))
            }
            if (state.savedCount == 0) {
                item(key = "empty") { EmptyLibrary(onSearchPortal) }
                return@LazyColumn
            }
            item(key = "portal") {
                Button(
                    onClick = onSearchPortal,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) { SearchPortalLabel() }
            }
            item(key = "find") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SearchField(
                        value = query,
                        onValueChange = viewModel::onQueryChange,
                        label = stringResource(R.string.sentencias_filter),
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    if (state.tags.isNotEmpty()) TagFilters(state.tags, state.tag, viewModel::onTagChange)
                }
            }
            if (state.matches.isEmpty()) {
                item(key = "none") {
                    EmptyState(
                        painterResource(R.drawable.ic_find_in_page),
                        stringResource(R.string.sentencias_none),
                        body = stringResource(R.string.sentencias_none_body),
                    )
                }
            }
            items(state.matches, key = { it.saved.sentencia.id }) { match ->
                SentenciaCard(
                    match = match,
                    onOpen = { onOpen(match.saved.sentencia.id) },
                    onOpenHit = { hit -> onOpenHit(hit.sentenciaId, hit.page, query) },
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .animateItem(),
                )
            }
        }
    }
}

@Composable
private fun summary(state: SentenciasUiState): String? {
    if (state.savedCount == 0) return null
    val saved = pluralStringResource(R.plurals.sentencias_count, state.savedCount, state.savedCount)
    if (state.passageCount == 0) return saved
    return saved + " · " + pluralStringResource(R.plurals.sentencias_passages, state.passageCount, state.passageCount)
}

@Composable
private fun SearchPortalLabel() {
    Icon(painterResource(R.drawable.ic_library_books), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
    Text(stringResource(R.string.sentencias_search_portal))
}

@Composable
private fun EmptyLibrary(onSearchPortal: () -> Unit) {
    EmptyState(
        painterResource(R.drawable.ic_library_books),
        stringResource(R.string.sentencias_empty),
        body = stringResource(R.string.sentencias_empty_body),
    ) {
        Button(onClick = onSearchPortal, modifier = Modifier.padding(top = 12.dp)) { SearchPortalLabel() }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionLabel(stringResource(R.string.sentencias_how))
            StepRow(1, stringResource(R.string.sentencias_how_search))
            StepRow(2, stringResource(R.string.sentencias_how_save))
            StepRow(3, stringResource(R.string.sentencias_how_use))
        }
    }
}

@Composable
private fun TagFilters(tags: List<String>, chosen: String?, onChange: (String?) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(tags, key = { it }) { tag ->
            FilterChip(
                selected = tag == chosen,
                onClick = { onChange(if (tag == chosen) null else tag) },
                label = { Text(tag) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_label), contentDescription = null) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SentenciaCard(
    match: SentenciaMatch,
    onOpen: () -> Unit,
    onOpenHit: (SentenciaHit) -> Unit,
    modifier: Modifier = Modifier,
) {
    val saved = match.saved
    SiseCard(onClick = onOpen, contentPadding = 0.dp, modifier = modifier) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SentenciaHeading(saved.sentencia)
            if (saved.tags.isNotEmpty() || saved.passages.isNotEmpty() || saved.cases.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    saved.tags.forEach { TagChip(it) }
                    if (saved.passages.isNotEmpty()) {
                        InfoChip(
                            pluralStringResource(R.plurals.sentencias_passages, saved.passages.size, saved.passages.size),
                            icon = painterResource(R.drawable.ic_format_quote),
                        )
                    }
                    if (saved.cases.isNotEmpty()) {
                        InfoChip(
                            pluralStringResource(R.plurals.sentencias_cases, saved.cases.size, saved.cases.size),
                            icon = painterResource(R.drawable.ic_folder),
                        )
                    }
                }
            }
        }
        match.hits.take(MAX_HITS_SHOWN).forEach { hit ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            HitRow(hit, paged = saved.sentencia.pageCount > 0, onClick = { onOpenHit(hit) })
        }
        if (match.hits.size > MAX_HITS_SHOWN) {
            val more = match.hits.size - MAX_HITS_SHOWN
            Text(
                pluralStringResource(R.plurals.sentencias_more_pages, more, more),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
        }
    }
}

private const val MAX_HITS_SHOWN = 2

@Composable
internal fun TagChip(tag: String) {
    InfoChip(
        tag,
        icon = painterResource(R.drawable.ic_label),
        container = MaterialTheme.colorScheme.secondaryContainer,
        content = MaterialTheme.colorScheme.onSecondaryContainer,
    )
}

/** What a sentencia is: asunto and expediente, órgano, date and the subject the portal gives it. */
@Composable
internal fun SentenciaHeading(sentencia: SentenciaEntity) {
    val colors = MaterialTheme.colorScheme
    Text(
        listOfNotNull(
            sentencia.tipoAsunto.ifEmpty { null },
            sentencia.fecha?.let(SiseDates::formatSpan),
        ).joinToString(" · "),
        style = MaterialTheme.typography.labelLarge,
        color = colors.secondary,
    )
    Text(sentencia.expediente, style = MaterialTheme.typography.titleLarge)
    Text(
        sentencia.organoName,
        style = MaterialTheme.typography.bodySmall,
        color = colors.onSurfaceVariant,
        maxLines = cardNameLines(),
        overflow = TextOverflow.Ellipsis,
    )
    val about = sentencia.tema.ifEmpty { sentencia.sintesis }
    if (about.isNotEmpty()) {
        Text(about, style = MaterialTheme.typography.bodyMedium, maxLines = cardNameLines() + 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HitRow(hit: SentenciaHit, paged: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val color = colors.onSecondaryContainer
    val background = colors.secondaryContainer
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (paged) {
            Text(
                stringResource(R.string.sentencia_page_short, hit.page),
                style = MaterialTheme.typography.labelLarge,
                color = colors.primary,
            )
        }
        Text(
            remember(hit.snippet, color, background) { highlightedSnippet(hit.snippet, color, background) },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
