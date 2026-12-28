package mx.sisetracker.ui.cases

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import mx.sisetracker.R
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.db.OwnDateEntity
import mx.sisetracker.ui.components.DateCard
import mx.sisetracker.ui.components.EmptyState
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.monthYear
import mx.sisetracker.ui.dates.reminderText

/** The case's "Fechas" tab: what's coming, by month, then the user's past dates. Theirs open to edit. */
@Composable
internal fun CaseDatesTab(state: CaseUiState, onAdd: () -> Unit, onEdit: (OwnDateEntity) -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "add") {
            FilledTonalButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.date_add), modifier = Modifier.padding(start = 8.dp))
            }
        }
        if (state.dates.isEmpty() && state.pastDates.isEmpty()) {
            item(key = "empty") {
                EmptyState(
                    painterResource(R.drawable.ic_event),
                    stringResource(R.string.case_no_dates_title),
                    body = stringResource(R.string.case_no_dates_body),
                )
            }
        }
        state.dates.groupBy { it.fecha.withDayOfMonth(1) }.forEach { (month, dates) ->
            item(key = "month:$month", contentType = "month") { DatesHeading(monthYear(month)) }
            items(dates, key = { it.own?.id ?: "${it.type}:${it.fecha}" }, contentType = { "date" }) { date ->
                val own = date.own
                DateCard(
                    date = date,
                    today = state.today,
                    onClick = own?.let { { onEdit(it) } },
                    note = if (own == null) {
                        stringResource(R.string.date_from_portal)
                    } else {
                        // Archived cases don't remind of anything.
                        reminderText(own, state.now).takeIf { !state.archived } ?: stringResource(R.string.date_remind_none)
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }
        if (state.pastDates.isNotEmpty()) {
            item(key = "past", contentType = "month") { DatesHeading(stringResource(R.string.case_past_dates)) }
            items(state.pastDates, key = { it.id }, contentType = { "date" }) { own ->
                DateCard(
                    date = CaseDate(own),
                    today = state.today,
                    onClick = { onEdit(own) },
                    note = monthYear(own.fecha),
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun DatesHeading(text: String) = SectionLabel(text, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
