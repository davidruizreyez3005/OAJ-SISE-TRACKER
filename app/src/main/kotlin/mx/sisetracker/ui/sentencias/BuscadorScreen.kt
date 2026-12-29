package mx.sisetracker.ui.sentencias

import android.content.ActivityNotFoundException
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.sisetracker.R
import mx.sisetracker.core.SiseDates
import mx.sisetracker.data.download.ExportedFileSaver
import mx.sisetracker.data.download.SavedFiles
import mx.sisetracker.data.download.openIntent
import mx.sisetracker.data.sentencias.Buscador
import mx.sisetracker.data.sentencias.FoundSentencia
import mx.sisetracker.data.sentencias.SentenciaSource
import mx.sisetracker.ui.components.BackButton
import mx.sisetracker.ui.components.MessageCard
import mx.sisetracker.ui.components.MessageTone
import mx.sisetracker.ui.components.SiseSheet
import mx.sisetracker.ui.components.SiseTopAppBar
import mx.sisetracker.ui.components.messageRes
import mx.sisetracker.ui.components.openInBrowser
import mx.sisetracker.ui.theme.LocalBrandColors

/** The portal's own "Buscador de Sentencias", which offers to save each sentencia the user opens. */
@Composable
fun BuscadorScreen(
    onBack: () -> Unit,
    onOpenSaved: (id: Long) -> Unit,
    /** Opens the page of this case, with its data, sentencias and official file, instead of the search. */
    caseNeun: String? = null,
    viewModel: BuscadorViewModel = viewModel(factory = BuscadorViewModel.Factory),
) {
    val found by viewModel.found.collectAsStateWithLifecycle()
    val export by viewModel.export.collectAsStateWithLifecycle()
    val caseName by viewModel.caseName.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val toolbarColor = LocalBrandColors.current.feature.toArgb()
    var webView by remember { mutableStateOf<BuscadorWebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    val canSave = remember { BuscadorWebView.canListen() }
    val openLink by rememberUpdatedState<(String) -> Unit> { context.openInBrowser(it, toolbarColor) }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    Scaffold(
        topBar = {
            SiseTopAppBar(
                title = stringResource(if (caseNeun == null) R.string.buscador_title else R.string.buscador_case_title),
                subtitle = when {
                    caseNeun != null -> caseName
                    else -> caseName?.let { stringResource(R.string.buscador_for_case, it) } ?: stringResource(R.string.buscador_subtitle)
                },
                navigationIcon = { BackButton(onBack) },
                actions = {
                    IconButton(onClick = { webView?.reload() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.portal_reload))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            if (!canSave) {
                MessageCard(stringResource(R.string.buscador_old_webview), modifier = Modifier.padding(16.dp), tone = MessageTone.ERROR)
            }
            if (caseNeun != null && canSave && export == null) {
                Text(
                    stringResource(R.string.buscador_case_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            Box(modifier = Modifier.weight(1f)) {
                AndroidView(
                    factory = { viewContext ->
                        BuscadorWebView(
                            viewContext,
                            onMessage = viewModel::onPageMessage,
                            onOutsideLink = { openLink(it) },
                            onLoading = { loading = it },
                            onCanGoBack = { canGoBack = it },
                        ).apply {
                            open(caseNeun?.let(Buscador::caseUrl) ?: Buscador.URL)
                            webView = this
                        }
                    },
                    onRelease = BuscadorWebView::destroy,
                    modifier = Modifier.fillMaxSize(),
                )
                if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }

    export?.let { state ->
        ExportSheet(
            state = state,
            onSave = viewModel::onSaveFile,
            onOpen = { files ->
                try {
                    context.startActivity(files.openIntent(context, ExportedFileSaver.XLSX_MIME_TYPE))
                } catch (e: ActivityNotFoundException) {
                    Toast.makeText(context, R.string.export_no_viewer, Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = viewModel::onDismissFile,
        )
    }

    found?.let { state ->
        FoundSheet(
            state = state,
            caseName = caseName,
            onSave = viewModel::onSave,
            onOpenSaved = {
                viewModel.onDismiss()
                onOpenSaved(it)
            },
            onOpenInBrowser = { openLink(it) },
            onDismiss = viewModel::onDismiss,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FoundSheet(
    state: FoundState,
    caseName: String?,
    onSave: () -> Unit,
    onOpenSaved: (id: Long) -> Unit,
    onOpenInBrowser: (url: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val savedId = state.savedId
    SiseSheet(onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(
                    when {
                        savedId == null -> R.string.buscador_found
                        state.already -> R.string.buscador_already
                        else -> R.string.buscador_saved
                    },
                ),
                style = MaterialTheme.typography.labelLarge,
                color = colors.secondary,
            )
            FoundDescription(state.found)
            if (caseName != null) {
                Text(
                    stringResource(if (savedId == null) R.string.buscador_will_link else R.string.buscador_linked, caseName),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (state.saving) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.buscador_saving), style = MaterialTheme.typography.bodySmall)
            }
            state.error?.let { error ->
                val message = when (error) {
                    is SaveError.Portal -> error.error.messageRes()
                    SaveError.NoDocument -> R.string.buscador_no_document
                }
                MessageCard(stringResource(message), tone = MessageTone.ERROR)
            }
            FlowRow(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (savedId == null) {
                    (state.found.document as? SentenciaSource.Link)?.let { link ->
                        TextButton(onClick = { onOpenInBrowser(link.url) }) { Text(stringResource(R.string.buscador_only_view)) }
                    }
                    Button(onClick = onSave, enabled = !state.saving) {
                        Text(stringResource(if (state.error == null) R.string.action_save else R.string.action_retry))
                    }
                } else {
                    TextButton(onClick = close) { Text(stringResource(R.string.buscador_keep_searching)) }
                    Button(onClick = { onOpenSaved(savedId) }) { Text(stringResource(R.string.buscador_open)) }
                }
            }
        }
    }
}

@Composable
private fun FoundDescription(found: FoundSentencia) {
    val colors = MaterialTheme.colorScheme
    Text(
        listOfNotNull(found.tipoAsunto.ifEmpty { null }, found.expediente).joinToString(" "),
        style = MaterialTheme.typography.headlineSmall,
    )
    Text(found.organoName, style = MaterialTheme.typography.bodyMedium)
    found.fecha?.let {
        Text(
            stringResource(R.string.sentencia_date, SiseDates.formatSpan(it)),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
    val about = found.tema.ifEmpty { found.sintesis }
    if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
}

/** The Excel file the page just made: hard rule 6 asks to say where it goes before it leaves the app. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExportSheet(state: ExportState, onSave: () -> Unit, onOpen: (SavedFiles) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SiseSheet(onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (state.file.neun == null) {
                    stringResource(R.string.export_results_title)
                } else {
                    stringResource(R.string.export_case_title, state.file.expediente ?: state.file.neun)
                },
                style = MaterialTheme.typography.headlineSmall,
            )
            if (state.file.neun != null) Text(stringResource(R.string.export_case_body), style = MaterialTheme.typography.bodyMedium)
            val (filled, unlisted) = state.result
            if (unlisted > 0) {
                MessageCard(pluralStringResource(R.plurals.export_unlisted, unlisted, unlisted), icon = painterResource(R.drawable.ic_find_in_page))
            }
            if (filled > 0) {
                MessageCard(pluralStringResource(R.plurals.export_filled, filled, filled), icon = painterResource(R.drawable.ic_description))
            }
            val saved = state.saved
            if (saved == null) {
                Text(stringResource(R.string.export_privacy), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            } else {
                Text(
                    saved.folder?.let { stringResource(R.string.export_saved, it) } ?: stringResource(R.string.export_ready),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (state.failed) MessageCard(stringResource(R.string.export_failed), tone = MessageTone.ERROR)
            FlowRow(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = close) { Text(stringResource(R.string.action_close)) }
                if (saved == null) {
                    Button(onClick = onSave, enabled = !state.saving) { Text(stringResource(R.string.export_save)) }
                } else {
                    Button(onClick = { onOpen(saved) }) {
                        Text(stringResource(if (saved.folder != null) R.string.action_open else R.string.download_share))
                    }
                }
            }
        }
    }
}
