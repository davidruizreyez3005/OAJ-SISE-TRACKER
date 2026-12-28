package mx.sisetracker.ui.settings

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import mx.sisetracker.R
import mx.sisetracker.data.backup.BackupException
import mx.sisetracker.data.backup.CaseBackup
import mx.sisetracker.ui.components.MessageCard
import mx.sisetracker.ui.components.SiseSheet

/** "Respaldo", one step at a time. What's typed is never stored, not even with the screen's saved state. */
@Composable
internal fun BackupDialogs(
    step: BackupStep?,
    onNewPassword: (String) -> Unit,
    onSave: (OutgoingFile) -> Unit,
    onShare: (OutgoingFile) -> Unit,
    onPassword: (Uri, String) -> Unit,
    onDismiss: () -> Unit,
) {
    when (step) {
        null -> Unit
        BackupStep.NewPassword -> NewPasswordSheet(onNewPassword, onDismiss)
        BackupStep.Creating -> WorkingDialog(stringResource(R.string.backup_creating))
        is BackupStep.Created -> AlertDialog(
            onDismissRequest = onDismiss,
            icon = { Icon(Icons.Filled.Check, contentDescription = null) },
            title = { Text(stringResource(R.string.backup_created_title)) },
            text = { Text(stringResource(R.string.backup_created_body)) },
            confirmButton = { TextButton(onClick = { onShare(step.file) }) { Text(stringResource(R.string.settings_capture_share)) } },
            dismissButton = { TextButton(onClick = { onSave(step.file) }) { Text(stringResource(R.string.settings_capture_save)) } },
        )
        is BackupStep.Password -> when (step.failed) {
            null, BackupException.Reason.WRONG_PASSWORD -> RestoreSheet(step, onPassword, onDismiss)
            else -> UnusableDialog(step.failed, onDismiss)
        }
        BackupStep.Restoring -> WorkingDialog(stringResource(R.string.backup_restoring))
    }
}

@Composable
private fun NewPasswordSheet(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val tooShort = password.length < CaseBackup.MIN_PASSWORD_LENGTH
    val differs = repeated.isNotEmpty() && repeated != password
    PasswordSheet(
        title = stringResource(R.string.backup_create),
        body = stringResource(R.string.backup_create_body),
        action = stringResource(R.string.backup_create_action),
        enabled = !tooShort && repeated == password,
        onAction = { onConfirm(password) },
        onDismiss = onDismiss,
    ) {
        PasswordField(
            value = password,
            onValueChange = { password = it },
            label = stringResource(R.string.backup_password),
            visible = visible,
            support = stringResource(R.string.backup_password_help, CaseBackup.MIN_PASSWORD_LENGTH),
            imeAction = ImeAction.Next,
        )
        PasswordField(
            value = repeated,
            onValueChange = { repeated = it },
            label = stringResource(R.string.backup_password_repeat),
            visible = visible,
            support = if (differs) stringResource(R.string.backup_password_differs) else null,
            isError = differs,
        )
        ShowPassword(visible) { visible = it }
        MessageCard(stringResource(R.string.backup_password_warning))
    }
}

@Composable
private fun RestoreSheet(step: BackupStep.Password, onConfirm: (Uri, String) -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val wrong = step.failed == BackupException.Reason.WRONG_PASSWORD
    PasswordSheet(
        title = stringResource(R.string.backup_restore),
        body = stringResource(R.string.backup_restore_body),
        action = stringResource(R.string.backup_restore_action),
        enabled = password.isNotEmpty(),
        onAction = { onConfirm(step.uri, password) },
        onDismiss = onDismiss,
    ) {
        PasswordField(
            value = password,
            onValueChange = { password = it },
            label = stringResource(R.string.backup_password),
            visible = visible,
            support = if (wrong) stringResource(R.string.backup_wrong_password) else null,
            isError = wrong,
        )
        ShowPassword(visible) { visible = it }
    }
}

/** Not a matter of the password: the file itself can't be restored. */
@Composable
private fun UnusableDialog(reason: BackupException.Reason, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_restore)) },
        text = {
            Text(
                stringResource(
                    when (reason) {
                        BackupException.Reason.NOT_A_BACKUP -> R.string.backup_not_a_backup
                        BackupException.Reason.TOO_NEW -> R.string.backup_too_new
                        else -> R.string.backup_damaged
                    },
                ),
            )
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}

/** A sheet, like the app's other forms: it stays above the keyboard. */
@Composable
private fun PasswordSheet(
    title: String,
    body: String,
    action: String,
    enabled: Boolean,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    fields: @Composable ColumnScope.() -> Unit,
) {
    SiseSheet(onDismiss) { close ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            fields()
            FlowRow(modifier = Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) }
                Button(onClick = onAction, enabled = enabled) { Text(action) }
            }
        }
    }
}

@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    support: String? = null,
    isError: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = support?.let { { Text(it) } },
        isError = isError,
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = imeAction),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ShowPassword(visible: Boolean, onChange: (Boolean) -> Unit) {
    TextButton(onClick = { onChange(!visible) }) {
        Text(stringResource(if (visible) R.string.backup_password_hide else R.string.backup_password_show))
    }
}

/** Can't be dismissed: the work goes on until it ends. */
@Composable
private fun WorkingDialog(text: String) {
    AlertDialog(
        onDismissRequest = {},
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(text)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {},
    )
}
