package mx.sisetracker.ui.agenda

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import mx.sisetracker.R
import mx.sisetracker.core.Audiencia
import mx.sisetracker.ui.components.DateColumn
import mx.sisetracker.ui.components.EmptyState
import mx.sisetracker.ui.components.ScreenTitle
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SiseCard
import mx.sisetracker.ui.components.StatusBarSpace
import mx.sisetracker.ui.components.cardNameLines
import mx.sisetracker.ui.components.hearingWhen
import mx.sisetracker.ui.components.labelRes
import mx.sisetracker.ui.components.monthYear

/** "Audiencias": what's coming in every saved case, by month. */
@Composable
fun AgendaScreen(onOpenCase: (neun: String) -> Unit, viewModel: AgendaViewModel = viewModel(factory = AgendaViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(topBar = { StatusBarSpace() }) { padding ->
        if (!state.loaded) return@Scaffold
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "title") {
                ScreenTitle(
                    stringResource(R.string.tab_agenda),
                    subtitle = stringResource(if (state.reminders) R.string.agenda_reminders_on else R.string.agenda_reminders_off),
                )
            }
            if (state.items.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = painterResource(R.drawable.ic_event),
                        title = stringResource(R.string.agenda_empty_title),
                        body = stringResource(if (state.savedCount == 0) R.string.agenda_empty_no_cases else R.string.agenda_empty_body),
                    )
                }
                return@LazyColumn
            }
            state.items.groupBy { it.audiencia.fecha.withDayOfMonth(1) }.forEach { (month, items) ->
                item(key = "month:$month", contentType = "month") {
                    SectionLabel(monthYear(month), modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp))
                }
                items(items, key = { "${it.neun}:${it.audiencia.tipo}:${it.audiencia.fecha}" }, contentType = { "hearing" }) { item ->
                    HearingRow(
                        item = item,
                        today = state.today,
                        onClick = { onOpenCase(item.neun) },
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .animateItem(),
                    )
                }
            }
            item(key = "source") {
                Text(
                    stringResource(R.string.agenda_source),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun HearingRow(item: AgendaItem, today: LocalDate, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val soon = ChronoUnit.DAYS.between(today, item.audiencia.fecha) < 7
    SiseCard(onClick = onClick, modifier = modifier) {
        Row(verticalAlignment = Alignment.Top) {
            DateColumn(item.audiencia.fecha, color = if (soon) colors.primary else colors.onSurface)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(stringResource(item.audiencia.tipo.labelRes()), style = MaterialTheme.typography.titleSmall)
                Text(
                    hearingTime(item.audiencia, today),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (soon) colors.primary else colors.onSurfaceVariant,
                )
                Text(
                    listOfNotNull(item.expediente, item.label).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    item.organoName,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = cardNameLines(),
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The hour, after "hoy" or "mañana" when it's that close: the date itself is beside it. */
@Composable
private fun hearingTime(audiencia: Audiencia, today: LocalDate): String {
    val close = ChronoUnit.DAYS.between(today, audiencia.fecha) <= 1
    if (close) return hearingWhen(LocalResources.current, audiencia, today).replaceFirstChar { it.titlecase(Locale.ROOT) }
    val hora = audiencia.hora ?: return stringResource(R.string.agenda_no_time)
    return stringResource(R.string.agenda_time, hora.format(clock))
}

private val clock = DateTimeFormatter.ofPattern("H:mm")
