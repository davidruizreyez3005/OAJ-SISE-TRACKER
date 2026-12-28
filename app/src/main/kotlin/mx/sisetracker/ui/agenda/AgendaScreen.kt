package mx.sisetracker.ui.agenda

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import mx.sisetracker.R
import mx.sisetracker.ui.components.DateCard
import mx.sisetracker.ui.components.EmptyState
import mx.sisetracker.ui.components.OptionSheet
import mx.sisetracker.ui.components.ScreenTitle
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SheetOption
import mx.sisetracker.ui.components.StatusBarSpace
import mx.sisetracker.ui.components.monthYear
import mx.sisetracker.ui.dates.DateSheet

/** "Agenda": what's coming in every active case, by month. */
@Composable
fun AgendaScreen(onOpenCase: (neun: String) -> Unit, viewModel: AgendaViewModel = viewModel(factory = AgendaViewModel.Factory)) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var choosingCase by rememberSaveable { mutableStateOf(false) }
    var addingTo by rememberSaveable { mutableStateOf<String?>(null) }
    val onAdd: () -> Unit = { if (state.cases.size == 1) addingTo = state.cases.single().neun else choosingCase = true }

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
                ) {
                    if (state.cases.isNotEmpty()) {
                        IconButton(onClick = onAdd) {
                            Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.date_add))
                        }
                    }
                }
            }
            if (state.items.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        icon = painterResource(R.drawable.ic_event),
                        title = stringResource(R.string.agenda_empty_title),
                        body = stringResource(if (state.cases.isEmpty()) R.string.agenda_empty_no_cases else R.string.agenda_empty_body),
                    )
                }
                return@LazyColumn
            }
            state.items.groupBy { it.date.fecha.withDayOfMonth(1) }.forEach { (month, items) ->
                item(key = "month:$month", contentType = "month") {
                    SectionLabel(monthYear(month), modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp))
                }
                items(items, key = { "${it.neun}:${it.date.own?.id}:${it.date.type}:${it.date.fecha}" }, contentType = { "date" }) { item ->
                    DateCard(
                        date = item.date,
                        today = state.today,
                        onClick = { onOpenCase(item.neun) },
                        detail = listOfNotNull(item.expediente, item.label).joinToString(" · "),
                        note = item.organoName,
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .animateItem(),
                    )
                }
            }
            if (state.items.any { it.date.own == null }) {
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

    if (choosingCase) {
        OptionSheet(
            title = stringResource(R.string.date_choose_case),
            options = state.cases.map { SheetOption(it.neun, listOfNotNull(it.expediente, it.label).joinToString(" · "), it.organoName) },
            selected = null,
            onSelect = { addingTo = it },
            onDismiss = { choosingCase = false },
            searchLabel = stringResource(R.string.home_filter),
        )
    }
    // The list slides away before the date's own sheet opens.
    val case = state.cases.firstOrNull { it.neun == addingTo }.takeIf { !choosingCase }
    if (case != null) {
        DateSheet(
            date = null,
            subtitle = listOfNotNull(case.expediente, case.label).joinToString(" · "),
            onSave = { viewModel.saveDate(case.neun, it) },
            onDismiss = { addingTo = null },
            now = state.now,
        )
    }
}
