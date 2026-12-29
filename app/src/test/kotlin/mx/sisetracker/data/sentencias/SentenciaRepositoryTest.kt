package mx.sisetracker.data.sentencias

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.core.ExpedienteOficial
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.cases.OfficialFileResult
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.download.DocumentType
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.testing.FakeSiseClient
import mx.sisetracker.testing.Fixtures
import mx.sisetracker.testing.ftsOrdenes
import mx.sisetracker.testing.inMemoryDatabase
import mx.sisetracker.testing.parseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** What closes each page of [samplePdf]: a paragraph of full lines, for the others to be told apart from. */
private val closing = List(4) { "Por lo expuesto y fundado, con apoyo en los preceptos citados, este juzgado resuelve lo que" } + "sigue."

/** A PDF whose pages have these one-line paragraphs, with space between them, then [closing]. */
internal fun samplePdf(context: Context, vararg pages: List<String>): ByteArray {
    PDFBoxResourceLoader.init(context)
    return PDDocument().use { document ->
        for (lines in pages) {
            val page = PDPage().also(document::addPage)
            PDPageContentStream(document, page).use { stream ->
                var y = 700f
                fun draw(line: String, space: Float) {
                    stream.beginText()
                    stream.setFont(PDType1Font.HELVETICA, 11f)
                    stream.newLineAtOffset(72f, y)
                    stream.showText(line)
                    stream.endText()
                    y -= space
                }
                lines.forEach { draw(it, 34f) }
                closing.forEach { draw(it, 15f) }
            }
        }
        ByteArrayOutputStream().also(document::save).toByteArray()
    }
}

@RunWith(RobolectricTestRunner::class)
class SentenciaRepositoryTest {
    private val context = RuntimeEnvironment.getApplication()
    private val url = "https://sise.cjf.gob.mx/SVP/word1.aspx?arch=0767000040612904025.pdf&svp=1"
    private val neun = "40612904"
    private val dir = File(context.filesDir, "sentencias-repo-test")
    private val client = FakeSiseClient()
    private val files = SentenciaFiles(dir)
    private lateinit var db: SiseDatabase
    private lateinit var cases: CaseRepository
    private lateinit var sentencias: SentenciaRepository

    private val found = FoundSentencia(
        neun = neun,
        sintesisOrden = 32,
        expediente = "1183/2025",
        organoName = "Juzgado Sexto de Distrito en Materia Penal en la Ciudad de México",
        tipoAsunto = "Amparo Indirecto",
        materia = "Penal",
        fecha = LocalDate.of(2026, 6, 12),
        tema = "Se concede el amparo respecto del acuerdo de extradición.",
        document = SentenciaSource.Link(url),
    )

    @Before
    fun setUp() {
        db = inMemoryDatabase()
        cases = CaseRepository(db, client, LookupRepository(client))
        sentencias = SentenciaRepository(db, client, SentenciaDocument(context), files, now = { 5_000 })
        client.onDocument = {
            samplePdf(
                context,
                listOf("Primero. Se admite la demanda de amparo.", "Segundo. Se pide informe a la autoridad."),
                listOf("La extradición es un acto excepcional.", "Por eso exige motivación reforzada."),
            )
        }
    }

    @After
    fun tearDown() {
        db.close()
        dir.deleteRecursively()
    }

    private suspend fun all() = sentencias.observeAll().first()

    @Test
    fun `saving makes one request and keeps the document and its text by page`() = runTest {
        cases.save(CaseUrl("1", "767", "1183/2025", "0"), parseCase(Fixtures.CASE_1183))

        val id = sentencias.save(found, forCase = neun)

        assertEquals(listOf("DOC $url"), client.requests)
        val saved = all().single()
        assertEquals(DocumentType.PDF, saved.sentencia.documentType)
        assertEquals(2, saved.sentencia.pageCount)
        assertEquals(setOf(neun), saved.cases)
        assertTrue(files.of(id).length() > 0)
        val pages = sentencias.observePages(id).first()
        assertEquals(listOf(1, 2), pages.map { it.page })
        assertEquals(
            listOf("La extradición es un acto excepcional.", "Por eso exige motivación reforzada."),
            SentenciaRepository.paragraphs(pages[1]).dropLast(1),
        )
        assertEquals(id, sentencias.observeForCase(neun).first().single().id)
    }

    @Test
    fun `the same sentencia isn't saved or asked for twice`() = runTest {
        val id = sentencias.save(found)
        assertEquals(id, sentencias.save(found))
        // Its link can change; its number within the case doesn't.
        assertEquals(id, sentencias.save(found.copy(document = SentenciaSource.Link("$url&otra=1"))))
        assertEquals(1, client.requests.size)
    }

    @Test
    fun `an error page is not saved as a sentencia`() = runTest {
        client.onDocument = { "<html>Error</html>".toByteArray() }
        try {
            sentencias.save(found)
            fail()
        } catch (e: NotADocumentException) {
            assertTrue(all().isEmpty())
            assertTrue(dir.listFiles().orEmpty().isEmpty())
        }
    }

    @Test
    fun `a damaged PDF is kept without text`() = runTest {
        val whole = samplePdf(context, listOf("Algo."))
        client.onDocument = { whole.copyOf(whole.size / 3) }
        val id = sentencias.save(found)
        assertEquals(0, all().single().sentencia.pageCount)
        assertEquals(whole.size / 3L, files.of(id).length())
    }

    @Test
    fun `a search finds words in the text by page, and in what the user wrote`() = runTest {
        val id = sentencias.save(found)
        val other = sentencias.save(found.copy(neun = "8", expediente = "8/2024", tema = "Suspensión", document = SentenciaSource.File(samplePdf(context, listOf("Nada que ver.")))))
        sentencias.addTag(other, "Medidas cautelares")

        suspend fun search(text: String) = sentencias.search(all(), text).map { match -> match.saved.sentencia.id to match.hits.map { it.page } }
        assertEquals(listOf(id to listOf(2)), search("excepcional motivacion"))
        assertEquals(listOf(id to emptyList<Int>()), search("1183/2025 penal"))
        assertEquals(listOf(other to emptyList<Int>()), search("cautelar"))
        assertEquals(emptyList<Any>(), search("inexistente"))
        assertEquals(2, search("").size)
    }

    @Test
    fun `tags ignore case, passages keep one mark per paragraph and all go with the sentencia`() = runTest {
        val id = sentencias.save(found)
        sentencias.addTag(id, " Extradición ")
        sentencias.addTag(id, "extradición")
        sentencias.addTag(id, "  ")
        sentencias.savePassage(id, 2, 0, "La extradición es un acto excepcional.", "")
        sentencias.savePassage(id, 2, 0, "otra cosa", "Usar en el agravio primero")
        sentencias.setNote(id, "Buena")

        val saved = all().single()
        assertEquals(listOf("Extradición"), saved.tags)
        assertEquals("La extradición es un acto excepcional.", saved.passages.single().quote)
        assertEquals("Usar en el agravio primero", saved.passages.single().comment)
        assertEquals("Buena", saved.sentencia.note)

        sentencias.delete(id)
        assertTrue(all().isEmpty())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        assertTrue(sentencias.search(all(), "excepcional").isEmpty())
    }

    @Test
    fun `deleting the case keeps the sentencia`() = runTest {
        cases.save(CaseUrl("1", "767", "1183/2025", "0"), parseCase(Fixtures.CASE_1183))
        sentencias.save(found, forCase = neun)
        cases.delete(neun)
        assertEquals(emptySet<String>(), all().single().cases)
    }

    @Test
    fun `the official file fills the missing sintesis and keeps what the page doesn't list`() = runTest {
        cases.save(CaseUrl("1", "767", "1183/2025", "0"), parseCase(Fixtures.CASE_1183))
        val dao = db.caseDao()
        assertNull(dao.getAcuerdo(neun, 38)?.sintesis)
        val file = ExpedienteOficial.acuerdos(Fixtures.bytes(Fixtures.EXPORT_1183))
        val unlisted = file.first().copy(sintesis = "***Citatorio defensor*** Agréguese el oficio.")

        // Three of its five acuerdos were cut on the page.
        assertEquals(OfficialFileResult(filled = 3, unlisted = 1), cases.useOfficialFile(neun, file + unlisted))
        assertEquals(file.first().sintesis, dao.getAcuerdo(neun, 38)?.sintesis)
        assertEquals(listOf(38), db.ftsOrdenes("conducentes"))
        assertEquals(unlisted.sintesis, cases.observeOfficialAcuerdos(neun).first().single().sintesis)
        // Again: nothing left to fill, and no duplicates. A file that couldn't be read changes nothing.
        assertEquals(OfficialFileResult(filled = 0, unlisted = 1), cases.useOfficialFile(neun, file + unlisted))
        assertEquals(OfficialFileResult(), cases.useOfficialFile(neun, emptyList()))
        assertEquals(1, cases.observeOfficialAcuerdos(neun).first().size)
        assertEquals(OfficialFileResult(), cases.useOfficialFile("otro", file))
        assertTrue(client.requests.isEmpty())
    }
}
