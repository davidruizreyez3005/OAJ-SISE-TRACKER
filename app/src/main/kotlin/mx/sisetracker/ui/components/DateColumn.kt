package mx.sisetracker.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val spanish = Locale.forLanguageTag("es-MX")
private val monthYearFormat = DateTimeFormatter.ofPattern("LLLL uuuu", spanish)

/** "Agosto 2026": the header over a month's acuerdos or hearings. */
fun monthYear(date: LocalDate): String = date.format(monthYearFormat).replaceFirstChar { it.titlecase(spanish) }

/** A row's date, like a calendar's: the weekday over a large day number. The month is in the header above. */
@Composable
fun DateColumn(date: LocalDate, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurface) {
    Column(modifier = modifier.widthIn(min = 44.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            date.dayOfWeek.getDisplayName(TextStyle.SHORT, spanish).trimEnd('.'),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.headlineSmall, color = color)
    }
}
