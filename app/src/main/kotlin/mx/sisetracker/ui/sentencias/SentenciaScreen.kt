package mx.sisetracker.ui.sentencias

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import mx.sisetracker.R
import mx.sisetracker.core.SearchText
import mx.sisetracker.core.SentenciaCita
import mx.sisetracker.core.SintesisFormat
import mx.sisetracker.data.db.SentenciaEntity
import mx.sisetracker.data.db.SentenciaPassageEntity
import mx.sisetracker.data.sentencias.SavedSentencia
import mx.sisetracker.data.sentencias.reference
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.ui.components.BackButton
import mx.sisetracker.ui.components.EmptyState
import mx.sisetracker.ui.components.InfoChip
import mx.sisetracker.ui.components.SearchField
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SiseCard
import mx.sisetracker.ui.components.SiseTopAppBar
import mx.sisetracker.ui.components.TextSizeButton
import mx.sisetracker.ui.components.openInBrowser
import mx.sisetracker.ui.components.showsOwnCopyConfirmation
import mx.sisetracker.ui.theme.LocalBrandColors
import mx.sisetracker.ui.theme.ReadingStyle

private const val INFO_TAB = 0
private const val TEXT_TAB = 1

/**
 * A saved sentencia: "Ficha" says what it is and holds the user's work on
 * it, "Texto" is the whole ruling, where tapping a paragraph marks or copies
 * it with its citation. [openPage] opens the text there.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SentenciaScreen(
    onBack: () -> Unit,
    onOpenCase: (neun: String) -> Unit,
    /** Looks its case up, to follow what happened to the ruling. */
    onSearchCase: (SentenciaEntity) -> Unit,
    openPage: Int? = null,
    viewModel: SentenciaViewModel = viewModel(factory = SentenciaViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val find by viewModel.find.collectAsStateWithLifecycle()
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val copy = rememberCopyCitation()
    val scope = rememberCoroutineScope()
    val toolbarColor = LocalBrandColors.current.feature.toArgb()
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val pager = rememberPagerState(initialPage = if (openPage != null) TEXT_TAB else INFO_TAB) { 2 }
    val textList = rememberLazyListState()
    // The paragraph whose sheet is open, by its position in the text.
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }

    LaunchedEffect(deleted) { if (deleted) onBack() }

    // Where a search over every sentencia found the words.
    var opened by rememberSaveable { mutableStateOf(openPage == null) }
    LaunchedEffect(Unit) {
        if (opened) return@LaunchedEffect
        val page = openPage ?: return@LaunchedEffect
        val ready = snapshotFlow { state }.first { it.loaded && it.paragraphs.isNotEmpty() }
        snapshotFlow { find }.first { it.query.isEmpty() || it.words.isNotEmpty() }
        viewModel.findFrom(page)
        val at = ready.paragraphs.indexOfFirst { it.page >= page }
        if (at >= 0) textList.scrollToItem(at)
        opened = true
    }
    // Follows "Anterior" and "Siguiente", and what's typed.
    LaunchedEffect(find.position, opened) {
        val position = find.position
        if (opened && position != null) textList.animateScrollToItem(position)
    }

    val sentencia = state.saved?.sentencia
    Scaffold(
        topBar = {
            SiseTopAppBar(
                title = sentencia?.expediente.orEmpty(),
                subtitle = sentencia?.organoName.orEmpty(),
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (sentencia != null) {
                        if (pager.currentPage == TEXT_TAB) TextSizeButton(state.readingSize, viewModel::setReadingSize)
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.case_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sentencia_open_document)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_description), contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    scope.launch { context.openDocument(viewModel.document, sentencia) }
                                },
                            )
                            sentencia.documentUrl?.let { url ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.case_open_portal)) },
                                    leadingIcon = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
                                    onClick = {
                                        menuOpen = false
                                        context.openInBrowser(url, toolbarColor)
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sentencia_delete)) },
                                leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        val saved = state.saved ?: return@Scaffold
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            PrimaryTabRow(
                selectedTabIndex = pager.currentPage,
                containerColor = MaterialTheme.colorScheme.background,
                divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
            ) {
                listOf(R.string.sentencia_tab_info, R.string.sentencia_tab_text).forEachIndexed { index, title ->
                    Tab(
                        selected = pager.currentPage == index,
                        onClick = { scope.launch { pager.animateScrollToPage(index) } },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        Text(stringResource(title), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(vertical = 14.dp))
                    }
                }
            }
            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) { page ->
                if (page == INFO_TAB) {
                    InfoTab(
                        state = state,
                        saved = saved,
                        viewModel = viewModel,
                        onCopy = copy,
                        onOpenCase = onOpenCase,
                        onSearchCase = { onSearchCase(saved.sentencia) },
                        onOpenPassage = { passage ->
                            val at = state.paragraphs.indexOfFirst { it.isPassage(passage) }
                            if (at >= 0) {
                                scope.launch {
                                    textList.scrollToItem(at)
                                    pager.animateScrollToPage(TEXT_TAB)
                                }
                            }
                        },
                    )
                } else {
                    TextTab(
                        state = state,
                        saved = saved,
                        find = find,
                        list = textList,
                        onFindChange = viewModel::onFindChange,
                        onFindStep = viewModel::onFindStep,
                        onParagraph = { selected = it },
                        onOpenDocument = { scope.launch { context.openDocument(viewModel.document, saved.sentencia) } },
                    )
                }
            }
        }
    }

    val paragraph = selected?.let(state.paragraphs::getOrNull)
    val saved = state.saved
    if (paragraph != null && saved != null) {
        PassageSheet(
            paragraph = paragraph,
            passage = saved.passages.firstOrNull(paragraph::isPassage),
            paged = saved.sentencia.pageCount > 0,
            onCopy = { copy(citation(saved.sentencia, paragraph.text, paragraph.page)) },
            onSave = { comment -> viewModel.savePassage(paragraph, comment) },
            onRemove = viewModel::deletePassage,
            onDismiss = { selected = null },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.sentencia_delete_title)) },
            text = { Text(stringResource(R.string.sentencia_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete()
                    },
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

/** A quote with where it comes from. Only a document with pages of its own gives a page. */
private fun citation(sentencia: SentenciaEntity, quote: String, page: Int): String =
    SentenciaCita.quote(quote, sentencia.reference, page.takeIf { sentencia.pageCount > 0 })

@Composable
private fun rememberCopyCitation(): (String) -> Unit {
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.sentencia_clip_label)
    return remember(clipboard, context, scope, label) {
        { text ->
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, text)))
                if (showsOwnCopyConfirmation()) Toast.makeText(context, R.string.sentencia_copied, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** In the user's PDF or Word app: it gets a copy of this one document, to read only. */
private suspend fun Context.openDocument(document: File, sentencia: SentenciaEntity) {
    val type = sentencia.documentType
    val copied = try {
        withContext(Dispatchers.IO) {
            val folder = File(cacheDir, "shared").apply { mkdirs() }
            folder.listFiles()?.filter { it.name.startsWith(OPENED_PREFIX) }?.forEach(File::delete)
            document.copyTo(File(folder, "$OPENED_PREFIX${sentencia.expediente.replace('/', '-')}.${type.extension}"), overwrite = true)
        }
    } catch (e: IOException) {
        Toast.makeText(this, R.string.sentencia_document_missing, Toast.LENGTH_LONG).show()
        return
    }
    val uri = FileProvider.getUriForFile(this, "$packageName.files", copied)
    try {
        startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type.mimeType).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(this, R.string.sentencia_no_viewer, Toast.LENGTH_LONG).show()
    }
}

private const val OPENED_PREFIX = "sentencia "

// "Ficha"

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InfoTab(
    state: SentenciaUiState,
    saved: SavedSentencia,
    viewModel: SentenciaViewModel,
    onCopy: (String) -> Unit,
    onOpenCase: (neun: String) -> Unit,
    onSearchCase: () -> Unit,
    onOpenPassage: (SentenciaPassageEntity) -> Unit,
) {
    val sentencia = saved.sentencia
    var editingNote by rememberSaveable { mutableStateOf(false) }
    var addingTag by rememberSaveable { mutableStateOf(false) }
    var pickingCases by rememberSaveable { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "what") {
            SiseCard {
                SentenciaHeadingWhole(sentencia)
                Text(
                    stringResource(R.string.sentencia_check_firm),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { onCopy(sentencia.reference) }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Icon(painterResource(R.drawable.ic_content_copy), contentDescription = null)
                        Text(stringResource(R.string.sentencia_copy_reference), modifier = Modifier.padding(start = 8.dp))
                    }
                    TextButton(onClick = onSearchCase, contentPadding = PaddingValues(horizontal = 4.dp)) {
                        Icon(painterResource(R.drawable.ic_folder), contentDescription = null)
                        Text(stringResource(R.string.sentencia_search_case), modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }
        item(key = "cases") {
            Group(R.string.sentencia_cases) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.linkedCases.forEach { summary ->
                        AssistChip(
                            onClick = { onOpenCase(summary.case.neun) },
                            label = { Text(listOfNotNull(summary.case.expediente, summary.label?.ifEmpty { null }).joinToString(" · ")) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_folder), contentDescription = null) },
                        )
                    }
                    if (state.cases.isEmpty()) {
                        Hint(R.string.sentencia_no_cases)
                    } else {
                        AddChip(R.string.sentencia_link_case) { pickingCases = true }
                    }
                }
            }
        }
        item(key = "tags") {
            Group(R.string.sentencia_tags) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    saved.tags.forEach { tag ->
                        InputChip(
                            selected = false,
                            onClick = { viewModel.removeTag(tag) },
                            label = { Text(tag) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_label), contentDescription = null) },
                            trailingIcon = { Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.sentencia_remove_tag)) },
                        )
                    }
                    AddChip(R.string.sentencia_add_tag) { addingTag = true }
                }
            }
        }
        item(key = "note") {
            Group(R.string.sentencia_note) {
                if (sentencia.note.isEmpty()) {
                    AddChip(R.string.sentencia_add_note) { editingNote = true }
                } else {
                    SiseCard(onClick = { editingNote = true }) { Text(sentencia.note, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
        item(key = "passages") {
            Group(R.string.sentencia_passages) {
                if (saved.passages.isEmpty()) Hint(R.string.sentencia_no_passages)
            }
        }
        itemsIndexed(saved.passages, key = { _, passage -> "passage-${passage.id}" }) { _, passage ->
            PassageCard(
                passage = passage,
                paged = sentencia.pageCount > 0,
                onOpen = { onOpenPassage(passage) },
                onCopy = { onCopy(citation(sentencia, passage.quote, passage.page)) },
                modifier = Modifier.animateItem(),
            )
        }
    }

    if (editingNote) NoteSheet(sentencia.note, onSave = viewModel::saveNote, onDismiss = { editingNote = false })
    if (addingTag) TagSheet(state.otherTags, onAdd = viewModel::addTag, onDismiss = { addingTag = false })
    if (pickingCases) CasesSheet(state.cases, saved.cases, onChange = viewModel::setCase, onDismiss = { pickingCases = false })
}

/** As on the cards, with nothing cut. */
@Composable
private fun SentenciaHeadingWhole(sentencia: SentenciaEntity) {
    val colors = MaterialTheme.colorScheme
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                sentencia.reference,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                listOf(sentencia.materia, sentencia.circuito, stringResource(R.string.sentencia_neun, sentencia.neun))
                    .filter { it.isNotEmpty() }
                    .joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            if (sentencia.tema.isNotEmpty()) Labelled(R.string.sentencia_tema, sentencia.tema)
            if (sentencia.sintesis.isNotEmpty()) Labelled(R.string.sentencia_sintesis, sentencia.sintesis)
        }
    }
}

@Composable
private fun Labelled(label: Int, text: String) {
    Column(modifier = Modifier.padding(top = 4.dp)) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Group(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.padding(top = 4.dp)) {
        SectionLabel(stringResource(title), modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        content()
    }
}

@Composable
private fun Hint(text: Int) {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun AddChip(text: Int, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(stringResource(text)) },
        leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
    )
}

@Composable
private fun PassageCard(
    passage: SentenciaPassageEntity,
    paged: Boolean,
    onOpen: () -> Unit,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SiseCard(onClick = onOpen, modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (paged) {
                InfoChip(stringResource(R.string.sentencia_page_short, passage.page), icon = painterResource(R.drawable.ic_format_quote))
            }
            Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onCopy) {
                    Icon(painterResource(R.drawable.ic_content_copy), contentDescription = stringResource(R.string.sentencia_copy_quote))
                }
            }
        }
        Text(passage.quote, style = ReadingStyle.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight))
        if (passage.comment.isNotEmpty()) {
            Text(passage.comment, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

// "Texto"

@Composable
private fun TextTab(
    state: SentenciaUiState,
    saved: SavedSentencia,
    find: FindState,
    list: LazyListState,
    onFindChange: (String) -> Unit,
    onFindStep: (Int) -> Unit,
    onParagraph: (position: Int) -> Unit,
    onOpenDocument: () -> Unit,
) {
    if (state.paragraphs.isEmpty()) {
        EmptyState(
            painterResource(R.drawable.ic_description),
            stringResource(R.string.sentencia_no_text),
            body = stringResource(R.string.sentencia_no_text_body),
        ) {
            TextButton(onClick = onOpenDocument) { Text(stringResource(R.string.sentencia_open_document)) }
        }
        return
    }
    val paged = saved.sentencia.pageCount > 0
    val scale = SettingsStore.READING_SCALES[state.readingSize]
    val style = ReadingStyle.copy(fontSize = ReadingStyle.fontSize * scale, lineHeight = ReadingStyle.lineHeight * scale)
    Column(modifier = Modifier.imePadding()) {
        FindBar(find, onFindChange, onFindStep)
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // One item per paragraph, so its position in the text is its position in the list.
            itemsIndexed(state.paragraphs, key = { _, paragraph -> "${paragraph.page}/${paragraph.index}" }) { position, paragraph ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 656.dp),
                ) {
                    if (paged && paragraph.index == 0) PageMark(paragraph.page, saved.sentencia.pageCount)
                    Paragraph(
                        paragraph = paragraph,
                        style = style,
                        words = find.words,
                        isCurrent = position == find.position,
                        passage = saved.passages.firstOrNull(paragraph::isPassage),
                        onClick = { onParagraph(position) },
                    )
                }
            }
        }
    }
}

/** "Buscar en esta sentencia", with how many places have the words and arrows to go through them. */
@Composable
private fun FindBar(find: FindState, onChange: (String) -> Unit, onStep: (Int) -> Unit) {
    Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
        SearchField(value = find.query, onValueChange = onChange, label = stringResource(R.string.sentencia_find))
        if (find.words.isEmpty()) {
            Text(
                stringResource(R.string.sentencia_tap_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, top = 6.dp, bottom = 4.dp),
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (find.found.isEmpty()) {
                        stringResource(R.string.sentencia_find_none)
                    } else {
                        stringResource(R.string.sentencia_find_position, find.current + 1, find.found.size)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 16.dp),
                )
                IconButton(onClick = { onStep(-1) }, enabled = find.found.size > 1) {
                    Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.sentencia_find_previous))
                }
                IconButton(onClick = { onStep(1) }, enabled = find.found.size > 1) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.sentencia_find_next))
                }
            }
        }
    }
}

@Composable
private fun PageMark(page: Int, pages: Int) {
    Row(
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.sentencia_page, page, pages),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.secondary,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Paragraph(
    paragraph: TextParagraph,
    style: TextStyle,
    words: List<String>,
    isCurrent: Boolean,
    passage: SentenciaPassageEntity?,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val brand = LocalBrandColors.current
    val heading = remember(paragraph.text) { SintesisFormat.isHeading(paragraph.text) }
    val found = SpanStyle(fontWeight = FontWeight.Bold, color = colors.onSecondaryContainer, background = colors.secondaryContainer)
    val text = remember(paragraph.text, words, found) {
        buildAnnotatedString {
            append(paragraph.text)
            SearchText.ranges(paragraph.text, words).forEach { addStyle(found, it.first, it.last + 1) }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(MaterialTheme.shapes.small)
            .then(
                when {
                    passage != null -> Modifier.background(brand.newTint)
                    isCurrent -> Modifier.background(colors.surfaceContainerHigh)
                    else -> Modifier
                },
            )
            .clickable(onClickLabel = stringResource(R.string.sentencia_passage_title), onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text,
            style = if (heading) style.copy(fontWeight = FontWeight.SemiBold) else style,
            color = if (heading) colors.primary else colors.onSurface,
        )
        if (passage != null && passage.comment.isNotEmpty()) {
            Text(passage.comment, style = MaterialTheme.typography.bodySmall, color = colors.secondary)
        }
    }
}
