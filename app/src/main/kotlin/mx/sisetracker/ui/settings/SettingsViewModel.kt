package mx.sisetracker.ui.settings

import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import mx.sisetracker.container
import mx.sisetracker.data.backup.BackupException
import mx.sisetracker.data.backup.CaseBackup
import mx.sisetracker.data.backup.RestoreResult
import mx.sisetracker.data.capture.CaptureStore
import mx.sisetracker.data.capture.DownloadsSaver
import mx.sisetracker.data.catalog.CatalogRepository
import mx.sisetracker.data.check.CheckSchedule
import mx.sisetracker.data.check.DailyCheckScheduler
import mx.sisetracker.data.crawl.CatalogCrawlScheduler
import mx.sisetracker.data.settings.CheckReport
import mx.sisetracker.data.settings.CrawlStatus
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.data.settings.ThemeMode
import mx.sisetracker.data.transfer.CaseListTransfer

data class SettingsUiState(
    val loaded: Boolean = false,
    val dailyCheck: Boolean = true,
    val schedule: CheckSchedule = CheckSchedule(),
    /** When the next check is due; Android may start it later. */
    val nextCheck: LocalDateTime? = null,
    /** What the last background check did; null before the first. */
    val lastCheck: CheckReport? = null,
    val hearingReminders: Boolean = true,
    val appLock: Boolean = false,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    /** When the user last kept a backup; null if never. */
    val lastBackupAt: Long? = null,
    val catalogsCleared: Boolean = false,
    val captureEnabled: Boolean = false,
    val captureCount: Int = 0,
    val crawlEnabled: Boolean = false,
    val crawlStatus: CrawlStatus = CrawlStatus(),
)

/** One-off results for the snackbar. */
sealed interface SettingsMessage {
    data class Saved(val fileName: String) : SettingsMessage

    data object SaveFailed : SettingsMessage

    data object NothingToExport : SettingsMessage

    /** The two daily checks need [CheckSchedule.MIN_APART] between them. */
    data object TimesTooClose : SettingsMessage

    data object BackupFailed : SettingsMessage

    data class Restored(val result: RestoreResult) : SettingsMessage
}

/** A file for the share sheet or the "save as" picker, with its type. */
data class OutgoingFile(val file: File, val mimeType: String)

/** Where "Respaldo" is: one dialog at a time. Passwords are never kept here. */
sealed interface BackupStep {
    data object NewPassword : BackupStep

    data object Creating : BackupStep

    /** The encrypted file is ready to keep somewhere. */
    data class Created(val file: OutgoingFile) : BackupStep

    /** [failed] says why the last try didn't open it. */
    data class Password(val uri: Uri, val failed: BackupException.Reason? = null) : BackupStep

    data object Restoring : BackupStep
}

private data class UserPrefs(val reminders: Boolean, val lock: Boolean, val theme: ThemeMode, val lastBackupAt: Long?)

private data class CheckPrefs(
    val enabled: Boolean,
    val schedule: CheckSchedule,
    val lastRunAt: Long?,
    val report: CheckReport?,
    val cleared: Boolean,
)

class SettingsViewModel(
    private val settings: SettingsStore,
    private val scheduler: DailyCheckScheduler,
    private val catalog: CatalogRepository,
    private val captures: CaptureStore,
    private val crawlScheduler: CatalogCrawlScheduler,
    private val saver: DownloadsSaver,
    private val transfer: CaseListTransfer,
    private val backup: CaseBackup,
    private val now: () -> Long = System::currentTimeMillis,
) : ViewModel() {
    private val catalogsCleared = MutableStateFlow(false)
    private val captureCount = MutableStateFlow(0)

    /** A file (captures zip, exported list) to hand to the share sheet: consumed by the screen. */
    private val _shareFile = MutableStateFlow<OutgoingFile?>(null)
    val shareFile: StateFlow<OutgoingFile?> = _shareFile.asStateFlow()

    private val _message = MutableStateFlow<SettingsMessage?>(null)
    val message: StateFlow<SettingsMessage?> = _message.asStateFlow()

    /** Before Android 10: a file waiting for the user to pick where to save it. Consumed by the screen. */
    private val _pickSaveLocation = MutableStateFlow<OutgoingFile?>(null)
    val pickSaveLocation: StateFlow<OutgoingFile?> = _pickSaveLocation.asStateFlow()
    private var pendingSave: File? = null

    val state: StateFlow<SettingsUiState> =
        combine(
            combine(
                settings.dailyCheckEnabled,
                settings.checkSchedule,
                settings.lastBackgroundCheckAt,
                settings.lastCheckReport,
                catalogsCleared,
                ::CheckPrefs,
            ),
            combine(settings.hearingReminders, settings.appLock, settings.themeMode, settings.lastBackupAt, ::UserPrefs),
            combine(settings.captureEnabled, captureCount, ::Pair),
            combine(settings.crawlEnabled, settings.crawlStatus, ::Pair),
        ) { check, prefs, (capture, count), (crawl, crawlStatus) ->
            SettingsUiState(
                loaded = true,
                dailyCheck = check.enabled,
                schedule = check.schedule,
                nextCheck = scheduler.nextRunAt(check.schedule, check.lastRunAt).takeIf { check.enabled },
                lastCheck = check.report,
                hearingReminders = prefs.reminders,
                appLock = prefs.lock,
                theme = prefs.theme,
                lastBackupAt = prefs.lastBackupAt,
                catalogsCleared = check.cleared,
                captureEnabled = capture,
                captureCount = count,
                crawlEnabled = crawl,
                crawlStatus = crawlStatus,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    init {
        refreshCaptureCount()
        // The crawl reports each new circuit: keep the page count roughly current.
        viewModelScope.launch { settings.crawlStatus.collect { captureCount.value = captures.count() } }
    }

    fun onThemeChange(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    /** Starts or stops the opt-in catalog crawl (the screen confirms before starting). */
    fun onCrawlChange(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                settings.setCrawlEnabled(true)
                settings.setCrawlStatus(CrawlStatus(CrawlStatus.State.WAITING))
                crawlScheduler.start()
            } else {
                settings.setCrawlEnabled(false)
                crawlScheduler.stop()
                settings.setCrawlStatus(CrawlStatus(CrawlStatus.State.STOPPED, settings.crawlStatus.first().circuito))
            }
        }
    }

    /** "Guardar en Descargas": straight to Downloads on Android 10+, else via a file picker. */
    fun onSaveCaptures() {
        viewModelScope.launch { captures.zip()?.let { save(OutgoingFile(it, DownloadsSaver.MIME_TYPE)) } }
    }

    /** "Exportar la lista" → "Guardar en Descargas": the links of every saved case. */
    fun onSaveList() {
        viewModelScope.launch {
            val file = transfer.exportFile()
            if (file == null) _message.value = SettingsMessage.NothingToExport else save(OutgoingFile(file, CaseListTransfer.MIME_TYPE))
        }
    }

    /** "Exportar la lista" → "Compartir". */
    fun onShareList() {
        viewModelScope.launch {
            val file = transfer.exportFile()
            if (file == null) {
                _message.value = SettingsMessage.NothingToExport
            } else {
                _shareFile.value = OutgoingFile(file, CaseListTransfer.MIME_TYPE)
            }
        }
    }

    private val _backupStep = MutableStateFlow<BackupStep?>(null)

    /** The backup dialog to show, if any. */
    val backupStep: StateFlow<BackupStep?> = _backupStep.asStateFlow()

    fun onCreateBackup() {
        _backupStep.value = BackupStep.NewPassword
    }

    /** Encrypts everything saved with [password]: only the user has it. */
    fun onBackupPassword(password: String) {
        _backupStep.value = BackupStep.Creating
        viewModelScope.launch {
            _backupStep.value = try {
                val file = backup.create(password.toCharArray())
                if (file == null) _message.value = SettingsMessage.NothingToExport
                file?.let { BackupStep.Created(OutgoingFile(it, CaseBackup.MIME_TYPE)) }
            } catch (e: IOException) {
                _message.value = SettingsMessage.BackupFailed
                null
            }
        }
    }

    fun onSaveBackup(file: OutgoingFile) {
        _backupStep.value = null
        viewModelScope.launch { save(file) }
    }

    fun onShareBackup(file: OutgoingFile) {
        _backupStep.value = null
        _shareFile.value = file
        viewModelScope.launch { settings.setLastBackupAt(now()) }
    }

    /** A backup the user picked: its password is next. */
    fun onRestoreFile(uri: Uri) {
        _backupStep.value = BackupStep.Password(uri)
    }

    fun onRestorePassword(uri: Uri, password: String) {
        _backupStep.value = BackupStep.Restoring
        viewModelScope.launch {
            _backupStep.value = try {
                _message.value = SettingsMessage.Restored(backup.restore(uri, password.toCharArray()))
                null
            } catch (e: BackupException) {
                BackupStep.Password(uri, e.reason)
            } catch (e: IOException) {
                BackupStep.Password(uri, BackupException.Reason.DAMAGED)
            }
        }
    }

    fun onBackupDismissed() {
        _backupStep.value = null
    }

    private suspend fun save(outgoing: OutgoingFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val saved = saver.saveToDownloads(outgoing.file, outgoing.mimeType)
            if (saved) noteBackup(outgoing.file)
            _message.value = if (saved) SettingsMessage.Saved(outgoing.file.name) else SettingsMessage.SaveFailed
        } else {
            pendingSave = outgoing.file
            _pickSaveLocation.value = outgoing
        }
    }

    fun onPickSaveLocationHandled() {
        _pickSaveLocation.value = null
    }

    /** The picked document (null if the user cancelled). */
    fun onSaveLocationPicked(uri: Uri?) {
        val file = pendingSave ?: return
        pendingSave = null
        if (uri == null) return
        viewModelScope.launch {
            val saved = saver.saveTo(uri, file)
            if (saved) noteBackup(file)
            _message.value = if (saved) SettingsMessage.Saved(file.name) else SettingsMessage.SaveFailed
        }
    }

    /** A backup counts once it's somewhere the user can find it. */
    private suspend fun noteBackup(file: File) {
        if (file.extension == CaseBackup.EXTENSION) settings.setLastBackupAt(now())
    }

    fun onMessageShown() {
        _message.value = null
    }

    /** Call when the screen is shown again: captures may have been added meanwhile. */
    fun refreshCaptureCount() {
        viewModelScope.launch { captureCount.value = captures.count() }
    }

    fun onCaptureChange(enabled: Boolean) {
        viewModelScope.launch { settings.setCaptureEnabled(enabled) }
    }

    fun onShareCaptures() {
        viewModelScope.launch { _shareFile.value = captures.zip()?.let { OutgoingFile(it, DownloadsSaver.MIME_TYPE) } }
    }

    fun onShareHandled() {
        _shareFile.value = null
    }

    fun onClearCaptures() {
        viewModelScope.launch {
            captures.clear()
            captureCount.value = captures.count()
        }
    }

    fun onDailyCheckChange(enabled: Boolean) {
        viewModelScope.launch {
            settings.setDailyCheckEnabled(enabled)
            scheduler.apply(enabled, settings.checkSchedule.first(), settings.lastBackgroundCheckAt.first(), replace = true)
        }
    }

    fun onHearingRemindersChange(enabled: Boolean) {
        viewModelScope.launch { settings.setHearingReminders(enabled) }
    }

    /** The screen confirms the device can be unlocked (and the user can) before turning it on. */
    fun onAppLockChange(enabled: Boolean) {
        viewModelScope.launch { settings.setAppLock(enabled) }
    }

    /** How often and at what time to check; two daily checks too close to each other aren't accepted. */
    fun onScheduleChange(schedule: CheckSchedule) {
        if (!schedule.timesAreApart) {
            _message.value = SettingsMessage.TimesTooClose
            return
        }
        viewModelScope.launch {
            settings.setCheckSchedule(schedule)
            scheduler.apply(settings.dailyCheckEnabled.first(), schedule, settings.lastBackgroundCheckAt.first(), replace = true)
        }
    }

    /** "Actualizar catálogos": forget the cached options; they reload when next needed (no prefetch). */
    fun onRefreshCatalogs() {
        viewModelScope.launch {
            catalog.clear()
            catalogsCleared.value = true
        }
    }

    fun onCatalogsMessageShown() {
        catalogsCleared.value = false
    }

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val c = this.container
                SettingsViewModel(
                    c.settings,
                    c.dailyCheckScheduler,
                    c.catalogRepository,
                    c.captureStore,
                    c.catalogCrawlScheduler,
                    c.downloadsSaver,
                    c.caseListTransfer,
                    c.caseBackup,
                )
            }
        }
    }
}
