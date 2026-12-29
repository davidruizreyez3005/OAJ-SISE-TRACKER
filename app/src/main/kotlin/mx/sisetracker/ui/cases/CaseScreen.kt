package mx.sisetracker.ui.cases

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch
import mx.sisetracker.R
import mx.sisetracker.core.OrganoTitle
import mx.sisetracker.core.SintesisFormat
import mx.sisetracker.core.SiseDates
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.db.AcuerdoEntity
import mx.sisetracker.data.db.AsuntoRelacionadoEntity
import mx.sisetracker.data.db.CapturaEntryEntity
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.db.CaseNoteEntity
import mx.sisetracker.data.db.OfficialAcuerdoEntity
import mx.sisetracker.data.db.ResolucionEntity
import mx.sisetracker.data.db.SentenciaEntity
import mx.sisetracker.data.download.DownloadState
import mx.sisetracker.data.download.SavedFiles
import mx.sisetracker.data.download.openIntent
import mx.sisetracker.ui.components.BackButton
import mx.sisetracker.ui.components.CollapsingHeader
import mx.sisetracker.ui.components.DateColumn
import mx.sisetracker.ui.components.EmptyState
import mx.sisetracker.ui.components.IconBadge
import mx.sisetracker.ui.components.InfoChip
import mx.sisetracker.ui.components.MessageCard
import mx.sisetracker.ui.components.MessageTone
import mx.sisetracker.ui.components.NewBadge
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SiseCard
import mx.sisetracker.ui.components.SiseMotion
import mx.sisetracker.ui.components.SiseSheet
import mx.sisetracker.ui.components.SiseTopAppBar
import mx.sisetracker.ui.components.dateLine
import mx.sisetracker.ui.components.monthYear
import mx.sisetracker.ui.components.openInBrowser
import mx.sisetracker.ui.components.portalErrorText
import mx.sisetracker.ui.components.rememberCollapsingHeaderState
import mx.sisetracker.ui.components.rememberCopyPortalLink
import mx.sisetracker.ui.dates.DateSheet
import mx.sisetracker.ui.sentencias.SentenciaHeading
import mx.sisetracker.ui.theme.LocalBrandColors
import mx.sisetracker.ui.theme.ReadingStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaseScreen(
    onBack: () -> Unit,
    onOpenAcuerdo: (orden: Int) -> Unit,
    onSearchRelated: (AsuntoRelacionadoEntity) -> Unit,
    onOpenCase: (neun: String) -> Unit,
    onOpenSentencia: (id: Long) -> Unit = {},
    onSearchSentencias: () -> Unit = {},
    onOfficialFile: () -> Unit = {},
    viewModel: CaseViewModel = viewModel(factory = CaseViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val copyPortalLink = rememberCopyPortalLink()
    val context = LocalContext.current
    val toolbarColor = LocalBrandColors.current.feature.toArgb()
    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editingNote by rememberSaveable { mutableStateOf(false) }
    var confirmDownload by remember { mutableStateOf(false) }
    var confirmArchive by remember { mutableStateOf(false) }
    // The date being edited by id, 0 for a new one, null for none: the sheet survives rotation.
    var editingDate by rememberSaveable { mutableStateOf<Long?>(null) }

    val message = state.message?.let { messageText(it) }
    val undo = stringResource(R.string.action_undo)
    LaunchedEffect(state.message) {
        val shown = state.message
        if (message != null && shown != null) {
            val undoable = shown is CaseMessage.Archived || shown is CaseMessage.DateDeleted
            val result = snackbarHostState.showSnackbar(
                message,
                actionLabel = if (undoable) undo else null,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.onUndo(shown)
            viewModel.onMessageShown()
        }
    }
    LaunchedEffect(state.deleted) {
        if (state.deleted) onBack()
    }

    Scaffold(
        topBar = {
            SiseTopAppBar(
                title = state.case?.expediente.orEmpty(),
                navigationIcon = { BackButton(onBack) },
                actions = {
                    if (state.case != null) {
                        IconButton(onClick = viewModel::refresh, enabled = !state.refreshing) {
                            Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.case_refresh))
                        }
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.case_more))
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.case_open_portal)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    state.case?.let { context.openInBrowser(it.caseUrl, toolbarColor) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.case_copy_portal_link)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_content_copy), contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    state.case?.let { copyPortalLink(it.caseUrl) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(if (state.archived) R.string.case_unarchive else R.string.case_archive)) },
                                leadingIcon = {
                                    Icon(
                                        painterResource(if (state.archived) R.drawable.ic_unarchive else R.drawable.ic_archive),
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    when {
                                        state.archived -> viewModel.setArchived(false)
                                        // Its reminders stop: say so before a date is missed.
                                        state.dates.isNotEmpty() -> confirmArchive = true
                                        else -> viewModel.setArchived(true)
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.case_delete)) },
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
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val case = state.case
        if (case == null) {
            if (state.loaded && !state.deleted) {
                Text(
                    stringResource(R.string.case_removed),
                    modifier = Modifier
                        .padding(padding)
                        .padding(24.dp),
                )
            }
        } else {
            val header = rememberCollapsingHeaderState()
            val pager = rememberPagerState { TAB_COUNT }
            val scope = rememberCoroutineScope()
            // Pull to refresh wraps everything, so the header opens before the pull starts.
            PullToRefreshBox(
                isRefreshing = state.refreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(header.connection),
                ) {
                    CollapsingHeader(header) {
                        if (state.archived) {
                            MessageCard(
                                stringResource(R.string.case_archived),
                                icon = painterResource(R.drawable.ic_archive),
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                            ) {
                                TextButton(onClick = { viewModel.setArchived(false) }) { Text(stringResource(R.string.case_unarchive)) }
                            }
                        }
                        CaseHeader(
                            case = case,
                            note = state.note,
                            nextDate = state.nextDate,
                            today = state.today,
                            onOpenDates = { scope.launch { pager.animateScrollToPage(DATES_TAB) } },
                            onEditNote = { editingNote = true },
                            onDownload = { confirmDownload = true },
                        )
                        DownloadCard(
                            state = state.download,
                            onOpen = { files ->
                                try {
                                    context.startActivity(files.openIntent(context))
                                } catch (e: ActivityNotFoundException) {
                                    Toast.makeText(context, R.string.download_no_viewer, Toast.LENGTH_LONG).show()
                                }
                            },
                            onCancel = viewModel::cancelDownload,
                            onRetry = {
                                viewModel.onDownloadDismissed()
                                viewModel.startDownload()
                            },
                            onDismiss = viewModel::onDownloadDismissed,
                        )
                    }
                    CaseTabs(state, pager)
                    // Swipe between the tabs.
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) { page ->
                        if (page == 0) {
                            AcuerdoList(state.acuerdos, state.official, state.newOrdenes, onOpenAcuerdo)
                        } else if (page == DATES_TAB) {
                            CaseDatesTab(state, onAdd = { editingDate = 0 }, onEdit = { editingDate = it.id })
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                when (page) {
                                    2 -> resoluciones(state.resoluciones) { url -> context.openInBrowser(url, toolbarColor) }
                                    3 -> relacionados(state.relacionados, state.savedNeuns, onSearchRelated, onOpenCase)
                                    4 -> sentencias(state.sentencias, onOpenSentencia, onSearchSentencias)
                                    else -> captura(case, state.captura)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (editingNote) {
        NoteSheet(
            note = state.note,
            onSave = viewModel::saveNote,
            onDismiss = { editingNote = false },
        )
    }

    editingDate?.let { id ->
        val date = (state.dates.mapNotNull { it.own } + state.pastDates).firstOrNull { it.id == id }
        // Loaded and not there: deleted meanwhile.
        if (id == 0L || date != null) {
            DateSheet(
                date = date,
                onSave = { viewModel.saveDate(it, id) },
                onDelete = date?.let { { viewModel.deleteDate(it) } },
                onDismiss = { editingDate = null },
                now = state.now,
            )
        }
    }

    if (confirmArchive) {
        AlertDialog(
            onDismissRequest = { confirmArchive = false },
            icon = { Icon(painterResource(R.drawable.ic_archive), contentDescription = null) },
            title = { Text(stringResource(R.string.case_archive_title)) },
            text = { Text(pluralStringResource(R.plurals.case_archive_dates, state.dates.size, state.dates.size)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmArchive = false
                        viewModel.setArchived(true)
                    },
                ) { Text(stringResource(R.string.case_archive)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmArchive = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (confirmDownload) {
        AlertDialog(
            onDismissRequest = { confirmDownload = false },
            icon = { Icon(painterResource(R.drawable.ic_download), contentDescription = null) },
            title = { Text(stringResource(R.string.download_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.download_body))
                    Text(stringResource(R.string.download_privacy), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(R.string.download_official_body))
                    OutlinedButton(
                        onClick = {
                            confirmDownload = false
                            onOfficialFile()
                        },
                    ) { Text(stringResource(R.string.download_official)) }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDownload = false
                        viewModel.startDownload()
                    },
                ) { Text(stringResource(R.string.download_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDownload = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.case_delete_title)) },
            text = { Text(stringResource(R.string.case_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        viewModel.delete()
                    },
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun messageText(message: CaseMessage): String = when (message) {
    is CaseMessage.Refreshed -> if (message.newCount == 0) {
        stringResource(R.string.case_refreshed_none)
    } else {
        pluralStringResource(R.plurals.case_refreshed_new, message.newCount, message.newCount)
    }
    CaseMessage.NotFoundOnPortal -> stringResource(R.string.case_not_found_on_portal)
    is CaseMessage.Failed -> portalErrorText(message.error, message.location)
    CaseMessage.Archived -> stringResource(R.string.case_archived_done)
    is CaseMessage.DateDeleted -> stringResource(R.string.date_deleted)
}

/** Under the header while the case downloads, and until its result is dismissed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadCard(
    state: DownloadState,
    onOpen: (SavedFiles) -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
    val icon = painterResource(R.drawable.ic_download)
    when (state) {
        DownloadState.Idle -> Unit
        DownloadState.Queued -> MessageCard(stringResource(R.string.download_queued), modifier, icon = icon) {
            TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
        }
        is DownloadState.Running -> {
            val (done, total) = state.progress
            MessageCard(stringResource(R.string.download_running, done, total), modifier, icon = icon) {
                LinearProgressIndicator(progress = { done.toFloat() / total.coerceAtLeast(1) }, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
            }
        }
        is DownloadState.Finished -> {
            val folder = state.files.folder
            val text = listOfNotNull(
                if (folder != null) stringResource(R.string.download_done, folder) else stringResource(R.string.download_done_share),
                if (state.missing > 0) pluralStringResource(R.plurals.download_missing, state.missing, state.missing) else null,
            )
            MessageCard(text.joinToString("\n"), modifier, icon = icon) {
                FlowRow {
                    TextButton(onClick = { onOpen(state.files) }) {
                        Text(stringResource(if (folder != null) R.string.action_open else R.string.download_share))
                    }
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
                }
            }
        }
        DownloadState.Failed -> MessageCard(stringResource(R.string.download_failed), modifier, tone = MessageTone.ERROR) {
            FlowRow {
                TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
            }
        }
    }
}

private val checkedFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

/**
 * What the case is, its next date, the user's label and note, and the two
 * things to do with it. It scrolls away before the lists; the bar keeps the
 * expediente. The case's own numbers are on the "Datos" tab.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaseHeader(
    case: CaseEntity,
    note: CaseNoteEntity?,
    nextDate: CaseDate?,
    today: LocalDate,
    onOpenDates: () -> Unit,
    onEditNote: () -> Unit,
    onDownload: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(case.tipoAsuntoName, style = MaterialTheme.typography.labelLarge, color = colors.secondary)
            Text(case.organoName, style = MaterialTheme.typography.titleMedium)
        }
        nextDate?.let { date ->
            HeaderRow(
                painterResource(R.drawable.ic_event),
                colors.primary,
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .clickable(onClickLabel = stringResource(R.string.case_dates_open), onClick = onOpenDates)
                    .padding(vertical = 6.dp),
            ) {
                Text(dateLine(date, today), style = MaterialTheme.typography.titleSmall, color = colors.primary)
            }
        }
        note?.label?.takeIf { it.isNotEmpty() }?.let { label ->
            InfoChip(
                label,
                icon = painterResource(R.drawable.ic_label),
                container = colors.secondaryContainer,
                content = colors.onSecondaryContainer,
            )
        }
        note?.note?.takeIf { it.isNotEmpty() }?.let { text ->
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(colors.surfaceContainer)
                    .clickable(onClickLabel = stringResource(R.string.case_note_edit), onClick = onEditNote)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(
                onClick = onEditNote,
                label = { Text(stringResource(R.string.case_note_menu)) },
                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize)) },
            )
            AssistChip(
                onClick = onDownload,
                label = { Text(stringResource(R.string.case_download)) },
                leadingIcon = {
                    Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
                },
            )
        }
        val checked = Instant.ofEpochMilli(case.lastCheckedAt).atZone(ZoneId.systemDefault()).format(checkedFormat)
        Text(stringResource(R.string.case_checked, checked), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun HeaderRow(icon: Painter, tint: Color, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        content()
    }
}

private const val TAB_COUNT = 6
private const val DATES_TAB = 1

/** Names with their counts; they scroll when they don't fit. */
@Composable
private fun CaseTabs(state: CaseUiState, pager: PagerState) {
    val scope = rememberCoroutineScope()
    val titles = listOf(
        stringResource(R.string.case_tab_acuerdos, state.acuerdos.size),
        stringResource(R.string.case_tab_fechas, state.dates.size),
        stringResource(R.string.case_tab_resoluciones, state.resoluciones.size),
        stringResource(R.string.case_tab_relacionados, state.relacionados.size),
        stringResource(R.string.case_tab_sentencias, state.sentencias.size),
        stringResource(R.string.case_tab_datos),
    )
    PrimaryScrollableTabRow(
        selectedTabIndex = pager.currentPage,
        edgePadding = 8.dp,
        minTabWidth = 0.dp,
        containerColor = MaterialTheme.colorScheme.background,
        divider = { HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) },
    ) {
        titles.forEachIndexed { index, title ->
            val selected = pager.currentPage == index
            Tab(
                selected = selected,
                onClick = { scope.launch { pager.animateScrollToPage(index) } },
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
                )
            }
        }
    }
}

/**
 * "Etiqueta y nota": the user's own words for the case, kept on the phone
 * only. A sheet, like the órgano picker, so a long note has room.
 */
@Composable
private fun NoteSheet(note: CaseNoteEntity?, onSave: (label: String, note: String) -> Unit, onDismiss: () -> Unit) {
    var label by rememberSaveable { mutableStateOf(note?.label.orEmpty()) }
    var text by rememberSaveable { mutableStateOf(note?.note.orEmpty()) }
    val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false)
    SiseSheet(onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.case_note_title), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = label,
                onValueChange = { label = it.take(MAX_LABEL_LENGTH) },
                label = { Text(stringResource(R.string.case_note_label)) },
                supportingText = { Text(stringResource(R.string.case_note_label_help)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_label), contentDescription = null) },
                singleLine = true,
                keyboardOptions = sentences,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_NOTE_LENGTH) },
                label = { Text(stringResource(R.string.case_note_text)) },
                minLines = 4,
                maxLines = 10,
                keyboardOptions = sentences,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.case_note_private),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    onClick = {
                        onSave(label, text)
                        close()
                    },
                ) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
}

private const val MAX_LABEL_LENGTH = 40
private const val MAX_NOTE_LENGTH = 2000

private fun LazyListScope.empty(@DrawableRes icon: Int, @StringRes title: Int, @StringRes body: Int) {
    item(key = "empty") { EmptyState(painterResource(icon), stringResource(title), body = stringResource(body)) }
}

/** The acuerdos newest first, under a header per month that stays while its acuerdos scroll. */
@Composable
private fun AcuerdoList(
    acuerdos: List<AcuerdoEntity>,
    official: List<OfficialAcuerdoEntity>,
    newOrdenes: Set<Int>,
    onOpen: (Int) -> Unit,
) {
    val months = remember(acuerdos) { byMonth(acuerdos) }
    var showOfficial by rememberSaveable { mutableStateOf(false) }
    var reading by remember { mutableStateOf<OfficialAcuerdoEntity?>(null) }
    reading?.let { OfficialAcuerdoSheet(it, onDismiss = { reading = null }) }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        if (official.isNotEmpty()) {
            item(key = "official") {
                OfficialHeader(official.size, expanded = showOfficial, onClick = { showOfficial = !showOfficial })
            }
            if (showOfficial) {
                items(official, key = { "official:${it.position}" }, contentType = { "acuerdo" }) { acuerdo ->
                    AcuerdoRow(
                        fechaAuto = acuerdo.fechaAuto,
                        // No month headers here, so the year goes in the title.
                        title = stringResource(R.string.acuerdo_chip_auto, SiseDates.formatSpan(acuerdo.fechaAuto)),
                        text = acuerdo.sintesis,
                        fechaPublicacion = acuerdo.fechaPublicacion,
                        tipoCuaderno = acuerdo.tipoCuaderno,
                        isNew = false,
                        onClick = { reading = acuerdo },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
        if (acuerdos.isEmpty()) empty(R.drawable.ic_description, R.string.case_no_acuerdos_title, R.string.case_no_acuerdos)
        months.forEachIndexed { index, month ->
            stickyHeader(key = "month:$index", contentType = "month") {
                SectionLabel(
                    monthYear(month.first().fechaAuto),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp),
                )
            }
            items(month, key = { it.orden }, contentType = { "acuerdo" }) { acuerdo ->
                AcuerdoRow(
                    fechaAuto = acuerdo.fechaAuto,
                    title = stringResource(R.string.acuerdo_numero, acuerdo.numero),
                    text = acuerdo.resumen,
                    fechaPublicacion = acuerdo.fechaPublicacion,
                    tipoCuaderno = acuerdo.tipoCuaderno,
                    isNew = acuerdo.orden in newOrdenes,
                    onClick = { onOpen(acuerdo.orden) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

/** Unfolds the acuerdos the case page leaves out: easy to miss otherwise, so it's first. */
@Composable
private fun OfficialHeader(count: Int, expanded: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(LocalBrandColors.current.newTint)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(pluralStringResource(R.plurals.case_official_count, count, count), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.case_official_help), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(
            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
            contentDescription = stringResource(if (expanded) R.string.case_official_hide else R.string.case_official_show),
        )
    }
}

@Composable
private fun OfficialAcuerdoSheet(acuerdo: OfficialAcuerdoEntity, onDismiss: () -> Unit) {
    SiseSheet(onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.acuerdo_chip_auto, SiseDates.formatSpan(acuerdo.fechaAuto)), style = MaterialTheme.typography.titleLarge)
            Text(
                listOfNotNull(
                    acuerdo.tipoCuaderno,
                    acuerdo.fechaPublicacion?.let { stringResource(R.string.acuerdo_chip_publicado, SiseDates.formatSpan(it)) },
                    stringResource(R.string.case_official_tag),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SelectionContainer { Text(acuerdo.sintesis, style = ReadingStyle) }
        }
    }
}

/** Runs of acuerdos whose auto is from the same month. The order stays the portal's, so a month may come up twice. */
private fun byMonth(acuerdos: List<AcuerdoEntity>): List<List<AcuerdoEntity>> {
    val runs = mutableListOf<MutableList<AcuerdoEntity>>()
    for (acuerdo in acuerdos) {
        val run = runs.lastOrNull()
        if (run != null && YearMonth.from(run.last().fechaAuto) == YearMonth.from(acuerdo.fechaAuto)) {
            run += acuerdo
        } else {
            runs += mutableListOf(acuerdo)
        }
    }
    return runs
}

/** The résumé without its place and date, with its title, when it has one, in bold. */
private fun acuerdoPreview(resumen: String): AnnotatedString = buildAnnotatedString {
    val text = SintesisFormat.preview(resumen)
    append(text)
    addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), 0, SintesisFormat.titleLength(text))
}

/** One acuerdo: its day, what it says, and where and when it was published. New ones are tinted gold. */
@Composable
private fun AcuerdoRow(
    fechaAuto: LocalDate,
    title: String,
    text: String,
    fechaPublicacion: LocalDate?,
    tipoCuaderno: String,
    isNew: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(if (isNew) LocalBrandColors.current.newTint else colors.background)
            .clickable(onClick = onClick),
    ) {
        Row(modifier = Modifier.padding(start = 12.dp, end = 20.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
            DateColumn(fechaAuto)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (isNew) NewBadge(stringResource(R.string.new_badge))
                }
                Text(
                    remember(text) { acuerdoPreview(text) },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                val published = fechaPublicacion
                    ?.let { stringResource(R.string.acuerdo_chip_publicado, SiseDates.formatSpan(it)) }
                    ?: stringResource(R.string.acuerdo_chip_sin_publicar)
                Text(
                    listOf(tipoCuaderno, published).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(modifier = Modifier.padding(start = 68.dp), color = colors.outlineVariant)
    }
}

private fun LazyListScope.resoluciones(resoluciones: List<ResolucionEntity>, onOpenFile: (String) -> Unit) {
    if (resoluciones.isEmpty()) empty(R.drawable.ic_gavel, R.string.case_no_resoluciones, R.string.case_no_resoluciones_body)
    items(resoluciones, key = { it.position }) { resolucion ->
        SiseCard(modifier = Modifier.animateItem()) {
            Row(verticalAlignment = Alignment.Top) {
                IconBadge(painterResource(R.drawable.ic_description), size = 36.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        stringResource(R.string.resolucion_fecha, SiseDates.formatSpan(resolucion.fechaIngreso)),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Text(resolucion.tema, style = MaterialTheme.typography.bodyMedium)
                    resolucion.archivoUrl?.let { url ->
                        TextButton(onClick = { onOpenFile(url) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.resolucion_open), modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                }
            }
        }
    }
}

/** The saved sentencias the user marked for this case, and the way to find more. */
private fun LazyListScope.sentencias(sentencias: List<SentenciaEntity>, onOpen: (id: Long) -> Unit, onSearch: () -> Unit) {
    if (sentencias.isEmpty()) {
        item(key = "empty") {
            EmptyState(
                painterResource(R.drawable.ic_library_books),
                stringResource(R.string.case_no_sentencias),
                body = stringResource(R.string.case_no_sentencias_body),
            ) { TextButton(onClick = onSearch) { Text(stringResource(R.string.sentencias_search_portal)) } }
        }
        return
    }
    items(sentencias, key = { it.id }) { sentencia ->
        SiseCard(onClick = { onOpen(sentencia.id) }, modifier = Modifier.animateItem()) { SentenciaHeading(sentencia) }
    }
    item(key = "more") {
        TextButton(onClick = onSearch) {
            Icon(painterResource(R.drawable.ic_library_books), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.sentencias_search_portal), modifier = Modifier.padding(start = 8.dp))
        }
    }
}

private fun LazyListScope.relacionados(
    relacionados: List<AsuntoRelacionadoEntity>,
    savedNeuns: Set<String>,
    onSearch: (AsuntoRelacionadoEntity) -> Unit,
    onOpenCase: (String) -> Unit,
) {
    if (relacionados.isEmpty()) empty(R.drawable.ic_link, R.string.case_no_relacionados, R.string.case_no_relacionados_body)
    items(relacionados, key = { it.position }) { relacionado ->
        SiseCard(modifier = Modifier.animateItem()) {
            Row(verticalAlignment = Alignment.Top) {
                IconBadge(
                    painterResource(R.drawable.ic_link),
                    size = 36.dp,
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(relacionado.expediente, style = MaterialTheme.typography.titleMedium)
                    Text(
                        OrganoTitle.tipoAsunto(relacionado.organo),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    Text(OrganoTitle.organo(relacionado.organo), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.relacionado_fecha, SiseDates.formatSpan(relacionado.fechaRelacion)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (relacionado.relatedNeun in savedNeuns) {
                        TextButton(onClick = { onOpenCase(relacionado.relatedNeun) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Text(stringResource(R.string.action_open))
                        }
                    } else {
                        TextButton(onClick = { onSearch(relacionado) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                            Text(stringResource(R.string.relacionado_search))
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.captura(case: CaseEntity, entries: List<CapturaEntryEntity>) {
    item(key = "case") {
        SiseCard {
            DataPair(stringResource(R.string.pdf_neun), case.neun)
            if (case.noControlOcc.isNotEmpty()) DataPair(stringResource(R.string.pdf_occ), case.noControlOcc)
        }
    }
    item(key = "captura") {
        Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp)) {
            SectionLabel(stringResource(R.string.pdf_captura))
            val note = when {
                entries.isEmpty() -> stringResource(R.string.case_no_captura)
                case.partyCount > 1 -> stringResource(R.string.captura_parties, case.partyCount)
                else -> null
            }
            if (note != null) {
                Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    entries.groupBy { it.section }.forEach { (section, sectionEntries) ->
        item(key = "section:$section") { CapturaSection(section, sectionEntries) }
    }
}

@Composable
private fun DataPair(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A collapsible "Captura de Información" section; each record is separated by a divider. */
@Composable
private fun CapturaSection(title: String, entries: List<CapturaEntryEntity>) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, SiseMotion.spec(), label = "chevron")
    SiseCard(contentPadding = 0.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(if (expanded) R.string.action_collapse else R.string.action_expand),
                modifier = Modifier.rotate(rotation),
            )
        }
        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(SiseMotion.spec()) + expandVertically(SiseMotion.spec()),
            exit = fadeOut(SiseMotion.spec()) + shrinkVertically(SiseMotion.spec()),
        ) {
            Column(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                entries.groupBy { it.group }.values.forEachIndexed { index, record ->
                    if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    record.forEach { entry ->
                        DataPair(entry.label, entry.value)
                    }
                }
            }
        }
    }
}
