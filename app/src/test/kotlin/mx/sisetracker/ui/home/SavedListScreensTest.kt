package mx.sisetracker.ui.home

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mx.sisetracker.BuildConfig
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.data.backup.CaseBackup
import mx.sisetracker.data.capture.CaptureStore
import mx.sisetracker.data.capture.DownloadsSaver
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.cases.ImportPreview
import mx.sisetracker.data.catalog.CatalogRepository
import mx.sisetracker.data.check.CheckSchedule
import mx.sisetracker.data.check.DailyCheckScheduler
import mx.sisetracker.data.crawl.CatalogCrawlScheduler
import mx.sisetracker.data.dates.CaseDate
import mx.sisetracker.data.dates.DateType
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.db.CaseSummary
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.download.CaseDownloads
import mx.sisetracker.data.download.DownloadProgress
import mx.sisetracker.data.download.DownloadState
import mx.sisetracker.data.download.SavedFiles
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.data.sentencias.SentenciaFiles
import mx.sisetracker.data.settings.CaseSort
import mx.sisetracker.data.settings.CheckReport
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.data.transfer.CaseListTransfer
import mx.sisetracker.testing.FakeCatalogDao
import mx.sisetracker.testing.FakeSiseClient
import mx.sisetracker.testing.Fixtures
import mx.sisetracker.testing.InMemoryPreferences
import mx.sisetracker.testing.inMemoryDatabase
import mx.sisetracker.testing.parseCase
import mx.sisetracker.testing.saveScreenshot
import mx.sisetracker.ui.ImportUiState
import mx.sisetracker.ui.agenda.AgendaScreen
import mx.sisetracker.ui.agenda.AgendaViewModel
import mx.sisetracker.ui.capture.ImportDialog
import mx.sisetracker.ui.cases.CaseScreen
import mx.sisetracker.ui.cases.CaseViewModel
import mx.sisetracker.ui.lock.LockScreen
import mx.sisetracker.ui.settings.SettingsScreen
import mx.sisetracker.ui.settings.SettingsViewModel
import mx.sisetracker.ui.theme.SiseTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Imported links, labels and notes, sorting, next hearings, the check
 * status, the lock screen and the import dialog. 1183/2025's audiencia
 * incidental is on 05/12/2025 at 11:03, so the screens run on 01/12/2025.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SavedListScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val neun = "40612904"
    private val url = CaseUrl("1", "767", "1183/2025", "0")
    private val imported = CaseUrl("11", "18", "293/2026", "0")
    private val page = parseCase(Fixtures.CASE_1183)
    private val today = LocalDate.of(2025, 12, 1)
    private val client = FakeSiseClient()
    private val settings = SettingsStore(InMemoryPreferences())
    private lateinit var db: SiseDatabase
    private lateinit var repository: CaseRepository

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        repository = CaseRepository(db, client, LookupRepository(client))
    }

    @After
    fun tearDown() = db.close()

    private fun waitForText(text: String, substring: Boolean = false) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `home shows imported links to load, labels, the next hearing and filters by label`() {
        runBlocking {
            repository.save(url, page)
            repository.setNote(neun, "Cliente A", "Llamar antes de la audiencia.")
            repository.importLinks(listOf(imported))
        }
        val viewModel = HomeViewModel(repository, settings, today = { today })
        compose.setContent { SiseTrackerTheme { HomeScreen(onSearchClick = {}, onOpenCase = {}, viewModel = viewModel) } }

        waitForText("Por cargar (1)")
        compose.onNodeWithText("293/2026").assertExists()
        compose.onNodeWithText("Segundo Tribunal Colegiado en Materia Penal del Primer Circuito").assertExists()
        compose.onNodeWithText("Amparo en revisión").assertExists()
        compose.onNodeWithText("Toca para cargar").assertExists()
        waitForText("Audiencia incidental: viernes 05/12 a las 11:03")
        // On the card, and as a filter chip.
        compose.onAllNodesWithText("Cliente A", useUnmergedTree = true).assertCountEquals(2)
        compose.onRoot().saveScreenshot("home_pending_labels_light")

        // The note is searchable too; the label chip filters.
        compose.onNodeWithText("Buscar en mis expedientes").performTextInput("llamar")
        waitForText("1183/2025")
        compose.onNodeWithText("293/2026").assertDoesNotExist()
        compose.onNodeWithText("Buscar en mis expedientes").performTextClearance()
        assertEquals(0, client.requests.size)
    }

    @Test
    fun `tapping an imported link loads it with one request and opens it`() {
        runBlocking { repository.importLinks(listOf(url)) }
        client.onGet = { Fixtures.load(Fixtures.CASE_1183) }
        var opened: String? = null
        val viewModel = HomeViewModel(repository, settings, today = { today })
        compose.setContent { SiseTrackerTheme { HomeScreen(onSearchClick = {}, onOpenCase = { opened = it }, viewModel = viewModel) } }

        waitForText("1183/2025")
        compose.onNodeWithText("1183/2025").performClick()

        // Polling the tree keeps Compose (and the main looper) running while the case loads.
        compose.waitUntil(5_000) {
            compose.onAllNodes(isRoot()).fetchSemanticsNodes()
            opened != null
        }
        assertEquals(neun, opened)
        assertEquals(listOf("GET ${url.toUrl()}"), client.requests)
    }

    @Test
    fun `an imported link taken off the list can be put back`() {
        runBlocking { repository.importLinks(listOf(imported)) }
        val viewModel = HomeViewModel(repository, settings, today = { today })
        compose.setContent { SiseTrackerTheme { HomeScreen(onSearchClick = {}, onOpenCase = {}, viewModel = viewModel) } }

        waitForText("293/2026")
        compose.onNodeWithContentDescription("Quitar 293/2026").performClick()
        waitForText("Se quitó 293/2026 de la lista.")
        waitForText("Aún no guardas expedientes")
        compose.onNodeWithText("Deshacer").performClick()

        waitForText("Por cargar (1)")
        assertEquals(0, client.requests.size)
    }

    @Test
    fun `the words typed can be searched in the acuerdos' text`() {
        runBlocking { repository.save(url, page) }
        var searched: String? = null
        val viewModel = HomeViewModel(repository, settings, today = { today })
        compose.setContent {
            SiseTrackerTheme { HomeScreen(onSearchClick = {}, onOpenCase = {}, onSearchAcuerdos = { searched = it }, viewModel = viewModel) }
        }

        waitForText("1183/2025")
        compose.onNodeWithText("Buscar en mis expedientes").performTextInput("sin materia")
        waitForText("Buscar «sin materia» en el texto de los acuerdos")
        compose.onRoot().saveScreenshot("home_search_text_light")
        compose.onNodeWithText("Buscar «sin materia» en el texto de los acuerdos").performClick()
        assertEquals("sin materia", searched)
    }

    @Test
    fun `the agenda lists every coming hearing and opens its case`() {
        runBlocking {
            repository.save(url, page)
            repository.setNote(neun, "Cliente A", "")
        }
        var opened: String? = null
        // Before both of its hearings.
        val viewModel = AgendaViewModel(repository, settings, now = { today.atTime(8, 0) })
        compose.setContent { SiseTrackerTheme { AgendaScreen(onOpenCase = { opened = it }, viewModel = viewModel) } }

        waitForText("Diciembre 2025")
        compose.onNodeWithText("A las 11:03").assertExists()
        compose.onNodeWithText("1183/2025 · Cliente A").assertExists()
        compose.onRoot().saveScreenshot("agenda_light")
        compose.onNodeWithText("A las 11:03").performClick()
        assertEquals(neun, opened)
        assertEquals(0, client.requests.size)
    }

    @Test
    fun `the agenda says when there is nothing`() {
        val viewModel = AgendaViewModel(repository, settings, now = { today.atTime(8, 0) })
        compose.setContent { SiseTrackerTheme(darkTheme = true) { AgendaScreen(onOpenCase = {}, viewModel = viewModel) } }

        waitForText("Sin fechas próximas")
        compose.onRoot().saveScreenshot("agenda_empty_dark")
    }

    @Test
    fun `the sort chip remembers the chosen order`() {
        runBlocking { repository.save(url, page) }
        val viewModel = HomeViewModel(repository, settings, today = { today })
        compose.setContent { SiseTrackerTheme { HomeScreen(onSearchClick = {}, onOpenCase = {}, viewModel = viewModel) } }

        waitForText("Orden: Actividad reciente")
        compose.onNodeWithText("Orden: Actividad reciente").performClick()
        compose.onNodeWithText("Próxima fecha").performClick()

        waitForText("Orden: Próxima fecha")
        assertEquals(CaseSort.HEARING, runBlocking { settings.caseSort.first() })
    }

    @Test
    fun `sorting by hearing, expediente and organo`() {
        fun case(expediente: String, organo: String, added: Long, hearing: LocalDate?) = HomeCase(
            CaseSummary(
                CaseEntity(expediente, "1", "1", "0", expediente, organo, "Amparo", "", 1, "", added, added),
                acuerdoCount = 1,
                unseenCount = 0,
                latestPublicacion = null,
            ),
            hearing?.let { CaseDate(DateType.CONSTITUCIONAL, it) },
        )
        val cases = listOf(
            case("10/2025", "Juzgado Segundo", 1, null),
            case("2/2026", "Juzgado Ácrata", 3, LocalDate.of(2026, 3, 1)),
            case("9/2025", "Juzgado Primero", 2, LocalDate.of(2026, 1, 15)),
        )
        fun sorted(sort: CaseSort) = cases.sortedWith(HomeViewModel.order(sort)).map { it.summary.case.expediente }

        assertEquals(listOf("10/2025", "2/2026", "9/2025"), sorted(CaseSort.ACTIVITY))
        assertEquals(listOf("9/2025", "2/2026", "10/2025"), sorted(CaseSort.HEARING))
        assertEquals(listOf("9/2025", "10/2025", "2/2026"), sorted(CaseSort.EXPEDIENTE))
        assertEquals(listOf("2/2026", "9/2025", "10/2025"), sorted(CaseSort.ORGANO))
        assertEquals(listOf("2/2026", "9/2025", "10/2025"), sorted(CaseSort.ADDED))
    }

    @Test
    fun `the case header shows the next hearing, the label and the note, and edits them`() {
        runBlocking {
            repository.save(url, page)
            repository.setNote(neun, "Cliente A", "Llamar antes de la audiencia.")
        }
        val viewModel = CaseViewModel(neun, repository, now = { today.atTime(8, 0) })
        compose.setContent {
            SiseTrackerTheme {
                CaseScreen(onBack = {}, onOpenAcuerdo = {}, onSearchRelated = {}, onOpenCase = {}, viewModel = viewModel)
            }
        }

        waitForText("Audiencia incidental: viernes 05/12 a las 11:03")
        compose.onNodeWithText("Cliente A").assertExists()
        compose.onNodeWithText("Llamar antes de la audiencia.").assertExists()
        compose.onRoot().saveScreenshot("case_header_note_light")

        compose.onNodeWithText("Etiqueta y nota").performClick()
        waitForText("Se guardan en este teléfono. Solo salen de él en un respaldo cifrado con tu contraseña.")
        compose.onNodeWithText("Etiqueta").performTextClearance()
        compose.onNodeWithText("Etiqueta").performTextInput("Cliente B")
        compose.onNode(isDialog()).saveScreenshot("case_note_sheet_light")
        compose.onNodeWithText("Guardar").performClick()

        waitForText("Cliente B")
        assertEquals("Cliente B", runBlocking { repository.observeNote(neun).first()?.label })
        assertEquals(0, client.requests.size)
    }

    @Test
    fun `settings show the last check, export and import, reminders, the lock and the version`() {
        val context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        runBlocking {
            settings.setLastCheckReport(
                CheckReport(startedAt = 1_764_590_520_000, finishedAt = 1_764_590_580_000, total = 3, checked = 3, notified = 1, loaded = 1),
            )
        }
        val viewModel = SettingsViewModel(
            settings,
            DailyCheckScheduler { WorkManager.getInstance(context) },
            CatalogRepository(FakeCatalogDao(), client),
            CaptureStore(File(context.cacheDir, "captures-test"), File(context.cacheDir, "shared-test"), settings, "test"),
            CatalogCrawlScheduler { WorkManager.getInstance(context) },
            DownloadsSaver(context),
            CaseListTransfer(context, repository, File(context.cacheDir, "shared-test")),
            CaseBackup(context, db, SentenciaFiles(File(context.filesDir, "sentencias-test")), File(context.cacheDir, "shared-test"), iterations = 1_000),
        )
        compose.setContent { SiseTrackerTheme { SettingsScreen(viewModel = viewModel) } }

        waitForText("Última revisión:", substring = true)
        compose.onNodeWithText("3 de 3 expedientes revisados · 1 con acuerdos nuevos · 1 importado cargado").assertExists()
        compose.onNodeWithText("Recordar audiencias").assertExists()
        compose.onRoot().saveScreenshot("settings_status_light")
        compose.onNodeWithText("Exportar la lista").performScrollTo()
        compose.onNodeWithText("Importar una lista").assertExists()
        compose.onNodeWithText("Bloquear la app").performScrollTo()
        compose.onRoot().saveScreenshot("settings_list_privacy_light")

        // Nothing saved yet: export says so instead of writing an empty file.
        compose.onNodeWithText("Guardar en Descargas").performScrollTo().performClick()
        waitForText("Aún no hay expedientes guardados.")

        compose.onNodeWithText("Acuerdario, versión ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})").performScrollTo()
        compose.onRoot().saveScreenshot("settings_about_light")
        assertEquals(0, client.requests.size)
    }

    @Test
    fun `downloading a case explains itself, shows its progress and where the files are`() {
        runBlocking { repository.save(url, page) }
        val download = MutableStateFlow<DownloadState>(DownloadState.Idle)
        var started = 0
        val downloads = object : CaseDownloads {
            override fun observe(neun: String) = download

            override fun start(neun: String) {
                started++
                download.value = DownloadState.Running(DownloadProgress(5, 21))
            }

            override fun cancel(neun: String) {
                download.value = DownloadState.Idle
            }
        }
        val viewModel = CaseViewModel(neun, repository, downloads, now = { today.atTime(8, 0) })
        compose.setContent {
            SiseTrackerTheme {
                CaseScreen(onBack = {}, onOpenAcuerdo = {}, onSearchRelated = {}, onOpenCase = {}, viewModel = viewModel)
            }
        }
        waitForText("No. 28")

        compose.onNodeWithText("Descargar").performClick()
        waitForText("Los archivos quedan en Descargas", substring = true)
        assertEquals(0, started)
        compose.onAllNodesWithText("Descargar").onLast().performClick()

        waitForText("Descargando el expediente: 5 de 21 consultas.")
        compose.onRoot().saveScreenshot("case_download_running_light")
        download.value = DownloadState.Finished(SavedFiles(listOf("content://x"), "Acuerdario/1183-2025 NEUN 40612904"), missing = 1)
        waitForText("Faltó 1 documento", substring = true)
        compose.onRoot().saveScreenshot("case_download_done_light")
        compose.onNodeWithText("Cerrar").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Cerrar")).fetchSemanticsNodes().isEmpty() }
        assertEquals(1, started)
        assertEquals(0, client.requests.size)
    }

    @Test
    fun `the check can be set to twice a day, with a time for each`() {
        val context = RuntimeEnvironment.getApplication()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        runBlocking {
            settings.setLastCheckReport(
                CheckReport(1_764_590_520_000, 1_764_590_580_000, total = 3, checked = 1, notified = 0, error = "BUSY", failed = listOf("1183/2025", "293/2026")),
            )
        }
        val viewModel = SettingsViewModel(
            settings,
            DailyCheckScheduler { WorkManager.getInstance(context) },
            CatalogRepository(FakeCatalogDao(), client),
            CaptureStore(File(context.cacheDir, "captures-test"), File(context.cacheDir, "shared-test"), settings, "test"),
            CatalogCrawlScheduler { WorkManager.getInstance(context) },
            DownloadsSaver(context),
            CaseListTransfer(context, repository, File(context.cacheDir, "shared-test")),
            CaseBackup(context, db, SentenciaFiles(File(context.filesDir, "sentencias-test")), File(context.cacheDir, "shared-test"), iterations = 1_000),
        )
        compose.setContent { SiseTrackerTheme { SettingsScreen(viewModel = viewModel) } }

        waitForText("Hora: 8:00")
        compose.onNodeWithText("No se actualizaron: 1183/2025, 293/2026").assertExists()
        compose.onNodeWithText("Dos veces al día").performClick()
        waitForText("Primera: 8:00")
        compose.onNodeWithText("Segunda: 18:00").assertExists()
        compose.onRoot().saveScreenshot("settings_schedule_light")
        assertEquals(CheckSchedule(twiceDaily = true), runBlocking { settings.checkSchedule.first() })
        val work = WorkManager.getInstance(context).getWorkInfosForUniqueWork(DailyCheckScheduler.WORK_NAME).get()
        assertEquals(1, work.size)

        compose.onNodeWithText("Segunda: 18:00").performClick()
        waitForText("Aceptar")
        compose.onNodeWithText("Cancelar").performClick()

        compose.runOnIdle { viewModel.onScheduleChange(CheckSchedule(twiceDaily = true, second = LocalTime.of(9, 0))) }
        waitForText("Deja al menos 4 horas entre las dos revisiones.")
        assertEquals(CheckSchedule(twiceDaily = true), runBlocking { settings.checkSchedule.first() })
    }

    @Test
    fun `the lock screen asks to unlock once by itself`() {
        var asked = 0
        compose.setContent { SiseTrackerTheme { LockScreen(onUnlock = { asked++ }) } }

        waitForText("Acuerdario está bloqueado")
        compose.waitUntil(5_000) { asked == 1 }
        compose.onRoot().saveScreenshot("lock_light")
        compose.onNodeWithText("Desbloquear").performClick()
        assertEquals(2, asked)
    }

    @Test
    fun `the import dialog says how many are new`() {
        var confirmed = false
        compose.setContent {
            SiseTrackerTheme {
                ImportDialog(
                    state = ImportUiState(ImportPreview(new = listOf(url, imported), alreadySaved = 1)),
                    onConfirm = { confirmed = true },
                    onDismiss = {},
                )
            }
        }

        waitForText("2 expedientes nuevos")
        compose.onNodeWithText("1 ya estaba guardado").assertExists()
        compose.onNodeWithText("Importar").performClick()
        assertEquals(true, confirmed)
    }
}
