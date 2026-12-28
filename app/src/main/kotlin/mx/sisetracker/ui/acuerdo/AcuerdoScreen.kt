package mx.sisetracker.ui.acuerdo

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.format.DateTimeFormatter
import java.util.Locale
import mx.sisetracker.R
import mx.sisetracker.core.Resumen
import mx.sisetracker.core.SintesisFormat
import mx.sisetracker.core.SiseDates
import mx.sisetracker.data.db.AcuerdoEntity
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.ui.components.BackButton
import mx.sisetracker.ui.components.MessageCard
import mx.sisetracker.ui.components.MessageTone
import mx.sisetracker.ui.components.SiseMotion
import mx.sisetracker.ui.components.SiseTopAppBar
import mx.sisetracker.ui.components.portalErrorText
import mx.sisetracker.ui.theme.LocalBrandColors
import mx.sisetracker.ui.theme.ReadingStyle

/** One acuerdo as a page to read, with the ones before and after it in reach. */
@Composable
fun AcuerdoScreen(
    onBack: () -> Unit,
    viewModel: AcuerdoViewModel = viewModel(factory = AcuerdoViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val acuerdo = state.acuerdo

    Scaffold(
        topBar = {
            SiseTopAppBar(
                title = acuerdo?.let { stringResource(R.string.acuerdo_title, it.numero) }.orEmpty(),
                subtitle = listOf(state.expediente, state.organoName).filter { it.isNotEmpty() }.joinToString(" · "),
                navigationIcon = { BackButton(onBack) },
                actions = { if (acuerdo != null) TextSizeButton(state.readingSize, viewModel::setReadingSize) },
            )
        },
        bottomBar = { if (acuerdo != null && state.count > 1) StepBar(state, onShow = viewModel::show) },
    ) { padding ->
        if (acuerdo == null) return@Scaffold
        AnimatedContent(
            targetState = state,
            contentKey = { it.acuerdo?.orden },
            // The next acuerdo comes in from the right, the previous one from the left.
            transitionSpec = {
                val side = if ((targetState.acuerdo?.orden ?: 0) >= (initialState.acuerdo?.orden ?: 0)) 1 else -1
                (slideInHorizontally(SiseMotion.spec()) { side * it / 8 } + fadeIn(SiseMotion.spec())) togetherWith
                    (slideOutHorizontally(SiseMotion.spec()) { -side * it / 8 } + fadeOut(SiseMotion.spec())) using SizeTransform(clip = false)
            },
            label = "acuerdo",
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) { shown ->
            shown.acuerdo?.let { Page(shown, it, onRetry = viewModel::loadSintesis) }
        }
    }
}

private val longDate = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' uuuu", Locale.forLanguageTag("es-MX"))

/**
 * One selectable text in a scrolling column: smooth for 20,000+ characters
 * and selectable from start to end.
 */
@Composable
private fun Page(state: AcuerdoUiState, acuerdo: AcuerdoEntity, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp)
                // Lines stay readable on a tablet or in landscape.
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(acuerdo.tipoCuaderno, style = MaterialTheme.typography.labelLarge, color = colors.secondary)
                Text(acuerdo.fechaAuto.format(longDate), style = MaterialTheme.typography.headlineSmall)
                Text(
                    acuerdo.fechaPublicacion?.let { stringResource(R.string.acuerdo_publicado_el, SiseDates.formatSpan(it)) }
                        ?: stringResource(R.string.acuerdo_chip_sin_publicar),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )
                Box(
                    Modifier
                        .padding(top = 10.dp)
                        .size(width = 40.dp, height = 3.dp)
                        .background(LocalBrandColors.current.goldRule, CircleShape),
                )
            }

            if (acuerdo.fechaPublicacion == null && Resumen.isTruncated(acuerdo.resumen)) {
                MessageCard(stringResource(R.string.acuerdo_sintesis_pendiente))
            }
            AnimatedVisibility(visible = state.loadingSintesis, enter = fadeIn(), exit = fadeOut()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.acuerdo_loading), style = MaterialTheme.typography.bodySmall)
                }
            }
            state.sintesisError?.let { error ->
                MessageCard(
                    text = portalErrorText(error, state.sintesisErrorLocation) + "\n" + stringResource(R.string.acuerdo_resumen_only),
                    tone = MessageTone.ERROR,
                ) {
                    TextButton(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
            }

            Text(
                stringResource(if (state.isComplete) R.string.acuerdo_sintesis_heading else R.string.acuerdo_resumen_heading),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant,
            )
            val headingColor = colors.primary
            val text = remember(state.text, headingColor) { sintesisText(state.text, headingColor) }
            val scale = SettingsStore.READING_SCALES[state.readingSize]
            SelectionContainer {
                Text(
                    text,
                    style = ReadingStyle.copy(fontSize = ReadingStyle.fontSize * scale, lineHeight = ReadingStyle.lineHeight * scale),
                )
            }
        }
    }
}

/** "Tamaño del texto": smaller or larger, kept for every acuerdo. */
@Composable
private fun TextSizeButton(size: Int, onChange: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_format_size), contentDescription = stringResource(R.string.acuerdo_text_size))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Row(modifier = Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val smaller = stringResource(R.string.acuerdo_text_smaller)
                val larger = stringResource(R.string.acuerdo_text_larger)
                TextButton(
                    onClick = { onChange(size - 1) },
                    enabled = size > 0,
                    modifier = Modifier.semantics { contentDescription = smaller },
                ) { Text("A", style = MaterialTheme.typography.titleSmall) }
                Text(
                    stringResource(R.string.acuerdo_text_percent, (SettingsStore.READING_SCALES[size] * 100).toInt()),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = { onChange(size + 1) },
                    enabled = size < SettingsStore.READING_SCALES.lastIndex,
                    modifier = Modifier.semantics { contentDescription = larger },
                ) { Text("A", style = MaterialTheme.typography.headlineMedium) }
            }
        }
    }
}

/** "Anterior", which of the case's acuerdos this is, and "Siguiente". */
@Composable
private fun StepBar(state: AcuerdoUiState, onShow: (orden: Int) -> Unit) {
    Column(Modifier.background(MaterialTheme.colorScheme.background)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = { state.previous?.let(onShow) }, enabled = state.previous != null) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
                Text(stringResource(R.string.acuerdo_previous))
            }
            Text(
                stringResource(R.string.acuerdo_position, state.position, state.count),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { state.next?.let(onShow) }, enabled = state.next != null) {
                Text(stringResource(R.string.acuerdo_next))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
            }
        }
    }
}

/** The text as published, with short ALL-CAPS lines styled as headings. */
private fun sintesisText(text: String, headingColor: Color): AnnotatedString = buildAnnotatedString {
    text.lines().forEachIndexed { index, line ->
        if (index > 0) append('\n')
        if (SintesisFormat.isHeading(line)) {
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = headingColor)) { append(line) }
        } else {
            append(line)
        }
    }
}
