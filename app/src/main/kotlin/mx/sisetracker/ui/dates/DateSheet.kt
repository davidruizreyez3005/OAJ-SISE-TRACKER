package mx.sisetracker.ui.dates

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import mx.sisetracker.R
import mx.sisetracker.data.dates.DateDraft
import mx.sisetracker.data.dates.DateType
import mx.sisetracker.data.dates.ReminderTime
import mx.sisetracker.data.db.OwnDateEntity
import mx.sisetracker.ui.components.DateDialog
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SiseSheet
import mx.sisetracker.ui.components.TimeDialog
import mx.sisetracker.ui.components.clock
import mx.sisetracker.ui.components.labelRes
import mx.sisetracker.ui.components.longDate
import mx.sisetracker.ui.components.rememberNotificationPermission

/** The reminders offered, in days before; null for none. */
private val reminders = listOf(null, 0, 1, 3, 7)

@StringRes
private fun reminderRes(days: Int?): Int = when (days) {
    null -> R.string.date_remind_none
    0 -> R.string.date_remind_same_day
    1 -> R.string.date_remind_1
    3 -> R.string.date_remind_3
    else -> R.string.date_remind_7
}

/** "Aviso: viernes 05/12/2025 a las 9:00", for a date with a reminder still to come. */
@Composable
fun reminderText(date: OwnDateEntity, now: LocalDateTime): String? {
    val at = ReminderTime.of(date.fecha, date.hora, date.remindDaysBefore ?: return null)
    return if (at > now) stringResource(R.string.date_reminder, longDate(at.toLocalDate()), at.toLocalTime().format(clock)) else null
}

/**
 * Adds a date to a case, or edits [date]: what it is, when, and when to be
 * reminded. [subtitle] names the case when it isn't on screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DateSheet(
    date: OwnDateEntity?,
    onSave: (DateDraft) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
    onDelete: (() -> Unit)? = null,
    now: LocalDateTime = LocalDateTime.now(),
) {
    var type by rememberSaveable { mutableStateOf(date?.type ?: DateType.VENCIMIENTO) }
    var description by rememberSaveable { mutableStateOf(date?.description.orEmpty()) }
    var fecha by rememberSaveable { mutableStateOf(date?.fecha) }
    var hora by rememberSaveable { mutableStateOf(date?.hora) }
    var remind by rememberSaveable { mutableStateOf(if (date != null) date.remindDaysBefore else 1) }
    var pickingDate by rememberSaveable { mutableStateOf(false) }
    var pickingTime by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    SiseSheet(onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text(
                    stringResource(if (date == null) R.string.date_add else R.string.date_edit),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateType.OWN.forEach { option ->
                    FilterChip(selected = type == option, onClick = { type = option }, label = { Text(stringResource(option.labelRes())) })
                }
            }
            OutlinedTextField(
                value = description,
                onValueChange = { description = it.take(MAX_DESCRIPTION_LENGTH) },
                label = { Text(stringResource(R.string.date_description)) },
                supportingText = { Text(stringResource(R.string.date_description_help)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false),
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickingDate = true }) {
                    Icon(painterResource(R.drawable.ic_event), contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(fecha?.let(::longDate) ?: stringResource(R.string.date_pick_day), modifier = Modifier.padding(start = 8.dp))
                }
                OutlinedButton(onClick = { pickingTime = true }) {
                    Icon(painterResource(R.drawable.ic_schedule), contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        hora?.let { stringResource(R.string.agenda_time, it.format(clock)) } ?: stringResource(R.string.date_pick_time),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                if (hora != null) TextButton(onClick = { hora = null }) { Text(stringResource(R.string.date_no_time)) }
            }
            if (type == DateType.VENCIMIENTO) {
                Text(stringResource(R.string.date_deadline_help), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            SectionLabel(stringResource(R.string.date_remind))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                reminders.forEach { days ->
                    FilterChip(selected = remind == days, onClick = { remind = days }, label = { Text(stringResource(reminderRes(days))) })
                }
            }
            ReminderHelp(fecha, hora, remind, now)
            Text(stringResource(R.string.date_private), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            FlowRow(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onDelete != null) {
                    TextButton(
                        onClick = {
                            onDelete()
                            close()
                        },
                    ) { Text(stringResource(R.string.action_delete), color = colors.error) }
                }
                TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    onClick = {
                        fecha?.let { onSave(DateDraft(type, it, hora, description, remind)) }
                        close()
                    },
                    enabled = fecha != null,
                ) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
    if (pickingDate) {
        DateDialog(
            initial = fecha ?: now.toLocalDate(),
            onPicked = {
                fecha = it
                pickingDate = false
            },
            onDismiss = { pickingDate = false },
        )
    }
    if (pickingTime) {
        TimeDialog(
            initial = hora ?: LocalTime.of(10, 0),
            onPicked = {
                hora = it
                pickingTime = false
            },
            onDismiss = { pickingTime = false },
        )
    }
}

/** When the reminder comes, or why it won't: its time has passed, or notifications are off. */
@Composable
private fun ReminderHelp(fecha: LocalDate?, hora: LocalTime?, remind: Int?, now: LocalDateTime) {
    if (fecha == null || remind == null) return
    val at = ReminderTime.of(fecha, hora, remind)
    val permission = rememberNotificationPermission()
    val colors = MaterialTheme.colorScheme
    when {
        at <= now -> Text(
            stringResource(R.string.date_reminder_past),
            style = MaterialTheme.typography.bodySmall,
            color = colors.error,
        )
        !permission.granted -> Column {
            Text(stringResource(R.string.date_reminder_blocked), style = MaterialTheme.typography.bodySmall, color = colors.error)
            TextButton(onClick = permission.request) { Text(stringResource(R.string.notifications_allow)) }
        }
        else -> Text(
            stringResource(R.string.date_reminder, longDate(at.toLocalDate()), at.toLocalTime().format(clock)),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

private const val MAX_DESCRIPTION_LENGTH = 80
