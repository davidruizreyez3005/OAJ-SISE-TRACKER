package mx.sisetracker.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import mx.sisetracker.core.SearchText

/**
 * The app's bottom sheet, opened whole. [content] gets a `close` that slides
 * it down before [onDismiss], so picking something doesn't make it vanish.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SiseSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val close: () -> Unit = {
        scope.launch { sheet.hide() }.invokeOnCompletion { if (!sheet.isVisible) onDismiss() }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surface) {
        content(close)
    }
}

/** One choice of an [OptionSheet]. */
data class SheetOption(val key: String, val title: String, val description: String = "")

/** A list to pick one thing from, with a search box when [searchLabel] is given. */
@Composable
fun OptionSheet(
    title: String,
    options: List<SheetOption>,
    selected: String?,
    onSelect: (key: String) -> Unit,
    onDismiss: () -> Unit,
    searchLabel: String? = null,
) {
    SiseSheet(onDismiss) { close ->
        var query by rememberSaveable { mutableStateOf("") }
        val shown = remember(options, query) {
            if (query.isBlank()) options else options.filter { SearchText.matches("${it.title} ${it.description} ${it.key}", query) }
        }
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 20.dp))
        if (searchLabel != null) {
            SearchField(query, { query = it }, searchLabel, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))
        }
        LazyColumn(modifier = Modifier.padding(top = 8.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(shown, key = { it.key }) { option ->
                OptionRow(
                    option = option,
                    isSelected = option.key == selected,
                    onClick = {
                        onSelect(option.key)
                        close()
                    },
                )
            }
        }
    }
}

@Composable
private fun OptionRow(option: SheetOption, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { selected = isSelected }
            .heightIn(min = 52.dp)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(option.title, style = MaterialTheme.typography.bodyLarge, color = if (isSelected) colors.primary else colors.onSurface)
            if (option.description.isNotEmpty()) {
                Text(option.description, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        if (isSelected) {
            Icon(Icons.Filled.Check, contentDescription = null, tint = colors.primary, modifier = Modifier.padding(start = 12.dp))
        }
    }
}
