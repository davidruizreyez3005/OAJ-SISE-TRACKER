package mx.sisetracker.ui.searchacuerdos

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.sisetracker.R
import mx.sisetracker.core.SiseDates
import mx.sisetracker.data.db.AcuerdoSearchResult
import mx.sisetracker.data.db.SnippetMarkers
import mx.sisetracker.ui.components.BackButton
import mx.sisetracker.ui.components.EmptyState
import mx.sisetracker.ui.components.SearchField
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SiseCard
import mx.sisetracker.ui.components.SiseTopAppBar
import mx.sisetracker.ui.components.cardNameLines

/** Full-text search over every saved résumé and síntesis. */
@Composable
fun AcuerdoSearchScreen(
    onBack: () -> Unit,
    onOpenAcuerdo: (neun: String, orden: Int) -> Unit,
    onOpenCase: (neun: String) -> Unit,
    viewModel: AcuerdoSearchViewModel = viewModel(factory = AcuerdoSearchViewModel.Factory),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    // Not when coming back from a result, or with the words already given.
    var asked by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked && query.isEmpty()) focus.requestFocus()
        asked = true
    }

    Scaffold(
        topBar = {
            SiseTopAppBar(
                title = stringResource(R.string.acuerdo_search_title),
                navigationIcon = { BackButton(onBack) },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            SearchField(
                value = query,
                onValueChange = viewModel::onQueryChange,
                label = stringResource(R.string.acuerdo_search_field),
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp)
                    .focusRequester(focus),
            )
            val found = results
            when {
                found == null -> Hint(R.string.acuerdo_search_hint_title, R.string.acuerdo_search_hint)
                found.isEmpty() -> Hint(R.string.acuerdo_search_empty, R.string.acuerdo_search_empty_body)
                else -> LazyColumn(
                    modifier = Modifier.imePadding(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "count") {
                        SectionLabel(
                            pluralStringResource(R.plurals.acuerdo_search_count, found.size, found.size),
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                    items(found, key = { "${it.neun}/${it.orden}" }) { result ->
                        ResultCard(
                            result = result,
                            onOpenAcuerdo = { onOpenAcuerdo(result.neun, result.orden) },
                            onOpenCase = { onOpenCase(result.neun) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(@StringRes title: Int, @StringRes body: Int) {
    EmptyState(painterResource(R.drawable.ic_find_in_page), stringResource(title), body = stringResource(body))
}

/** The words found first, then which acuerdo they're from. */
@Composable
private fun ResultCard(
    result: AcuerdoSearchResult,
    onOpenAcuerdo: () -> Unit,
    onOpenCase: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val highlight = colors.onSecondaryContainer
    val highlightBackground = colors.secondaryContainer
    SiseCard(onClick = onOpenAcuerdo, contentPadding = 0.dp, modifier = modifier) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(
                    R.string.acuerdo_search_result,
                    result.expediente,
                    result.numero,
                    result.fechaPublicacion?.let(SiseDates::formatSpan) ?: stringResource(R.string.acuerdo_sin_publicar),
                ),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                remember(result.snippet, highlight, highlightBackground) {
                    highlighted(result.snippet, highlight, highlightBackground)
                },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                result.organoName,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = cardNameLines(),
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onOpenCase, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)) {
            Text(stringResource(R.string.acuerdo_search_open_case))
        }
    }
}

/** The snippet on one line, with the matched words bold on a gold tint. */
private fun highlighted(snippet: String, color: Color, background: Color): AnnotatedString = buildAnnotatedString {
    var rest = snippet.replace('\n', ' ')
    while (rest.isNotEmpty()) {
        val start = rest.indexOf(SnippetMarkers.START)
        if (start < 0) {
            append(rest)
            break
        }
        append(rest.substring(0, start))
        val end = rest.indexOf(SnippetMarkers.END, start + 1).takeIf { it >= 0 } ?: rest.length
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = color, background = background)) {
            append(rest.substring(start + 1, end))
        }
        rest = if (end < rest.length) rest.substring(end + 1) else ""
    }
}
