package mx.sisetracker.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import mx.sisetracker.BuildConfig
import mx.sisetracker.R
import mx.sisetracker.core.Circuitos
import mx.sisetracker.data.backup.CaseBackup
import mx.sisetracker.data.backup.RestoreResult
import mx.sisetracker.data.capture.DownloadsSaver
import mx.sisetracker.data.check.CheckSchedule
import mx.sisetracker.data.check.failedList
import mx.sisetracker.data.net.PortalError
import mx.sisetracker.data.settings.CheckReport
import mx.sisetracker.data.settings.CrawlStatus
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.data.settings.ThemeMode
import mx.sisetracker.data.transfer.CaseListTransfer
import mx.sisetracker.ui.components.AppLogo
import mx.sisetracker.ui.components.ScreenTitle
import mx.sisetracker.ui.components.SectionLabel
import mx.sisetracker.ui.components.SiseMotion
import mx.sisetracker.ui.components.StatusBarSpace
import mx.sisetracker.ui.components.TimeDialog
import mx.sisetracker.ui.components.clock
import mx.sisetracker.ui.components.messageRes
import mx.sisetracker.ui.components.rememberNotificationPermission
import mx.sisetracker.ui.components.siseCardBorder
import mx.sisetracker.ui.components.siseCardColors
import mx.sisetracker.ui.lock.LocalDeviceUnlock

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onImportFile: (Uri) -> Unit = {},
    viewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val clearedMessage = stringResource(R.string.settings_catalogs_cleared)
    LaunchedEffect(state.catalogsCleared) {
        if (state.catalogsCleared) {
            snackbar.showSnackbar(clearedMessage)
            viewModel.onCatalogsMessageShown()
        }
    }
    val permission = rememberNotificationPermission()
    val context = LocalContext.current
    val shareFile by viewModel.shareFile.collectAsStateWithLifecycle()
    val shareTitle = stringResource(R.string.settings_capture_share)
    LaunchedEffect(shareFile) {
        val outgoing = shareFile ?: return@LaunchedEffect
        viewModel.onShareHandled()
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", outgoing.file)
        val send = Intent(Intent.ACTION_SEND)
            .setType(outgoing.mimeType)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, shareTitle))
    }
    val message by viewModel.message.collectAsStateWithLifecycle()
    val savedText = message?.let {
        when (it) {
            is SettingsMessage.Saved -> stringResource(R.string.settings_capture_saved, it.fileName)
            SettingsMessage.SaveFailed -> stringResource(R.string.settings_capture_save_failed)
            SettingsMessage.TimesTooClose -> stringResource(R.string.settings_times_too_close)
            SettingsMessage.NothingToExport -> stringResource(R.string.settings_export_empty)
            SettingsMessage.BackupFailed -> stringResource(R.string.backup_failed)
            is SettingsMessage.Restored -> restoredText(it.result)
        }
    }
    // Shown in the screen's scope: clearing the message changes this effect's
    // key, which would cancel a snackbar shown from the effect itself.
    val scope = rememberCoroutineScope()
    LaunchedEffect(message) {
        val text = savedText ?: return@LaunchedEffect
        viewModel.onMessageShown()
        scope.launch { snackbar.showSnackbar(text) }
    }
    // Before Android 10 there's no permission-free way into Downloads: let the user pick the file.
    val createZip = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(DownloadsSaver.MIME_TYPE),
        viewModel::onSaveLocationPicked,
    )
    val createText = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(CaseListTransfer.MIME_TYPE),
        viewModel::onSaveLocationPicked,
    )
    val createBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(CaseBackup.MIME_TYPE),
        viewModel::onSaveLocationPicked,
    )
    val pickSaveLocation by viewModel.pickSaveLocation.collectAsStateWithLifecycle()
    LaunchedEffect(pickSaveLocation) {
        val outgoing = pickSaveLocation ?: return@LaunchedEffect
        viewModel.onPickSaveLocationHandled()
        val picker = when (outgoing.mimeType) {
            CaseListTransfer.MIME_TYPE -> createText
            CaseBackup.MIME_TYPE -> createBackup
            else -> createZip
        }
        picker.launch(outgoing.file.name)
    }
    val openList = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImportFile) }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(viewModel::onRestoreFile) }
    val backupStep by viewModel.backupStep.collectAsStateWithLifecycle()
    BackupDialogs(
        step = backupStep,
        onNewPassword = viewModel::onBackupPassword,
        onSave = viewModel::onSaveBackup,
        onShare = viewModel::onShareBackup,
        onPassword = viewModel::onRestorePassword,
        onDismiss = viewModel::onBackupDismissed,
    )
    val deviceUnlock = LocalDeviceUnlock.current
    var lockUnavailable by remember { mutableStateOf(false) }
    val onLockToggle: (Boolean) -> Unit = { enable ->
        when {
            !enable -> viewModel.onAppLockChange(false)
            deviceUnlock?.available == true -> deviceUnlock.authenticate { unlocked -> if (unlocked) viewModel.onAppLockChange(true) }
            else -> lockUnavailable = true
        }
    }
    var advanced by rememberSaveable { mutableStateOf(false) }
    var confirmCrawl by remember { mutableStateOf(false) }
    if (confirmCrawl) {
        AlertDialog(
            onDismissRequest = { confirmCrawl = false },
            title = { Text(stringResource(R.string.settings_crawl_confirm_title)) },
            text = { Text(stringResource(R.string.settings_crawl_confirm_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmCrawl = false
                        viewModel.onCrawlChange(true)
                    },
                ) { Text(stringResource(R.string.settings_crawl_start)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCrawl = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
    val onCrawlToggle: (Boolean) -> Unit = { enable -> if (enable) confirmCrawl = true else viewModel.onCrawlChange(false) }
    LifecycleResumeEffect(Unit) {
        viewModel.refreshCaptureCount()
        onPauseOrDispose {}
    }

    Scaffold(
        topBar = { StatusBarSpace() },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (!state.loaded) return@Scaffold
        val transparent = ListItemDefaults.colors(containerColor = Color.Transparent)
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            ScreenTitle(stringResource(R.string.settings_title))
            SettingsSection(stringResource(R.string.settings_section_avisos)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_daily_check)) },
                    supportingContent = { Text(stringResource(R.string.settings_daily_check_help)) },
                    trailingContent = { Switch(checked = state.dailyCheck, onCheckedChange = viewModel::onDailyCheckChange) },
                    colors = transparent,
                    modifier = Modifier.clickable { viewModel.onDailyCheckChange(!state.dailyCheck) },
                )
                AnimatedVisibility(
                    visible = state.dailyCheck,
                    enter = fadeIn(SiseMotion.spec()) + expandVertically(SiseMotion.spec()),
                    exit = fadeOut(SiseMotion.spec()) + shrinkVertically(SiseMotion.spec()),
                ) {
                    Column {
                        ScheduleOptions(state.schedule, viewModel::onScheduleChange, modifier = Modifier.padding(horizontal = 16.dp))
                        CheckStatus(
                            report = state.lastCheck,
                            next = state.nextCheck,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
                        )
                        if (!permission.granted) {
                            ListItem(
                                headlineContent = { Text(stringResource(R.string.notifications_off)) },
                                supportingContent = { Text(stringResource(R.string.notifications_off_help)) },
                                trailingContent = {
                                    TextButton(onClick = permission.request) { Text(stringResource(R.string.notifications_allow)) }
                                },
                                colors = transparent,
                            )
                        }
                    }
                }
                RowDivider()
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_hearing_reminders)) },
                    supportingContent = { Text(stringResource(R.string.settings_hearing_reminders_help)) },
                    trailingContent = {
                        Switch(checked = state.hearingReminders, onCheckedChange = viewModel::onHearingRemindersChange)
                    },
                    colors = transparent,
                    modifier = Modifier.clickable { viewModel.onHearingRemindersChange(!state.hearingReminders) },
                )
            }

            SettingsSection(stringResource(R.string.settings_section_respaldo)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.backup_create)) },
                    supportingContent = {
                        Column {
                            Text(stringResource(R.string.backup_create_help))
                            Text(
                                state.lastBackupAt?.let { stringResource(R.string.backup_last, formatTime(it)) }
                                    ?: stringResource(R.string.backup_never),
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    },
                    leadingContent = { Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    colors = transparent,
                    modifier = Modifier.clickable(onClick = viewModel::onCreateBackup),
                )
                RowDivider()
                ListItem(
                    headlineContent = { Text(stringResource(R.string.backup_restore)) },
                    supportingContent = { Text(stringResource(R.string.backup_restore_help)) },
                    leadingContent = {
                        Icon(painterResource(R.drawable.ic_history), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    colors = transparent,
                    // Android doesn't know the file's type, so every file is offered.
                    modifier = Modifier.clickable { openBackup.launch(arrayOf("*/*")) },
                )
            }

            SettingsSection(stringResource(R.string.settings_section_expedientes)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_export)) },
                    supportingContent = {
                        Column {
                            Text(stringResource(R.string.settings_export_help))
                            FlowRow {
                                TextButton(onClick = viewModel::onSaveList) { Text(stringResource(R.string.settings_capture_save)) }
                                TextButton(onClick = viewModel::onShareList) { Text(stringResource(R.string.settings_capture_share)) }
                            }
                        }
                    },
                    leadingContent = {
                        Icon(painterResource(R.drawable.ic_upload), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    colors = transparent,
                )
                RowDivider()
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_import)) },
                    supportingContent = { Text(stringResource(R.string.settings_import_help)) },
                    leadingContent = {
                        Icon(painterResource(R.drawable.ic_download), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    },
                    colors = transparent,
                    modifier = Modifier.clickable { openList.launch(arrayOf("text/*")) },
                )
            }

            SettingsSection(stringResource(R.string.settings_section_apariencia)) {
                Text(
                    stringResource(R.string.settings_theme),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                ) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.theme == mode,
                            onClick = { viewModel.onThemeChange(mode) },
                            label = { Text(stringResource(mode.labelRes())) },
                        )
                    }
                }
            }

            SettingsSection(stringResource(R.string.settings_section_privacidad)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_app_lock)) },
                    supportingContent = {
                        Column {
                            Text(stringResource(R.string.settings_app_lock_help))
                            if (lockUnavailable) {
                                Text(
                                    stringResource(R.string.settings_app_lock_unavailable),
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                    },
                    trailingContent = { Switch(checked = state.appLock, onCheckedChange = onLockToggle) },
                    colors = transparent,
                    modifier = Modifier.clickable { onLockToggle(!state.appLock) },
                )
                RowDivider()
                val privacy = stringResource(R.string.settings_privacy)
                Text(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        privacy + " " + stringResource(R.string.settings_recents_hidden)
                    } else {
                        privacy
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }

            SettingsSection(stringResource(R.string.settings_section_acerca)) {
                ListItem(
                    leadingContent = { AppLogo(size = 44.dp) },
                    headlineContent = {
                        Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
                    },
                    supportingContent = if (BuildConfig.DEBUG) {
                        { Text(stringResource(R.string.settings_version_debug)) }
                    } else {
                        null
                    },
                    colors = transparent,
                )
                Text(
                    stringResource(R.string.settings_about),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                )
            }

            SettingsSection(stringResource(R.string.settings_section_avanzado)) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_advanced)) },
                    supportingContent = { Text(stringResource(R.string.settings_advanced_help)) },
                    trailingContent = {
                        Icon(
                            if (advanced) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = stringResource(if (advanced) R.string.action_collapse else R.string.action_expand),
                        )
                    },
                    colors = transparent,
                    modifier = Modifier.clickable { advanced = !advanced },
                )
                AnimatedVisibility(
                    visible = advanced,
                    enter = fadeIn(SiseMotion.spec()) + expandVertically(SiseMotion.spec()),
                    exit = fadeOut(SiseMotion.spec()) + shrinkVertically(SiseMotion.spec()),
                ) {
                    Column {
                        RowDivider()
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.settings_refresh_catalogs)) },
                            supportingContent = { Text(stringResource(R.string.settings_refresh_catalogs_help)) },
                            leadingContent = { Icon(Icons.Filled.Refresh, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                            colors = transparent,
                            modifier = Modifier.clickable(onClick = viewModel::onRefreshCatalogs),
                        )
                        RowDivider()
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.settings_capture)) },
                            supportingContent = { Text(stringResource(R.string.settings_capture_help)) },
                            trailingContent = { Switch(checked = state.captureEnabled, onCheckedChange = viewModel::onCaptureChange) },
                            colors = transparent,
                            modifier = Modifier.clickable { viewModel.onCaptureChange(!state.captureEnabled) },
                        )
                        RowDivider()
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.settings_crawl)) },
                            supportingContent = {
                                Column {
                                    Text(stringResource(R.string.settings_crawl_help))
                                    crawlStatusText(state.crawlStatus)?.let { status ->
                                        Text(
                                            status,
                                            color = MaterialTheme.colorScheme.secondary,
                                            modifier = Modifier.padding(top = 4.dp),
                                        )
                                    }
                                }
                            },
                            trailingContent = { Switch(checked = state.crawlEnabled, onCheckedChange = onCrawlToggle) },
                            colors = transparent,
                            modifier = Modifier.clickable { onCrawlToggle(!state.crawlEnabled) },
                        )
                        if (state.captureCount > 0 || state.captureEnabled || state.crawlEnabled) {
                            RowDivider()
                            ListItem(
                                headlineContent = {
                                    Text(pluralStringResource(R.plurals.settings_capture_count, state.captureCount, state.captureCount))
                                },
                                supportingContent = {
                                    FlowRow {
                                        TextButton(onClick = viewModel::onSaveCaptures, enabled = state.captureCount > 0) {
                                            Text(stringResource(R.string.settings_capture_save))
                                        }
                                        TextButton(onClick = viewModel::onShareCaptures, enabled = state.captureCount > 0) {
                                            Text(stringResource(R.string.settings_capture_share))
                                        }
                                        TextButton(onClick = viewModel::onClearCaptures, enabled = state.captureCount > 0) {
                                            Text(stringResource(R.string.action_delete))
                                        }
                                    }
                                },
                                colors = transparent,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** "Se agregaron 12 expedientes. 3 ya estaban en el teléfono." */
@Composable
private fun restoredText(result: RestoreResult): String = listOfNotNull(
    pluralStringResource(R.plurals.backup_restored, result.added, result.added),
    if (result.already > 0) pluralStringResource(R.plurals.backup_restored_already, result.already, result.already) else null,
    if (result.sentenciasAdded > 0) {
        pluralStringResource(R.plurals.backup_restored_sentencias, result.sentenciasAdded, result.sentenciasAdded)
    } else {
        null
    },
).joinToString(" ")

private val reportTime = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

private fun formatTime(epochMillis: Long): String = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(reportTime)

/**
 * What the last daily check did: when, how many cases it read out of how
 * many, how many had news, which cases it couldn't update and what stopped
 * it; then when the next one is due (Android may start it later).
 */
@Composable
private fun CheckStatus(report: CheckReport?, next: LocalDateTime?, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (next != null) {
            Text(stringResource(R.string.settings_check_next, next.format(reportTime)), style = MaterialTheme.typography.bodyMedium)
        }
        if (report == null) {
            Text(stringResource(R.string.settings_check_never), style = MaterialTheme.typography.bodySmall, color = muted)
            return@Column
        }
        Text(stringResource(R.string.settings_check_last, formatTime(report.startedAt)), style = MaterialTheme.typography.bodyMedium)
        val counts = buildList {
            add(pluralStringResource(R.plurals.settings_check_counts, report.total, report.checked, report.total))
            if (report.notified > 0) add(pluralStringResource(R.plurals.settings_check_new, report.notified, report.notified))
            if (report.loaded > 0) add(pluralStringResource(R.plurals.settings_check_loaded, report.loaded, report.loaded))
        }
        Text(counts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = muted)
        report.error?.let { name -> PortalError.entries.firstOrNull { it.name == name } }?.let { error ->
            Text(
                stringResource(R.string.settings_check_stopped, stringResource(error.messageRes())),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (report.failed.isNotEmpty()) {
            Text(
                stringResource(R.string.settings_check_failed, failedList(LocalContext.current, report.failed)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** Twice a day, once, or every few days; then the time of each check. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScheduleOptions(schedule: CheckSchedule, onChange: (CheckSchedule) -> Unit, modifier: Modifier = Modifier) {
    /** Which time is being picked: 1, 2 or none. */
    var picking by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = schedule.twiceDaily,
                onClick = { onChange(schedule.copy(twiceDaily = true, everyDays = 1)) },
                label = { Text(stringResource(R.string.settings_twice_daily)) },
            )
            FilterChip(
                selected = !schedule.twiceDaily && schedule.everyDays == 1,
                onClick = { onChange(schedule.copy(twiceDaily = false, everyDays = 1)) },
                label = { Text(stringResource(R.string.settings_once_daily)) },
            )
            FilterChip(
                selected = !schedule.twiceDaily && schedule.everyDays > 1,
                onClick = { if (schedule.twiceDaily || schedule.everyDays == 1) onChange(schedule.copy(twiceDaily = false, everyDays = 2)) },
                label = { Text(stringResource(R.string.settings_every_few_days)) },
            )
        }
        if (!schedule.twiceDaily && schedule.everyDays > 1) {
            var days by remember(schedule.everyDays) { mutableFloatStateOf(schedule.everyDays.toFloat()) }
            Text(
                pluralStringResource(R.plurals.settings_interval, days.roundToInt(), days.roundToInt()),
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = days,
                onValueChange = { days = it },
                onValueChangeFinished = { onChange(schedule.copy(everyDays = days.roundToInt())) },
                valueRange = 2f..SettingsStore.MAX_INTERVAL_DAYS.toFloat(),
                steps = SettingsStore.MAX_INTERVAL_DAYS - 3,
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TimeButton(if (schedule.twiceDaily) R.string.settings_time_first else R.string.settings_time, schedule.first) { picking = 1 }
            if (schedule.twiceDaily) TimeButton(R.string.settings_time_second, schedule.second) { picking = 2 }
        }
    }
    if (picking != 0) {
        TimeDialog(
            initial = if (picking == 1) schedule.first else schedule.second,
            onPicked = { time ->
                onChange(if (picking == 1) schedule.copy(first = time) else schedule.copy(second = time))
                picking = 0
            },
            onDismiss = { picking = 0 },
        )
    }
}

@Composable
private fun TimeButton(@StringRes label: Int, time: LocalTime, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick) {
        Icon(painterResource(R.drawable.ic_schedule), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(stringResource(label, time.format(clock)), modifier = Modifier.padding(start = 8.dp))
    }
}

@StringRes
private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

@Composable
private fun RowDivider() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)

/** A titled group of settings, on one card. */
@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(title, modifier = Modifier.padding(start = 4.dp))
        Card(
            shape = MaterialTheme.shapes.large,
            colors = siseCardColors(),
            border = siseCardBorder(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(vertical = 4.dp), content = content)
        }
    }
}

@Composable
private fun crawlStatusText(status: CrawlStatus): String? {
    val error = status.error?.let { name -> PortalError.entries.firstOrNull { it.name == name } }
    val errorText = error?.let { stringResource(it.messageRes()) }.orEmpty()
    return when (status.state) {
        CrawlStatus.State.IDLE -> null
        CrawlStatus.State.WAITING ->
            if (error == null) stringResource(R.string.crawl_status_queued) else stringResource(R.string.crawl_status_retry, errorText)
        CrawlStatus.State.RUNNING -> stringResource(
            R.string.crawl_status_running,
            status.circuito?.let(Circuitos::byNum)?.label ?: status.circuito.orEmpty(),
        )
        CrawlStatus.State.FINISHED -> stringResource(R.string.crawl_status_finished)
        CrawlStatus.State.STOPPED ->
            if (error == null) stringResource(R.string.crawl_status_stopped) else stringResource(R.string.crawl_status_stopped_error, errorText)
    }
}
