package mx.sisetracker.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.time.LocalTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import mx.sisetracker.data.check.CheckSchedule

val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/** An órgano the user looked up recently, for the "Órganos recientes" chips. */
@Serializable
data class RecentOrgano(
    val id: String,
    val name: String,
    val circuito: String? = null,
)

/** The catalog crawl's progress. [circuito] is the OAJ number being walked. */
@Serializable
data class CrawlStatus(
    val state: State = State.IDLE,
    val circuito: String? = null,
    /** A PortalError name, while waiting to retry or after stopping on errors. */
    val error: String? = null,
) {
    enum class State { IDLE, RUNNING, WAITING, FINISHED, STOPPED }
}

/** What the last background check did, for Ajustes: counts and expediente numbers, no case text. */
@Serializable
data class CheckReport(
    val startedAt: Long,
    val finishedAt: Long,
    /** Saved cases when it started. */
    val total: Int,
    /** Cases whose page it read. */
    val checked: Int,
    /** Cases with new acuerdos. */
    val notified: Int,
    /** Imported links it loaded. */
    val loaded: Int = 0,
    /** A PortalError name, when a failure stopped it early. */
    val error: String? = null,
    /** Expedientes it couldn't update, those it didn't get to included. */
    val failed: List<String> = emptyList(),
    /** The last case it tried (NEUN), when it ended early: the next check starts after it. */
    val resumeAfter: String? = null,
)

/** How "Mis expedientes" orders the saved cases. */
enum class CaseSort { ACTIVITY, HEARING, EXPEDIENTE, ORGANO, ADDED }

/** Light, dark, or whatever the phone uses. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Small preferences. Nothing here is case text. */
class SettingsStore(private val dataStore: DataStore<Preferences>) {

    val lastCircuito: Flow<String?> = dataStore.data.map { it[LAST_CIRCUITO] }

    val recentOrganos: Flow<List<RecentOrgano>> = dataStore.data.map { prefs ->
        prefs[RECENT_ORGANOS]?.let(::decodeRecents).orEmpty()
    }

    /** The scheduled background check for new acuerdos (on by default). */
    val dailyCheckEnabled: Flow<Boolean> = dataStore.data.map { it[DAILY_CHECK] ?: true }

    /** When the background check runs: once a day at 8:00 unless the user changed it. */
    val checkSchedule: Flow<CheckSchedule> = dataStore.data.map { prefs ->
        CheckSchedule(
            everyDays = (prefs[CHECK_INTERVAL_DAYS] ?: 1).coerceIn(MIN_INTERVAL_DAYS, MAX_INTERVAL_DAYS),
            twiceDaily = prefs[CHECK_TWICE_DAILY] ?: false,
            first = prefs[CHECK_TIME_1].toTime(CheckSchedule.DEFAULT_FIRST),
            second = prefs[CHECK_TIME_2].toTime(CheckSchedule.DEFAULT_SECOND),
        )
    }

    /** A stored minute of the day. */
    private fun Int?.toTime(default: LocalTime): LocalTime =
        this?.takeIf { it in 0 until 24 * 60 }?.let { LocalTime.of(it / 60, it % 60) } ?: default

    /** When the last background check started (epoch millis). */
    val lastBackgroundCheckAt: Flow<Long?> = dataStore.data.map { it[LAST_BACKGROUND_CHECK] }

    /** Diagnostics: keep the catalog pages the app loads (see CaptureStore). Off by default. */
    val captureEnabled: Flow<Boolean> = dataStore.data.map { it[CAPTURE] ?: false }

    suspend fun setCaptureEnabled(enabled: Boolean) {
        dataStore.edit { it[CAPTURE] = enabled }
    }

    /** The opt-in catalog crawl (see CatalogCrawl): on while the user wants it running. Off by default. */
    val crawlEnabled: Flow<Boolean> = dataStore.data.map { it[CRAWL] ?: false }

    suspend fun setCrawlEnabled(enabled: Boolean) {
        dataStore.edit { it[CRAWL] = enabled }
    }

    /** Where the crawl is, for the settings screen. */
    val crawlStatus: Flow<CrawlStatus> = dataStore.data.map { prefs ->
        prefs[CRAWL_STATUS]?.let {
            try {
                json.decodeFromString<CrawlStatus>(it)
            } catch (e: SerializationException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            }
        } ?: CrawlStatus()
    }

    suspend fun setCrawlStatus(status: CrawlStatus) {
        dataStore.edit { it[CRAWL_STATUS] = json.encodeToString(status) }
    }

    val notificationPromptDismissed: Flow<Boolean> = dataStore.data.map { it[NOTIFICATION_PROMPT_DISMISSED] ?: false }

    /** The last background check's outcome, or null before the first one. */
    val lastCheckReport: Flow<CheckReport?> = dataStore.data.map { prefs ->
        prefs[LAST_CHECK_REPORT]?.let {
            try {
                json.decodeFromString<CheckReport>(it)
            } catch (e: SerializationException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            }
        }
    }

    suspend fun setLastCheckReport(report: CheckReport) {
        dataStore.edit { it[LAST_CHECK_REPORT] = json.encodeToString(report) }
    }

    /** A reminder the day before each hearing (local, no requests). On by default. */
    val hearingReminders: Flow<Boolean> = dataStore.data.map { it[HEARING_REMINDERS] ?: true }

    suspend fun setHearingReminders(enabled: Boolean) {
        dataStore.edit { it[HEARING_REMINDERS] = enabled }
    }

    /** Reminders already shown, as [hearingKey]s, so each hearing is announced once. */
    val remindedHearings: Flow<Set<String>> = dataStore.data.map { it[REMINDED_HEARINGS].orEmpty() }

    /** Records [keys] as reminded, keeping only those still in [current] (past hearings drop out). */
    suspend fun addRemindedHearings(keys: Set<String>, current: Set<String>) {
        dataStore.edit { prefs ->
            prefs[REMINDED_HEARINGS] = (prefs[REMINDED_HEARINGS].orEmpty() + keys).filterTo(mutableSetOf()) { it in current || it in keys }
        }
    }

    val caseSort: Flow<CaseSort> = dataStore.data.map { prefs ->
        prefs[CASE_SORT]?.let { name -> CaseSort.entries.firstOrNull { it.name == name } } ?: CaseSort.ACTIVITY
    }

    suspend fun setCaseSort(sort: CaseSort) {
        dataStore.edit { it[CASE_SORT] = sort.name }
    }

    /** Ask for the fingerprint, face or screen lock when opening the app. Off by default. */
    val appLock: Flow<Boolean> = dataStore.data.map { it[APP_LOCK] ?: false }

    suspend fun setAppLock(enabled: Boolean) {
        dataStore.edit { it[APP_LOCK] = enabled }
    }

    val themeMode: Flow<ThemeMode> = dataStore.data.map { prefs ->
        prefs[THEME_MODE]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.SYSTEM
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_MODE] = mode.name }
    }

    /** The síntesis' text size, as an index into [READING_SCALES]; on top of Android's own font size. */
    val readingSize: Flow<Int> = dataStore.data.map { (it[READING_SIZE] ?: DEFAULT_READING_SIZE).coerceIn(READING_SCALES.indices) }

    suspend fun setReadingSize(size: Int) {
        dataStore.edit { it[READING_SIZE] = size.coerceIn(READING_SCALES.indices) }
    }

    /** When the user last saved or shared a backup (epoch millis). */
    val lastBackupAt: Flow<Long?> = dataStore.data.map { it[LAST_BACKUP] }

    suspend fun setLastBackupAt(time: Long) {
        dataStore.edit { it[LAST_BACKUP] = time }
    }

    suspend fun setDailyCheckEnabled(enabled: Boolean) {
        dataStore.edit { it[DAILY_CHECK] = enabled }
    }

    suspend fun setCheckSchedule(schedule: CheckSchedule) {
        dataStore.edit {
            it[CHECK_INTERVAL_DAYS] = schedule.everyDays.coerceIn(MIN_INTERVAL_DAYS, MAX_INTERVAL_DAYS)
            it[CHECK_TWICE_DAILY] = schedule.twiceDaily
            it[CHECK_TIME_1] = schedule.first.toSecondOfDay() / 60
            it[CHECK_TIME_2] = schedule.second.toSecondOfDay() / 60
        }
    }

    suspend fun setLastBackgroundCheckAt(time: Long) {
        dataStore.edit { it[LAST_BACKGROUND_CHECK] = time }
    }

    suspend fun dismissNotificationPrompt() {
        dataStore.edit { it[NOTIFICATION_PROMPT_DISMISSED] = true }
    }

    suspend fun setLastCircuito(circuito: String) {
        dataStore.edit { it[LAST_CIRCUITO] = circuito }
    }

    /** Puts [organo] first, without duplicates, keeping the latest [MAX_RECENTS]. */
    suspend fun addRecentOrgano(organo: RecentOrgano) {
        dataStore.edit { prefs ->
            val current = prefs[RECENT_ORGANOS]?.let(::decodeRecents).orEmpty()
            val updated = (listOf(organo) + current.filterNot { it.id == organo.id }).take(MAX_RECENTS)
            prefs[RECENT_ORGANOS] = json.encodeToString(updated)
        }
    }

    private fun decodeRecents(encoded: String): List<RecentOrgano> =
        try {
            json.decodeFromString(encoded)
        } catch (e: SerializationException) {
            emptyList()
        } catch (e: IllegalArgumentException) {
            emptyList()
        }

    companion object {
        const val MAX_RECENTS = 8
        const val MIN_INTERVAL_DAYS = 1
        const val MAX_INTERVAL_DAYS = 7
        private val LAST_CIRCUITO = stringPreferencesKey("last_circuito")
        private val RECENT_ORGANOS = stringPreferencesKey("recent_organos")
        private val DAILY_CHECK = booleanPreferencesKey("daily_check")
        private val CHECK_INTERVAL_DAYS = intPreferencesKey("check_interval_days")
        private val CHECK_TWICE_DAILY = booleanPreferencesKey("check_twice_daily")
        private val CHECK_TIME_1 = intPreferencesKey("check_time_1")
        private val CHECK_TIME_2 = intPreferencesKey("check_time_2")
        private val LAST_BACKGROUND_CHECK = longPreferencesKey("last_background_check")
        private val LAST_BACKUP = longPreferencesKey("last_backup")
        private val NOTIFICATION_PROMPT_DISMISSED = booleanPreferencesKey("notification_prompt_dismissed")
        private val CAPTURE = booleanPreferencesKey("capture_catalog_pages")
        private val CRAWL = booleanPreferencesKey("catalog_crawl")
        private val CRAWL_STATUS = stringPreferencesKey("catalog_crawl_status")
        private val LAST_CHECK_REPORT = stringPreferencesKey("last_check_report")
        private val HEARING_REMINDERS = booleanPreferencesKey("hearing_reminders")
        private val REMINDED_HEARINGS = stringSetPreferencesKey("reminded_hearings")
        private val CASE_SORT = stringPreferencesKey("case_sort")
        private val APP_LOCK = booleanPreferencesKey("app_lock")
        private val THEME_MODE = stringPreferencesKey("theme_mode")
        private val READING_SIZE = intPreferencesKey("reading_size")

        val READING_SCALES = listOf(0.85f, 1f, 1.15f, 1.3f, 1.5f)
        const val DEFAULT_READING_SIZE = 1

        /** Identifies one hearing date of one case, for [remindedHearings]. */
        fun hearingKey(neun: String, tipo: String, fecha: String): String = "$neun|$tipo|$fecha"
        private val json = Json { ignoreUnknownKeys = true }
    }
}
