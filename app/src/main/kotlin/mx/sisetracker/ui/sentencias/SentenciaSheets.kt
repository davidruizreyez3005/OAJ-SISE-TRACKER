package mx.sisetracker.ui.sentencias

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import mx.sisetracker.R
import mx.sisetracker.data.db.CaseSummary
import mx.sisetracker.data.db.SentenciaPassageEntity
import mx.sisetracker.ui.components.SiseSheet
import mx.sisetracker.ui.theme.ReadingStyle

private const val MAX_NOTE_LENGTH = 5000
private const val MAX_COMMENT_LENGTH = 1000
private const val MAX_TAG_LENGTH = 40

private val sentences = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = false)

/** A paragraph to copy with its citation, or to mark with a comment. Its text can be selected to copy only a part. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PassageSheet(
    paragraph: TextParagraph,
    passage: SentenciaPassageEntity?,
    paged: Boolean,
    onCopy: () -> Unit,
    onSave: (comment: String) -> Unit,
    onRemove: (SentenciaPassageEntity) -> Unit,
    onDismiss: () -> Unit,
) {
    var comment by rememberSaveable { mutableStateOf(passage?.comment.orEmpty()) }
    SiseSheet(onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.sentencia_passage_title) +
                    if (paged) " · " + stringResource(R.string.sentencia_page_short, paragraph.page) else "",
                style = MaterialTheme.typography.titleLarge,
            )
            SelectionContainer { Text(paragraph.text, style = ReadingStyle) }
            OutlinedButton(
                onClick = {
                    onCopy()
                    close()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(painterResource(R.drawable.ic_content_copy), contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.sentencia_copy_quote))
            }
            OutlinedTextField(
                value = comment,
                onValueChange = { comment = it.take(MAX_COMMENT_LENGTH) },
                label = { Text(stringResource(R.string.sentencia_comment)) },
                minLines = 2,
                maxLines = 6,
                keyboardOptions = sentences,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (passage != null) {
                    TextButton(
                        onClick = {
                            onRemove(passage)
                            close()
                        },
                    ) { Text(stringResource(R.string.sentencia_unmark)) }
                }
                Button(
                    onClick = {
                        onSave(comment)
                        close()
                    },
                ) { Text(stringResource(if (passage == null) R.string.sentencia_mark else R.string.action_save)) }
            }
        }
    }
}

@Composable
internal fun NoteSheet(note: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(note) }
    SiseSheet(onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.sentencia_note), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_NOTE_LENGTH) },
                label = { Text(stringResource(R.string.sentencia_note_field)) },
                minLines = 5,
                maxLines = 12,
                keyboardOptions = sentences,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) }
                Button(
                    onClick = {
                        onSave(text)
                        close()
                    },
                ) { Text(stringResource(R.string.action_save)) }
            }
        }
    }
}

/** A new tag, or one already used on another sentencia. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagSheet(used: List<String>, onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var tag by rememberSaveable { mutableStateOf("") }
    SiseSheet(onDismiss) { close ->
        val add: (String) -> Unit = {
            onAdd(it)
            close()
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.sentencia_add_tag), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = tag,
                onValueChange = { tag = it.take(MAX_TAG_LENGTH) },
                label = { Text(stringResource(R.string.sentencia_tag_field)) },
                supportingText = { Text(stringResource(R.string.sentencia_tag_help)) },
                singleLine = true,
                keyboardOptions = sentences.copy(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (tag.isNotBlank()) add(tag) }),
                modifier = Modifier.fillMaxWidth(),
            )
            if (used.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    used.forEach { AssistChip(onClick = { add(it) }, label = { Text(it) }) }
                }
            }
            Button(onClick = { add(tag) }, enabled = tag.isNotBlank(), modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.sentencia_tag_add))
            }
        }
    }
}

/** The saved cases it's for: changes apply at once. */
@Composable
internal fun CasesSheet(
    cases: List<CaseSummary>,
    linked: Set<String>,
    onChange: (neun: String, linked: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    SiseSheet(onDismiss) { close ->
        Row(modifier = Modifier.padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.sentencia_link_case), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = close) { Text(stringResource(R.string.sentencia_done)) }
        }
        LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
            items(cases, key = { it.case.neun }) { summary ->
                val isLinked = summary.case.neun in linked
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Checkbox) { onChange(summary.case.neun, !isLinked) }
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Checkbox(checked = isLinked, onCheckedChange = null)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            listOfNotNull(summary.case.expediente, summary.label?.ifEmpty { null }).joinToString(" · "),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Text(
                            summary.case.organoName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
