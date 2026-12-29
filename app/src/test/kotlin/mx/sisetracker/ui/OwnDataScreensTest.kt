package mx.sisetracker.ui

import android.Manifest
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.data.backup.CaseBackup
import mx.sisetracker.data.capture.CaptureStore
import mx.sisetracker.data.capture.DownloadsSaver
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.catalog.CatalogRepository
import mx.sisetracker.data.check.DailyCheckScheduler
import mx.sisetracker.data.crawl.CatalogCrawlScheduler
import mx.sisetracker.data.dates.DateDraft
import mx.sisetracker.data.dates.DateType
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.data.sentencias.SentenciaFiles
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.data.transfer.CaseListTransfer
import mx.sisetracker.testing.FakeCatalogDao
import mx.sisetracker.testing.FakeSiseClient
import mx.sisetracker.testing.Fixtures
import mx.sisetracker.testing.InMemoryPreferences
import mx.sisetracker.testing.inMemoryDatabase
import mx.sisetracker.testing.parseCase
import mx.sisetracker.testing.saveScreenshot
import mx.sisetracker.ui.agenda.AgendaScreen
import mx.sisetracker.ui.agenda.AgendaViewModel
import mx.sisetracker.ui.cases.CaseScreen
import mx.sisetracker.ui.cases.CaseViewModel
import mx.sisetracker.ui.dates.DateSheet
import mx.sisetracker.ui.home.HomeScreen
import mx.sisetracker.ui.home.HomeViewModel
import mx.sisetracker.ui.settings.BackupDialogs
import mx.sisetracker.ui.settings.BackupStep
import mx.sisetracker.ui.settings.SettingsScreen
import mx.sisetracker.ui.settings.SettingsViewModel
import mx.sisetracker.ui.theme.SiseTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The user's dates, archived cases and the encrypted backup, on 01/12/2025
 * at 8:00. The 200% tests set the phone's font size, which sheets follow too.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class OwnDataScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val neun = "40612904"
    private val url = CaseUrl("1", "767", "1183/2025", "0")
    private val tribunal = CaseUrl("11", "18", "293/2026", "0")
    private val page = parseCase(Fixtures.CASE_1183)
    private val now = LocalDate.of(2025, 12, 1).atTime(8, 0)
    private val client = FakeSiseClient()
    private val settings = SettingsStore(InMemoryPreferences())
    private val password = "caballo pila grapa"
    private lateinit var db: SiseDatabase
    private lateinit var repository: CaseRepository

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        db = inMemoryDatabase()
        repository = CaseRepository(db, client, LookupRepository(client))
        runBlocking { repository.save(url, page) }
    }

    @After
    fun tearDown() = db.close()

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) =
        compose.setContent { SiseTrackerTheme(darkTheme = dark) { content() } }

    private fun waitForText(text: String, substring: Boolean = false) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForNoText(text: String) {
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }
    }

    private fun showCase() {
        val viewModel = CaseViewModel(neun, repository, now = { now })
        show { CaseScreen(onBack = {}, onOpenAcuerdo = {}, onSearchRelated = {}, onOpenCase = {}, viewModel = viewModel) }
    }

    private fun saveDates() = runBlocking {
        repository.saveDate(neun, DateDraft(DateType.VENCIMIENTO, LocalDate.of(2025, 12, 3), LocalTime.of(14, 30), "Contestar la vista", 1))
        repository.saveDate(neun, DateDraft(DateType.REUNION, LocalDate.of(2026, 1, 8), null, "Con el cliente", null))
        repository.saveDate(neun, DateDraft(DateType.VENCIMIENTO, LocalDate.of(2025, 11, 20), null, "Ofrecer pruebas", 1))
    }

    private fun saveSecondCase() = runBlocking {
        val organo = "Segundo Tribunal Colegiado en Materia Penal del Primer Circuito"
        repository.save(tribunal, page.copy(neun = "2", expediente = "293/2026", organoName = organo, captura = page.captura.copy(entries = emptyList())))
    }

    @Test
    fun `a date is added on the case, with its reminder's day`() {
        showCase()
        waitForText("No. 28")
        compose.onNodeWithText("Fechas 1", substring = true).performClick()
        waitForText("Agregar fecha")
        compose.onNodeWithText("Agregar fecha").performClick()

        waitForText("Elegir día")
        compose.onNodeWithText("La app no calcula plazos: anota el día que tú hayas calculado.").assertExists()
        compose.onNodeWithText("Descripción (opcional)").performTextInput("Contestar la vista")
        compose.onNodeWithText("Elegir día").performClick()
        waitForText("Aceptar")
        compose.onNodeWithText("Aceptar").performClick()

        // Today, so the day before is gone.
        waitForText("Ese aviso ya pasó. Elige otro para que te avisemos.")
        compose.onNodeWithText("El mismo día").performClick()
        waitForText("Aviso: lunes 01/12/2025 a las 9:00")
        compose.onNodeWithText("Guardar").performScrollTo().performClick()

        waitForText("Vencimiento · Contestar la vista")
        val saved = runBlocking { repository.observeOwnDates(neun).first().single() }
        assertEquals(LocalDate.of(2025, 12, 1), saved.fecha)
        assertEquals(0, saved.remindDaysBefore)
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun `the dates tab mixes the portal's with the user's, and a deleted one comes back`() {
        saveDates()
        showCase()
        waitForText("Vencimiento · Contestar la vista: miércoles 03/12 a las 14:30")
        // The header's line opens the tab.
        compose.onNodeWithText("Vencimiento · Contestar la vista: miércoles 03/12 a las 14:30").performClick()
        waitForText("Según el portal")
        compose.onNodeWithText("Aviso: martes 02/12/2025 a las 9:00").assertExists()
        compose.onNodeWithText("Pasadas").assertExists()
        compose.onRoot().saveScreenshot("case_dates_light")

        compose.onNodeWithText("Vencimiento · Contestar la vista").performClick()
        waitForText("Editar fecha")
        compose.onNode(isDialog()).saveScreenshot("date_sheet_light")
        compose.onNodeWithText("Eliminar").performScrollTo().performClick()
        waitForText("Se eliminó la fecha.")
        waitForNoText("Vencimiento · Contestar la vista")
        compose.onNodeWithText("Deshacer").performClick()
        waitForText("Vencimiento · Contestar la vista")
    }

    @Test
    fun `archiving a case with dates asks first, says so, and can be undone`() {
        saveDates()
        showCase()
        waitForText("No. 28")

        compose.onNodeWithContentDescription("Más opciones").performClick()
        compose.onNodeWithText("Archivar").performClick()
        waitForText("Tiene 3 fechas próximas.", substring = true)
        compose.onNodeWithText("Archivar").performClick()

        waitForText("Expediente archivado. No se revisa solo ni avisa de sus fechas.")
        compose.onRoot().saveScreenshot("case_archived_light")
        assertTrue(runBlocking { repository.getActiveCases().isEmpty() })
        compose.onNodeWithText("Deshacer").performClick()
        waitForNoText("Expediente archivado. No se revisa solo ni avisa de sus fechas.")
        assertEquals(1, runBlocking { repository.getActiveCases().size })
    }

    @Test
    fun `archived cases are folded at the end of home, and typing finds them`() {
        saveSecondCase()
        saveDates()
        runBlocking { repository.setArchived("2", true) }
        val viewModel = HomeViewModel(repository, settings, today = { now.toLocalDate() })
        show { HomeScreen(onSearchClick = {}, onOpenCase = {}, viewModel = viewModel) }

        waitForText("Archivados (1)")
        compose.onNodeWithText("Vencimiento · Contestar la vista").assertExists()
        compose.onNodeWithText("293/2026").assertDoesNotExist()
        compose.onRoot().saveScreenshot("home_archived_light")
        compose.onNodeWithText("Archivados (1)").performClick()
        waitForText("293/2026")
        compose.onNodeWithText("Archivados (1)").performClick()
        waitForNoText("293/2026")

        compose.onNodeWithText("Buscar en mis expedientes").performTextInput("293")
        waitForText("293/2026")
        compose.onNodeWithText("Ningún expediente guardado coincide.").assertDoesNotExist()
        compose.onNodeWithText("Buscar en mis expedientes").performTextClearance()
        waitForNoText("293/2026")
    }

    @Test
    fun `home with everything archived still shows where it is`() {
        runBlocking { repository.setArchived(neun, true) }
        val viewModel = HomeViewModel(repository, settings, today = { now.toLocalDate() })
        show(dark = true) { HomeScreen(onSearchClick = {}, onOpenCase = {}, viewModel = viewModel) }

        waitForText("Archivados (1)")
        compose.onNodeWithText("Archivados (1)").performClick()
        waitForText("1183/2025")
        compose.onRoot().saveScreenshot("home_all_archived_dark")
    }

    @Test
    fun `the agenda mixes both kinds of dates and adds one to a chosen case`() {
        saveDates()
        saveSecondCase()
        val viewModel = AgendaViewModel(repository, settings, now = { now })
        show { AgendaScreen(onOpenCase = {}, viewModel = viewModel) }

        waitForText("Vencimiento · Contestar la vista")
        compose.onNodeWithText("Reunión · Con el cliente").assertExists()
        compose.onNodeWithText("Vencimiento · Ofrecer pruebas").assertDoesNotExist()
        compose.onRoot().saveScreenshot("agenda_own_light")

        compose.onNodeWithContentDescription("Agregar fecha").performClick()
        waitForText("¿De qué expediente?")
        compose.onAllNodesWithText("293/2026").onLast().performClick()
        waitForText("Elegir día")
        compose.onNodeWithText("Reunión").performClick()
        compose.onNodeWithText("Elegir día").performClick()
        waitForText("Aceptar")
        compose.onNodeWithText("Aceptar").performClick()
        waitForText("lunes 01/12/2025")
        compose.onNodeWithText("Guardar").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Guardar")).fetchSemanticsNodes().isEmpty() &&
                runBlocking { repository.observeOwnDates("2").first().size == 1 }
        }
    }

    private fun settingsViewModel(): SettingsViewModel {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val shared = File(context.cacheDir, "shared")
        return SettingsViewModel(
            settings,
            DailyCheckScheduler { WorkManager.getInstance(context) },
            CatalogRepository(FakeCatalogDao(), client),
            CaptureStore(File(context.cacheDir, "captures-own"), shared, settings, "test"),
            CatalogCrawlScheduler { WorkManager.getInstance(context) },
            DownloadsSaver(context),
            CaseListTransfer(context, repository, shared),
            CaseBackup(context, db, SentenciaFiles(File(context.filesDir, "sentencias-test")), shared, iterations = 1_000),
        )
    }

    @Test
    fun `a backup needs a long password typed twice, and restores with it only`() {
        val viewModel = settingsViewModel()
        show { SettingsScreen(viewModel = viewModel) }
        waitForText("Crear un respaldo")
        compose.onNodeWithText("Aún no has hecho ningún respaldo.").performScrollTo()
        compose.onRoot().saveScreenshot("settings_backup_light")
        compose.onNodeWithText("Crear un respaldo").performClick()

        waitForText("Repite la contraseña")
        compose.onNodeWithText("Contraseña").performTextInput("corta")
        compose.onNodeWithText("Repite la contraseña").performTextInput("corta")
        compose.onNodeWithText("Crear").performClick()
        assertEquals(BackupStep.NewPassword, viewModel.backupStep.value)
        compose.onNodeWithText("Contraseña").performTextClearance()
        compose.onNodeWithText("Contraseña").performTextInput(password)
        waitForText("Las contraseñas no coinciden.")
        compose.onNode(isDialog()).saveScreenshot("backup_password_light")
        compose.onNodeWithText("Repite la contraseña").performTextClearance()
        compose.onNodeWithText("Repite la contraseña").performTextInput(password)
        compose.onNodeWithText("Crear").performClick()

        waitForText("Respaldo listo")
        compose.onNode(isDialog()).saveScreenshot("backup_ready_light")
        val file = (viewModel.backupStep.value as BackupStep.Created).file.file
        // Not a backup until it's kept somewhere.
        assertNull(runBlocking { settings.lastBackupAt.first() })
        compose.onAllNodesWithText("Compartir").onLast().performClick()
        waitForText("Último respaldo:", substring = true)
        assertNotNull(runBlocking { settings.lastBackupAt.first() })

        runBlocking { repository.delete(neun) }
        compose.runOnIdle { viewModel.onRestoreFile(Uri.fromFile(file)) }
        waitForText("Escribe la contraseña con la que creaste el respaldo.")
        compose.onNodeWithText("Contraseña").performTextInput("otra cosa")
        compose.onNodeWithText("Restaurar").performClick()
        waitForText("Con esa contraseña no se abre. Revísala e inténtalo de nuevo.")
        compose.onNode(isDialog()).saveScreenshot("backup_wrong_password_light")
        compose.onNodeWithText("Contraseña").performTextClearance()
        compose.onNodeWithText("Contraseña").performTextInput(password)
        compose.onNodeWithText("Restaurar").performClick()
        waitForText("Se agregó 1 expediente.")
        assertEquals(28, runBlocking { repository.observeAcuerdos(neun).first().size })
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun `a file that isn't a backup says so`() {
        val viewModel = settingsViewModel()
        show { SettingsScreen(viewModel = viewModel) }
        val other = File(context.cacheDir, "otro.pdf").apply { writeText("%PDF-1.7 otro archivo cualquiera, más largo que el encabezado") }
        compose.runOnIdle { viewModel.onRestoreFile(Uri.fromFile(other)) }

        waitForText("Contraseña")
        compose.onNodeWithText("Contraseña").performTextInput(password)
        compose.onNodeWithText("Restaurar").performClick()

        waitForText("Ese archivo no es un respaldo de Acuerdario.")
        compose.onNodeWithText("Cerrar").performClick()
        waitForNoText("Ese archivo no es un respaldo de Acuerdario.")
    }

    @Test
    @Config(fontScale = 2f)
    fun `dates tab at 200 percent`() {
        saveDates()
        showCase()
        waitForText("No. 28")
        compose.onNodeWithText("Vencimiento · Contestar la vista", substring = true).performClick()
        waitForText("Agregar fecha")
        compose.onRoot().saveScreenshot("large_case_dates_light")
    }

    @Test
    @Config(fontScale = 2f)
    fun `date sheet at 200 percent and in dark`() {
        show(dark = true) { DateSheet(date = null, onSave = {}, onDismiss = {}, now = now) }
        waitForText("Elegir día")
        compose.onNode(isDialog()).saveScreenshot("large_date_sheet_dark")
        compose.onNodeWithText("Guardar").performScrollTo()
        compose.onNode(isDialog()).saveScreenshot("large_date_sheet_end_dark")
    }

    @Test
    @Config(fontScale = 2f)
    fun `backup password at 200 percent`() {
        show { BackupDialogs(BackupStep.NewPassword, {}, {}, {}, { _, _ -> }, {}) }
        waitForText("Repite la contraseña")
        compose.onAllNodes(isDialog()).onFirst().saveScreenshot("large_backup_password_light")
    }
}
