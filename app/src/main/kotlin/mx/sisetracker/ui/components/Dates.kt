package mx.sisetracker.ui.components

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import mx.sisetracker.R
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.dates.DateType

/** A date within a week is highlighted everywhere. */
const val SOON_DAYS = 7

fun isSoon(fecha: LocalDate, today: LocalDate): Boolean = ChronoUnit.DAYS.between(today, fecha) in 0 until SOON_DAYS

@StringRes
fun DateType.labelRes(): Int = when (this) {
    DateType.CONSTITUCIONAL -> R.string.audiencia_constitucional
    DateType.INCIDENTAL -> R.string.audiencia_incidental
    DateType.AUDIENCIA -> R.string.audiencia_otra
    DateType.VENCIMIENTO -> R.string.date_vencimiento
    DateType.REUNION -> R.string.date_reunion
    DateType.OTRO -> R.string.date_otro
}

private val spanish = Locale.forLanguageTag("es-MX")
private val dayMonth = DateTimeFormatter.ofPattern("dd/MM")
private val fullDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** "9:05", "18:30": hours everywhere in the app. */
val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

/** "viernes 05/12/2025". */
fun longDate(fecha: LocalDate): String = fecha.dayOfWeek.getDisplayName(TextStyle.FULL, spanish) + " " + fecha.format(fullDate)

/**
 * When a date is, from [today]: "hoy", "mañana", the weekday within a week
 * ("lunes 26/10"), else the date; then its time, if known ("mañana a las
 * 10:23"). Also used by the reminder notifications.
 */
fun dateWhen(resources: Resources, date: CaseDate, today: LocalDate): String {
    val day = when (ChronoUnit.DAYS.between(today, date.fecha)) {
        0L -> resources.getString(R.string.audiencia_today)
        1L -> resources.getString(R.string.audiencia_tomorrow)
        in 2L..6L -> date.fecha.dayOfWeek.getDisplayName(TextStyle.FULL, spanish) + " " + date.fecha.format(dayMonth)
        else -> date.fecha.format(fullDate)
    }
    val hora = date.hora ?: return day
    return resources.getString(R.string.audiencia_at, day, hora.format(clock))
}

/** "Audiencia constitucional", or "Vencimiento · Contestar la demanda" for one of the user's. */
@Composable
fun dateTitle(date: CaseDate): String = listOfNotNull(stringResource(date.type.labelRes()), date.description).joinToString(" · ")

/** "Audiencia constitucional: mañana a las 10:23". */
@Composable
fun dateLine(date: CaseDate, today: LocalDate): String =
    stringResource(R.string.audiencia_line, dateTitle(date), dateWhen(LocalResources.current, date, today))

/** The hour, after "hoy" or "mañana" when it's that close: for a date shown beside its day. */
@Composable
private fun timeBesideDay(date: CaseDate, today: LocalDate): String {
    if (ChronoUnit.DAYS.between(today, date.fecha) in 0..1) {
        return dateWhen(LocalResources.current, date, today).replaceFirstChar { it.titlecase(Locale.ROOT) }
    }
    val hora = date.hora ?: return stringResource(if (date.own == null) R.string.agenda_no_time else R.string.date_without_time)
    return stringResource(R.string.agenda_time, hora.format(clock))
}

/** One date: its day, what it is and its hour, then [detail] and a smaller [note]. */
@Composable
fun DateCard(
    date: CaseDate,
    today: LocalDate,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    detail: String? = null,
    note: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val soon = isSoon(date.fecha, today)
    SiseCard(onClick = onClick, modifier = modifier) {
        Row(verticalAlignment = Alignment.Top) {
            DateColumn(date.fecha, color = if (soon) colors.primary else colors.onSurface)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(dateTitle(date), style = MaterialTheme.typography.titleSmall)
                Text(
                    timeBesideDay(date, today),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (soon) colors.primary else colors.onSurfaceVariant,
                )
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium)
                if (note != null) {
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = cardNameLines(),
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
