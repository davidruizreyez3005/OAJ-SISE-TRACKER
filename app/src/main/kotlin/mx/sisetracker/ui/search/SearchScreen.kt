package mx.sisetracker.ui.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.sisetracker.R
import mx.sisetracker.core.CasePage
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.core.FormOption
import mx.sisetracker.core.SintesisFormat
import mx.sisetracker.core.SiseDates
import mx.sisetracker.ui.components.BackButton
import mx.sisetracker.ui.components.FeatureCard
import mx.sisetracker.ui.components.MessageCard
import mx.sisetracker.ui.components.MessageTone
import mx.sisetracker.ui.components.OptionSheet
import mx.sisetracker.ui.components.ScreenTitle
import mx.sisetracker.ui.components.SheetOption
import mx.sisetracker.ui.components.SiseMotion
import mx.sisetracker.ui.components.SiseSheet
import mx.sisetracker.ui.components.SiseTopAppBar
import mx.sisetracker.ui.components.StatusBarSpace
import mx.sisetracker.ui.components.icon
import mx.sisetracker.ui.components.messageRes
import mx.sisetracker.ui.components.portalErrorText
import mx.sisetracker.ui.components.rememberCopyPortalLink
import mx.sisetracker.ui.components.rememberPasteCaseLink
import mx.sisetracker.ui.components.siseCardBorder
import mx.sisetracker.ui.components.siseCardColors
import mx.sisetracker.ui.theme.LocalBrandColors

/** The sheets the form opens to choose from. */
private enum class Picker { NONE, CIRCUITO, ORGANO, TIPO_ASUNTO, TIPO_PROCEDIMIENTO }

/**
 * The portal's search, natively: what to look in, as rows of one card, then
 * the expediente number, with "Buscar" always in reach above the keyboard.
 * The answer comes up in a sheet. [onBack] is null when this is the tab.
 */
@Composable
fun SearchScreen(
    onBack: (() -> Unit)?,
    onOpenPortal: (circuito: String) -> Unit,
    onCaseLinkFound: (CaseUrl) -> Unit,
    onOpenCase: (neun: String) -> Unit,
    viewModel: SearchViewModel = viewModel(factory = SearchViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.openCase) {
        state.openCase?.let { neun ->
            onOpenCase(neun)
            viewModel.onCaseOpened()
        }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val copyPortalLink = rememberCopyPortalLink()
    val pasteLink = rememberPasteCaseLink(snackbarHostState, onCaseLinkFound)
    val openPortal: () -> Unit = { viewModel.onOpenPortal()?.let(onOpenPortal) }
    var picker by rememberSaveable { mutableStateOf(Picker.NONE) }
    val focus = LocalFocusManager.current
    val search: () -> Unit = {
        // The keyboard makes room for the answer.
        focus.clearFocus()
        viewModel.onSearch()
    }
    val pasteButton: @Composable () -> Unit = {
        IconButton(onClick = pasteLink) {
            Icon(painterResource(R.drawable.ic_content_paste), contentDescription = stringResource(R.string.search_paste_link))
        }
    }

    Scaffold(
        topBar = {
            if (onBack == null) {
                StatusBarSpace()
            } else {
                SiseTopAppBar(
                    title = stringResource(R.string.search_title),
                    navigationIcon = { BackButton(onBack) },
                    actions = { pasteButton() },
                )
            }
        },
        bottomBar = { SearchBar(state, onSearch = search) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (onBack == null) {
                ScreenTitle(stringResource(R.string.search_title), subtitle = stringResource(R.string.search_subtitle)) { pasteButton() }
            }
            val recent = remember(state.knownOrganos, state.organo) { state.knownOrganos.filter { it.id != state.organo?.id } }
            if (recent.isNotEmpty()) {
                RecentOrganos(
                    organos = recent,
                    onSelect = { organo ->
                        // A sheet still waiting for the previous órgano's list mustn't open for this one.
                        picker = Picker.NONE
                        viewModel.onOrganoSelected(organo)
                    },
                )
            }
            FormCard(modifier = Modifier.padding(horizontal = 16.dp)) {
                PickerRow(
                    label = stringResource(R.string.search_circuito),
                    value = state.circuitoLabel.ifEmpty { stringResource(R.string.search_all_circuitos) },
                    icon = rememberVectorPainter(Icons.Filled.Place),
                    onClick = { picker = Picker.CIRCUITO },
                )
                RowDivider()
                OrganoRow(
                    state = state,
                    onClick = {
                        viewModel.onOrganosRequested()
                        picker = Picker.ORGANO
                    },
                )
                RowDivider()
                OptionRow(
                    label = stringResource(R.string.search_tipo_asunto),
                    icon = painterResource(R.drawable.ic_folder),
                    options = state.tiposAsunto,
                    selected = state.tipoAsunto,
                    enabled = state.canLoadTipos,
                    disabledHelp = stringResource(R.string.search_tipo_asunto_disabled),
                    emptyHelp = stringResource(R.string.search_tipo_asunto_empty),
                    busyHelp = if (state.checkingOrganoTipos) stringResource(R.string.search_tipos_checking) else null,
                    onClick = {
                        viewModel.onTiposAsuntoRequested()
                        picker = Picker.TIPO_ASUNTO
                    },
                )
                AnimatedVisibility(
                    visible = state.showsProcedimiento,
                    enter = fadeIn(SiseMotion.spec()) + expandVertically(SiseMotion.spec()),
                    exit = fadeOut(SiseMotion.spec()) + shrinkVertically(SiseMotion.spec()),
                ) {
                    Column {
                        RowDivider()
                        OptionRow(
                            label = stringResource(R.string.search_tipo_procedimiento),
                            icon = painterResource(R.drawable.ic_description),
                            options = state.tiposProcedimiento,
                            selected = state.tipoProcedimiento,
                            enabled = true,
                            disabledHelp = "",
                            emptyHelp = stringResource(R.string.search_tipo_procedimiento_empty),
                            onClick = {
                                viewModel.onTiposProcedimientoRequested()
                                picker = Picker.TIPO_PROCEDIMIENTO
                            },
                        )
                    }
                }
            }
            if (state.canLoadOrganoTipos) {
                TextButton(onClick = viewModel::onLoadOrganoTipos, modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(stringResource(R.string.search_tipos_del_organo))
                }
            }
            ExpedienteField(
                value = state.expediente,
                warning = state.expedienteWarning,
                onValueChange = viewModel::onExpedienteChange,
                onSearch = search,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            TextButton(
                onClick = openPortal,
                enabled = state.canOpenPortal,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.search_open_portal), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }

    when (picker) {
        Picker.NONE -> Unit
        Picker.CIRCUITO -> CircuitoSheet(state, viewModel, onDismiss = { picker = Picker.NONE })
        Picker.ORGANO -> OrganoPickerSheet(
            state = state,
            onQueryChange = viewModel::onOrganoQueryChange,
            onKind = viewModel::onKindFilterChange,
            onClase = viewModel::onClaseFilterChange,
            onMateria = viewModel::onMateriaFilterChange,
            onShowClosed = viewModel::onShowClosedChange,
            onSelect = viewModel::onOrganoSelected,
            onDismiss = { picker = Picker.NONE },
        )
        Picker.TIPO_ASUNTO -> FormOptionSheet(
            title = stringResource(R.string.search_tipo_asunto),
            options = state.tiposAsunto,
            selected = state.tipoAsunto,
            onSelect = viewModel::onTipoAsuntoSelected,
            onDismiss = { picker = Picker.NONE },
        )
        Picker.TIPO_PROCEDIMIENTO -> FormOptionSheet(
            title = stringResource(R.string.search_tipo_procedimiento),
            options = state.tiposProcedimiento,
            selected = state.tipoProcedimiento,
            onSelect = viewModel::onTipoProcedimientoSelected,
            onDismiss = { picker = Picker.NONE },
        )
    }

    val lookup = state.lookup
    if (lookup != LookupState.None && lookup != LookupState.Loading) {
        SiseSheet(onDismiss = viewModel::onResultDismissed) { close ->
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LookupResult(
                    lookup = lookup,
                    saving = state.saving,
                    onSave = viewModel::onSave,
                    onOpenSaved = viewModel::onOpenSaved,
                    onOpenPortal = {
                        close()
                        openPortal()
                    },
                    onCopyLink = copyPortalLink,
                    onRetry = search,
                    onClose = close,
                    offerPortalWhenNotFound = state.showsProcedimiento,
                )
            }
        }
    }
}

/** "Buscar", above the keyboard or the bottom bar. */
@Composable
private fun SearchBar(state: SearchUiState, onSearch: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Button(
            onClick = onSearch,
            enabled = state.canSearch,
            shape = MaterialTheme.shapes.medium,
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp),
        ) {
            if (state.lookup == LookupState.Loading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(stringResource(R.string.search_loading), modifier = Modifier.padding(start = 12.dp))
            } else {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.search_button), modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

@Composable
private fun FormCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = siseCardColors(),
        border = siseCardBorder(),
        content = content,
    )
}

@Composable
private fun RowDivider() = HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)

/**
 * One choice of the form: its label over what's chosen, and a line of help.
 * The chosen value wraps instead of being cut.
 */
@Composable
private fun PickerRow(
    label: String,
    value: String?,
    icon: Painter,
    onClick: () -> Unit,
    enabled: Boolean = true,
    busy: Boolean = false,
    help: String? = null,
    isError: Boolean = false,
    closed: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = if (value != null) colors.primary else colors.onSurfaceVariant)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (value == null) {
                Text(label, style = MaterialTheme.typography.bodyLarge, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
            } else {
                Text(label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodyLarge)
            }
            if (help != null) {
                Text(help, style = MaterialTheme.typography.bodySmall, color = if (isError) colors.error else colors.onSurfaceVariant)
            }
            if (closed) ClosedChip(Modifier.padding(top = 2.dp))
        }
        when {
            busy -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            enabled -> Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

/** The chosen órgano and what it is, or how many there are to choose from. */
@Composable
private fun OrganoRow(state: SearchUiState, onClick: () -> Unit) {
    val organo = state.organo
    val organos = state.organos
    PickerRow(
        label = stringResource(R.string.search_organo),
        value = organo?.displayName(),
        icon = organo?.kind?.icon() ?: painterResource(R.drawable.ic_account_balance),
        help = when {
            organo != null -> organo.description()
            organos == Loadable.Loading -> stringResource(R.string.search_organos_loading)
            organos is Loadable.Failed -> stringResource(organos.error.messageRes()) + " " + stringResource(R.string.search_organos_failed)
            state.listsAllCircuits -> pluralStringResource(R.plurals.search_organos_all, state.organoCount, state.organoCount)
            else -> pluralStringResource(R.plurals.search_organos_circuit, state.organoCount, state.organoCount)
        },
        isError = organos is Loadable.Failed && organo == null,
        closed = organo?.isClosed() == true,
        onClick = onClick,
    )
}

/** A choice whose options are ready before it's opened (bundled or cached). */
@Composable
private fun OptionRow(
    label: String,
    icon: Painter,
    options: Loadable<List<FormOption>>,
    selected: FormOption?,
    enabled: Boolean,
    disabledHelp: String,
    emptyHelp: String,
    onClick: () -> Unit,
    /** Shown, with a spinner, while a fresher list loads behind the current one. */
    busyHelp: String? = null,
) {
    PickerRow(
        label = label,
        value = selected?.label,
        icon = icon,
        enabled = enabled,
        busy = options == Loadable.Loading || busyHelp != null,
        help = when {
            !enabled -> disabledHelp
            options == Loadable.Loading -> stringResource(R.string.search_loading_options)
            busyHelp != null -> busyHelp
            options is Loadable.Failed -> stringResource(options.error.messageRes()) + " " + stringResource(R.string.search_tap_to_retry)
            options is Loadable.Loaded && options.value.isEmpty() -> emptyHelp
            else -> null
        },
        isError = options is Loadable.Failed,
        onClick = onClick,
    )
}

/** The options once they're there: the sheet waits for a list still loading. */
@Composable
private fun FormOptionSheet(
    title: String,
    options: Loadable<List<FormOption>>,
    selected: FormOption?,
    onSelect: (FormOption) -> Unit,
    onDismiss: () -> Unit,
) {
    val loaded = (options as? Loadable.Loaded)?.value.orEmpty()
    if (loaded.isEmpty()) return
    OptionSheet(
        title = title,
        options = loaded.map { SheetOption(it.value, it.label) },
        selected = selected?.value,
        onSelect = { key -> loaded.firstOrNull { it.value == key }?.let(onSelect) },
        onDismiss = onDismiss,
    )
}

/**
 * The OAJ's circuit list, bundled with the app, after "Todos los circuitos"
 * (no circuit: the órgano picker lists every circuit's órganos).
 */
@Composable
private fun CircuitoSheet(state: SearchUiState, viewModel: SearchViewModel, onDismiss: () -> Unit) {
    val all = SheetOption(ALL_CIRCUITOS, stringResource(R.string.search_all_circuitos))
    OptionSheet(
        title = stringResource(R.string.search_circuito),
        options = remember(state.circuitos, all) {
            listOf(all) + state.circuitos.map { SheetOption(it.num, it.ordinal, it.region) }
        },
        selected = state.circuito.ifEmpty { ALL_CIRCUITOS },
        searchLabel = stringResource(R.string.search_circuito_query),
        onSelect = { num ->
            if (num == ALL_CIRCUITOS) {
                viewModel.onCircuitoCleared()
            } else {
                state.circuitos.firstOrNull { it.num == num }?.let(viewModel::onCircuitoSelected)
            }
        },
        onDismiss = onDismiss,
    )
}

private const val ALL_CIRCUITOS = "todos"

@Composable
private fun RecentOrganos(organos: List<KnownOrgano>, onSelect: (KnownOrgano) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.search_recent_organos),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
            items(organos, key = { it.id }) { organo ->
                AssistChip(
                    onClick = { onSelect(organo) },
                    label = {
                        Text(organo.displayName(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    },
                    leadingIcon = {
                        Icon(
                            painterResource(R.drawable.ic_history),
                            contentDescription = null,
                            modifier = Modifier.size(AssistChipDefaults.IconSize),
                        )
                    },
                    modifier = Modifier
                        .widthIn(max = 280.dp)
                        .animateItem(),
                )
            }
        }
    }
}

/**
 * Numeric keyboard plus a "/" key: the expediente is usually `n/yyyy`, and
 * number keyboards rarely have a slash. Other shapes are allowed, with a hint.
 */
@Composable
private fun ExpedienteField(
    value: String,
    warning: Boolean,
    onValueChange: (String) -> Unit,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    LaunchedEffect(value) {
        if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    }
    OutlinedTextField(
        value = field,
        onValueChange = {
            field = it
            onValueChange(it.text)
        },
        label = { Text(stringResource(R.string.search_expediente)) },
        textStyle = MaterialTheme.typography.headlineSmall,
        supportingText = {
            Text(
                stringResource(if (warning) R.string.search_expediente_warning else R.string.search_expediente_help),
            )
        },
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Number,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Search,
        ),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        trailingIcon = {
            TextButton(
                onClick = {
                    val selection = field.selection
                    val text = field.text.replaceRange(selection.min, selection.max, "/")
                    field = TextFieldValue(text, TextRange(selection.min + 1))
                    onValueChange(text)
                },
            ) {
                Text("/", style = MaterialTheme.typography.titleLarge)
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

/** What the portal answered, in the sheet. */
@Composable
private fun LookupResult(
    lookup: LookupState,
    saving: Boolean,
    onSave: () -> Unit,
    onOpenSaved: () -> Unit,
    onOpenPortal: () -> Unit,
    onCopyLink: (url: String) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    offerPortalWhenNotFound: Boolean,
) {
    when (lookup) {
        LookupState.None, LookupState.Loading -> Unit
        is LookupState.Found -> CasePreview(
            page = lookup.page,
            alreadySaved = lookup.alreadySaved,
            saving = saving,
            onSave = onSave,
            onOpenSaved = onOpenSaved,
            onCopyLink = { onCopyLink(lookup.url.toUrl()) },
        )
        LookupState.NotFound -> MessageCard(text = stringResource(R.string.search_not_found)) {
            Row {
                TextButton(onClick = onClose) { Text(stringResource(R.string.search_check_data)) }
                // For procedimiento tipos the case URL's tipoprocedimiento is a guess: offer the portal too.
                if (offerPortalWhenNotFound) TextButton(onClick = onOpenPortal) { Text(stringResource(R.string.search_open_portal)) }
            }
        }
        is LookupState.Failed -> MessageCard(text = portalErrorText(lookup.error, lookup.location), tone = MessageTone.ERROR) {
            Row {
                TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                TextButton(onClick = onOpenPortal) { Text(stringResource(R.string.search_open_portal)) }
            }
        }
    }
}

/** The case found: what it is, its latest acuerdo, and what to do with it. */
@Composable
private fun CasePreview(
    page: CasePage,
    alreadySaved: Boolean,
    saving: Boolean,
    onSave: () -> Unit,
    onOpenSaved: () -> Unit,
    onCopyLink: () -> Unit,
) {
    val brand = LocalBrandColors.current
    val colors = MaterialTheme.colorScheme
    FeatureCard {
        Text(page.tipoAsuntoName, style = MaterialTheme.typography.labelLarge, color = brand.goldOnFeature)
        Text(
            stringResource(R.string.preview_expediente, page.expediente),
            style = MaterialTheme.typography.headlineSmall,
            color = brand.onFeature,
        )
        Text(page.organoName, style = MaterialTheme.typography.bodyMedium, color = brand.onFeatureVariant)
    }
    Column(modifier = Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            pluralStringResource(R.plurals.preview_acuerdos, page.acuerdos.size, page.acuerdos.size),
            style = MaterialTheme.typography.titleMedium,
        )
        val published = page.acuerdos.mapNotNull { it.fechaPublicacion }.maxOrNull()
        if (published != null) {
            Text(
                stringResource(R.string.preview_latest_acuerdo, SiseDates.formatSpan(published)),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        page.acuerdos.maxByOrNull { it.orden }?.let { latest ->
            Text(
                remember(latest.resumen) { SintesisFormat.preview(latest.resumen) },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (alreadySaved) {
            Text(stringResource(R.string.preview_already_saved), style = MaterialTheme.typography.bodyMedium, color = colors.primary)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(
            onClick = if (alreadySaved) onOpenSaved else onSave,
            enabled = !saving,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
        ) { Text(stringResource(if (alreadySaved) R.string.action_open else R.string.action_save)) }
        TextButton(onClick = onCopyLink, modifier = Modifier.fillMaxWidth()) {
            Icon(painterResource(R.drawable.ic_content_copy), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.preview_copy_link), modifier = Modifier.padding(start = 8.dp))
        }
    }
}
