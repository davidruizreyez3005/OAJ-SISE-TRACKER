package mx.sisetracker.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import mx.sisetracker.R
import mx.sisetracker.data.settings.SettingsStore

/** "Tamaño del texto": smaller or larger, kept for every acuerdo and sentencia. */
@Composable
fun TextSizeButton(size: Int, onChange: (Int) -> Unit) {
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
