package mx.sisetracker.ui.sentencias

import android.content.ClipboardManager
import android.util.Base64
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.core.ExpedienteOficial
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.download.SavedFiles
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.data.sentencias.FoundSentencia
import mx.sisetracker.data.sentencias.SavedSentencia
import mx.sisetracker.data.sentencias.SentenciaDocument
import mx.sisetracker.data.sentencias.SentenciaFiles
import mx.sisetracker.data.sentencias.SentenciaRepository
import mx.sisetracker.data.sentencias.SentenciaSource
import mx.sisetracker.data.sentencias.samplePdf
import mx.sisetracker.data.settings.SettingsStore
import mx.sisetracker.testing.FakeSiseClient
import mx.sisetracker.testing.Fixtures
import mx.sisetracker.testing.InMemoryPreferences
import mx.sisetracker.testing.inMemoryDatabase
import mx.sisetracker.testing.parseCase
import mx.sisetracker.testing.saveScreenshot
import mx.sisetracker.ui.cases.CaseScreen
import mx.sisetracker.ui.cases.CaseViewModel
import mx.sisetracker.ui.theme.SiseTrackerTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Sentencias" from saving to quoting. Screenshots with `SISE_SCREENSHOTS_DIR`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
class SentenciaScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()
    private val neun = "40612904"
    private val dir = File(context.filesDir, "sentencias-screens-test")
    private val client = FakeSiseClient()
    private val settings = SettingsStore(InMemoryPreferences())
    private lateinit var db: SiseDatabase
    private lateinit var cases: CaseRepository
    private lateinit var sentencias: SentenciaRepository

    private val key = "La extradición es un acto excepcional y exige motivación reforzada."
    private val found = FoundSentencia(
        neun = neun,
        sintesisOrden = 32,
        expediente = "1183/2025",
        organoName = "Juzgado Sexto de Distrito en Materia Penal en la Ciudad de México",
        tipoAsunto = "Amparo Indirecto",
        materia = "Penal",
        circuito = "PRIMER CIRCUITO",
        fecha = LocalDate.of(2026, 6, 12),
        tema = "Se concede el amparo respecto del acuerdo que concede la extradición internacional del quejoso.",
        sintesis = "Único. La Justicia de la Unión ampara y protege al quejoso.",
        document = SentenciaSource.Link("https://sise.cjf.gob.mx/SVP/word1.aspx?arch=0767000040612904025.pdf&svp=1"),
    )
    private val reference =
        "Juzgado Sexto de Distrito en Materia Penal en la Ciudad de México, amparo indirecto 1183/2025, sentencia de 12 de junio de 2026"

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        cases = CaseRepository(db, client, LookupRepository(client))
        sentencias = SentenciaRepository(db, client, SentenciaDocument(context), SentenciaFiles(dir))
        client.onDocument = {
            samplePdf(
                context,
                listOf("RESULTANDO", "Primero. Se admite la demanda de amparo.", "Segundo. Se pide informe a la autoridad."),
                listOf("CONSIDERANDO", key, "El tratado no dispensa de fundar la extradición."),
            )
        }
        runBlocking {
            cases.save(CaseUrl("1", "767", "1183/2025", "0"), parseCase(Fixtures.CASE_1183))
            cases.setNote(neun, "Cliente A", "")
        }
    }

    @After
    fun tearDown() {
        db.close()
        dir.deleteRecursively()
    }

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) =
        compose.setContent { SiseTrackerTheme(darkTheme = dark) { content() } }

    private fun waitForText(text: String, substring: Boolean = false) {
        compose.waitUntil(8_000) { compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForLibrary(condition: (List<SavedSentencia>) -> Boolean) {
        compose.waitUntil(5_000) {
            compose.waitForIdle()
            condition(runBlocking { sentencias.observeAll().first() })
        }
    }

    private fun saveScreen(name: String) = compose.onAllNodes(isRoot()).onLast().saveScreenshot(name)

    private fun saveSheet(name: String) = compose.onNode(isDialog()).saveScreenshot(name)

    private fun saveOne(): Long = runBlocking {
        val id = sentencias.save(found, forCase = neun)
        sentencias.addTag(id, "Extradición")
        sentencias.savePassage(id, 2, 1, key, "Para el segundo agravio")
        sentencias.save(
            found.copy(
                neun = "8", sintesisOrden = 3, expediente = "412/2024", tipoAsunto = "Amparo en revisión", materia = "Administrativa",
                organoName = "Tercer Tribunal Colegiado en Materia Administrativa del Primer Circuito",
                tema = "Suspensión definitiva contra actos de imposible reparación.",
                document = SentenciaSource.File(samplePdf(context, listOf("Se niega la suspensión."))),
            ),
        )
        id
    }

    private fun showLibrary(dark: Boolean = false) {
        val viewModel = SentenciasViewModel(sentencias)
        show(dark) { SentenciasScreen(onSearchPortal = {}, onOpen = {}, onOpenHit = { _, _, _ -> }, viewModel = viewModel) }
    }

    private fun showSentencia(id: Long, page: Int? = null, query: String = "", dark: Boolean = false) {
        val viewModel = SentenciaViewModel(id, sentencias, cases, settings, query)
        show(dark) { SentenciaScreen(onBack = {}, onOpenCase = {}, onSearchCase = {}, openPage = page, viewModel = viewModel) }
    }

    @Test
    fun `the empty library says how it works`() {
        showLibrary()
        waitForText("Tu biblioteca de sentencias")
        compose.onNodeWithText("Buscar en el portal").assertExists()
        saveScreen("sentencias_empty_light")
    }

    private fun checkLibrary(name: String, dark: Boolean) {
        saveOne()
        showLibrary(dark)
        waitForText("2 guardadas · 1 pasaje")
        saveScreen("sentencias_$name")
        compose.onNodeWithText("Buscar en tus sentencias").performTextInput("excepcional motivacion")
        waitForText("p. 2")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("412/2024").fetchSemanticsNodes().isEmpty() }
        saveScreen("sentencias_search_$name")
    }

    @Test
    fun `the library searches the whole text`() = checkLibrary("light", dark = false)

    @Test
    fun `the library in dark`() = checkLibrary("dark", dark = true)

    @Test
    @Config(fontScale = 2f)
    fun `the library at 200 percent`() = checkLibrary("large", dark = false)

    @Test
    fun `a paragraph is copied with its citation and marked`() {
        val id = saveOne()
        showSentencia(id, page = 2, query = "tratado")
        waitForText("El tratado no dispensa", substring = true)
        waitForText("1 de 1")
        compose.onNodeWithText("Página 2 de 2").assertExists()
        saveScreen("sentencia_text_light")

        compose.onNodeWithText("El tratado no dispensa", substring = true).performClick()
        waitForText("Copiar con su cita")
        saveSheet("sentencia_passage_light")
        compose.onNodeWithText("Comentario").performTextInput("Contra la responsable")
        compose.onNodeWithText("Marcar pasaje").performScrollTo().performClick()
        waitForLibrary { all -> all.first { it.sentencia.id == id }.passages.size == 2 }

        waitForText("Contra la responsable")
        compose.onAllNodesWithText(key).onFirst().performClick()
        waitForText("Copiar con su cita")
        compose.onNodeWithText("Copiar con su cita").performScrollTo().performClick()
        compose.waitForIdle()
        val copied = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text
        assertEquals("«$key» ($reference, p. 2 de la versión pública).", copied.toString())
    }

    private fun checkInfo(name: String, dark: Boolean) {
        val id = saveOne()
        showSentencia(id, dark = dark)
        waitForText(reference)
        saveScreen("sentencia_info_$name")
        val list = compose.onAllNodes(hasScrollToNodeAction()).onLast()
        list.performScrollToNode(hasText("Para el segundo agravio"))
        compose.onNodeWithText("Para el segundo agravio").assertExists()
        saveScreen("sentencia_info_end_$name")
    }

    @Test
    fun `the card has the citation, case, tag and passage`() = checkInfo("light", dark = false)

    @Test
    fun `the card in dark`() = checkInfo("dark", dark = true)

    @Test
    @Config(fontScale = 2f)
    fun `the card at 200 percent`() = checkInfo("large", dark = false)

    @Test
    fun `a tag and a case are added from the card`() {
        val id = runBlocking { sentencias.save(found) }
        showSentencia(id)
        waitForText("Agregar etiqueta")
        compose.onNodeWithText("Agregar etiqueta").performClick()
        waitForText("Agregar")
        compose.onNodeWithText("Etiqueta").performTextInput("Debido proceso")
        compose.onNodeWithText("Agregar").performClick()
        waitForText("Debido proceso")

        compose.onNodeWithText("Ligar a un expediente").performClick()
        waitForText("Listo")
        compose.onNodeWithText("1183/2025 · Cliente A").performClick()
        waitForLibrary { it.single().cases == setOf(neun) }
    }

    @Test
    fun `an unreadable document says so and can still be opened`() {
        client.onDocument = { byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()) + ByteArray(64) }
        val id = runBlocking { sentencias.save(found) }
        showSentencia(id, page = 1)
        waitForText("Sin texto para leer aquí")
        compose.onNodeWithText("Abrir el documento").assertExists()
    }

    private fun buscador(forCase: String?) = BuscadorViewModel(sentencias, cases, forCase) { SavedFiles(listOf("content://x"), "Acuerdario/1183-2025") }

    private fun BuscadorViewModel.openOnPage() {
        onPageMessage("""{"kind":"resultados","data":${Fixtures.load("buscador_buscar.json")}}""")
        onPageMessage("""{"kind":"elegida","data":{"Neun":"$neun","SintesisOrden":"32"}}""")
        onPageMessage("""{"kind":"documento","data":${Fixtures.load("buscador_sentencia.json")}}""")
    }

    @Test
    fun `a sentencia opened on the page is offered, and saved only when asked`() {
        val viewModel = buscador(forCase = neun)
        show {
            val state by viewModel.found.collectAsState()
            state?.let { FoundSheet(it, "1183/2025", viewModel::onSave, onOpenSaved = {}, onOpenInBrowser = {}, onDismiss = {}) }
        }
        compose.runOnUiThread { viewModel.openOnPage() }
        waitForText("Sentencia encontrada")
        waitForText("Se ligará a tu expediente 1183/2025.")
        assertTrue(client.requests.isEmpty())
        saveSheet("buscador_found_light")

        compose.onNodeWithText("Guardar").performScrollTo().performClick()
        waitForText("Guardada en tu biblioteca")
        assertEquals(1, client.requests.size)
        assertEquals(setOf(neun), runBlocking { sentencias.observeAll().first() }.single().cases)
        saveSheet("buscador_saved_light")
    }

    @Test
    fun `the official file is offered with what the case got from it`() {
        val viewModel = buscador(forCase = neun)
        show {
            val state by viewModel.export.collectAsState()
            state?.let { ExportSheet(it, viewModel::onSaveFile, onOpen = {}, onDismiss = {}) }
        }
        val base64 = Base64.encodeToString(Fixtures.bytes(Fixtures.EXPORT_1183), Base64.NO_WRAP)
        compose.runOnUiThread {
            viewModel.onPageMessage("""{"kind":"expediente","data":${Fixtures.load("buscador_registro_info_1183-2025.json")}}""")
            viewModel.onPageMessage("""{"kind":"archivo","data":{"Neun":"$neun","base64":"$base64"}}""")
        }
        waitForText("Expediente oficial 1183/2025")
        waitForText("Se completaron 3 síntesis", substring = true)
        saveSheet("export_light")
        compose.onNodeWithText("Guardar en Descargas").performScrollTo().performClick()
        waitForText("Guardado en Descargas/Acuerdario/1183-2025.")
        compose.onNodeWithText("Abrir").assertExists()
    }

    @Test
    fun `the case shows its sentencias and the acuerdos SISE leaves out`() {
        saveOne()
        val file = ExpedienteOficial.acuerdos(Fixtures.bytes(Fixtures.EXPORT_1183))
        val citatorio = "***Citatorio defensor del quejoso*** Intégrese al expediente el oficio del Instituto Federal de Defensoría Pública."
        runBlocking { cases.useOfficialFile(neun, file + file.first().copy(fechaAuto = LocalDate.of(2026, 3, 2), sintesis = citatorio)) }
        val viewModel = CaseViewModel(neun, cases, sentencias = sentencias.observeForCase(neun))
        show { CaseScreen(onBack = {}, onOpenAcuerdo = {}, onSearchRelated = {}, onOpenCase = {}, viewModel = viewModel) }

        waitForText("1 acuerdo que el SISE no muestra")
        saveScreen("case_official_light")
        compose.onNodeWithContentDescription("Mostrar", useUnmergedTree = true).performClick()
        waitForText("Citatorio defensor", substring = true)
        saveScreen("case_official_open_light")
        compose.onNodeWithText("Citatorio defensor", substring = true).performClick()
        waitForText(citatorio)
        saveSheet("case_official_sheet_light")
    }

    @Test
    @Config(fontScale = 2f)
    fun `the sheets at 200 percent`() {
        val viewModel = buscador(forCase = neun)
        show(dark = true) {
            val state by viewModel.found.collectAsState()
            state?.let { FoundSheet(it, "1183/2025", viewModel::onSave, onOpenSaved = {}, onOpenInBrowser = {}, onDismiss = {}) }
        }
        compose.runOnUiThread { viewModel.openOnPage() }
        waitForText("Sentencia encontrada")
        saveSheet("large_found_dark")
        // The button is still reachable.
        compose.onNodeWithText("Guardar").performScrollTo().performClick()
        waitForText("Guardada en tu biblioteca")
        saveSheet("large_saved_dark")
    }

    @Test
    fun `the case lists the sentencias linked to it`() {
        saveOne()
        val viewModel = CaseViewModel(neun, cases, sentencias = sentencias.observeForCase(neun))
        show { CaseScreen(onBack = {}, onOpenAcuerdo = {}, onSearchRelated = {}, onOpenCase = {}, viewModel = viewModel) }
        waitForText("Sentencias 1")
        compose.onNodeWithText("Sentencias 1").performScrollTo().performClick()
        waitForText("Buscar en el portal")
        saveScreen("case_sentencias_light")
    }
}
