package mx.sisetracker.data.download

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.core.graphics.createBitmap
import java.io.File
import java.io.OutputStream
import java.net.UnknownHostException
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.core.SintesisPageParser
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.db.OfficialAcuerdoEntity
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.data.net.PortalBusyException
import mx.sisetracker.testing.FakeSiseClient
import mx.sisetracker.testing.Fixtures
import mx.sisetracker.testing.inMemoryDatabase
import mx.sisetracker.testing.parseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** Draws the pages on bitmaps: Robolectric has no PdfDocument. */
private class BitmapPages(private val keep: Boolean = false) : PagedDocument {
    private val kept = mutableListOf<Bitmap>()
    var count = 0
        private set

    override fun startPage(number: Int, width: Int, height: Int): Canvas {
        assertEquals(++count, number)
        val bitmap = createBitmap(width * 3 / 2, height * 3 / 2)
        if (keep) kept += bitmap
        return Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            scale(1.5f, 1.5f)
        }
    }

    override fun finishPage() = Unit

    override fun writeTo(out: OutputStream) = out.write("%PDF".toByteArray())

    override fun close() = Unit

    /** Two rows of [numbers] (from 1) in one PNG, when screenshots are on. */
    fun saveSheet(name: String, numbers: List<Int>) {
        val dir = System.getenv("SISE_SCREENSHOTS_DIR")?.takeIf { it.isNotBlank() } ?: return
        val pages = numbers.map { kept[it - 1] }
        val columns = (pages.size + 1) / 2
        val (w, h) = pages.first().width + 12 to pages.first().height + 12
        val sheet = createBitmap(columns * w, 2 * h)
        val canvas = Canvas(sheet).apply { drawColor(Color.GRAY) }
        pages.forEachIndexed { i, page -> canvas.drawBitmap(page, (i % columns * w).toFloat(), (i / columns * h).toFloat(), null) }
        File(dir, "$name.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

/** "Descargar expediente completo" for 1183/2025: 28 acuerdos and one resolución with its document. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaseDownloaderTest {
    private val context = RuntimeEnvironment.getApplication()
    private val neun = "40612904"
    private val url = CaseUrl("1", "767", "1183/2025", "0")
    private val page = parseCase(Fixtures.CASE_1183)
    private val sintesis = Fixtures.load(Fixtures.SINTESIS_1183_38)
    private val truncated = page.acuerdos.count { it.isResumenTruncated }
    private val document = "%PDF-1.4 sentencia".toByteArray()
    private val client = FakeSiseClient().apply {
        onGet = { if ("VerAcuerdo" in it) sintesis else Fixtures.load(Fixtures.CASE_1183) }
        onDocument = { document }
    }
    private val dir = File(context.cacheDir, "download-test")
    private var now = 0L
    private lateinit var db: SiseDatabase
    private lateinit var cases: CaseRepository
    private lateinit var downloader: CaseDownloader

    @Before
    fun setUp() = runTest {
        db = inMemoryDatabase()
        cases = CaseRepository(db, client, LookupRepository(client))
        cases.save(url, page)
        cases.setNote(neun, "Cliente A", "Nota privada")
        downloader = CaseDownloader(cases, client, CasePdf(context.resources) { BitmapPages() }, dir, now = { now })
    }

    @After
    fun tearDown() {
        db.close()
        dir.deleteRecursively()
    }

    private suspend fun download(resumed: Boolean = false, onProgress: suspend (DownloadProgress) -> Unit = {}) =
        downloader.download(neun, resumed, onProgress)

    @Test
    fun `gets the case, every sintesis and the document, one request each`() = runTest {
        val progress = mutableListOf<DownloadProgress>()

        val ready = download { progress += it } as DownloadOutcome.Ready

        assertEquals(0, ready.missing)
        assertEquals(
            listOf("1183-2025 expediente completo.pdf", "1183-2025 resolución 2026-06-12.pdf"),
            ready.files.map { it.file.name },
        )
        assertEquals(document.toList(), ready.files[1].file.readBytes().toList())
        assertEquals("%PDF", ready.files[0].file.readBytes().take(4).toByteArray().decodeToString())
        assertEquals("GET ${url.toUrl()}", client.requests.first())
        assertEquals(truncated, client.requests.count { "VerAcuerdo" in it })
        assertTrue(client.requests.last().startsWith("DOC https://sise.cjf.gob.mx/SVP/word1.aspx?arch="))
        assertEquals(truncated + 2, client.requests.size)
        assertEquals(DownloadProgress(truncated + 2, truncated + 2), progress.last())

        // The síntesis are stored: a second download only re-reads the case and the document.
        client.requests.clear()
        download()
        assertEquals(2, client.requests.size)
    }

    @Test
    fun `an overloaded portal still gives a PDF, with what's missing counted`() = runTest {
        client.onGet = { throw PortalBusyException("slow") }

        val ready = download() as DownloadOutcome.Ready

        // Two failures in a row and it stops asking.
        assertEquals(2, client.requests.size)
        assertEquals(truncated + 1, ready.missing)
        assertEquals(1, ready.files.size)
    }

    @Test
    fun `no connection stops at the first request`() = runTest {
        client.onGet = { throw UnknownHostException("www.dgej.cjf.gob.mx") }

        assertEquals(1, (download() as DownloadOutcome.Ready).files.size)
        assertEquals(1, client.requests.size)
    }

    @Test
    fun `an error page instead of the document isn't saved as one`() = runTest {
        client.onDocument = { "<html>Error</html>".toByteArray() }

        val ready = download() as DownloadOutcome.Ready

        assertEquals(1, ready.missing)
        assertEquals(1, ready.files.size)
    }

    @Test
    fun `out of time, the next run goes on where it stopped`() = runTest {
        client.onGet = {
            now += 60_000
            if ("VerAcuerdo" in it) sintesis else Fixtures.load(Fixtures.CASE_1183)
        }

        assertEquals(DownloadOutcome.OutOfTime, download())
        val first = client.requests.size
        client.requests.clear()
        client.onGet = { sintesis }

        assertTrue(download(resumed = true) is DownloadOutcome.Ready)
        assertEquals(truncated + 2 - first, client.requests.size)
    }

    @Test
    fun `a case that isn't saved downloads nothing`() = runTest {
        assertEquals(DownloadOutcome.NotSaved, downloader.download("1", resumed = false) {})
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun `the PDF starts each acuerdo on its own page and is kept for a look`() = runTest {
        val texts = cases.observeAcuerdos(neun).first().sortedBy { it.orden }.map { AcuerdoText(it, it.resumen, complete = false) }
        // The longest síntesis seen (21,507 characters) runs over several pages.
        val long = SintesisPageParser.parse(Fixtures.load("veracuerdo_1068-2025_orden1.html")).text
        val contents = CaseContents(
            checkNotNull(db.caseDao().getCase(neun)),
            listOf(texts.first().copy(text = long, complete = true)) + texts.drop(1),
            cases.observeResoluciones(neun).first().map { ResolucionFile(it, "1183-2025 resolución 2026-06-12.pdf") },
            cases.observeRelacionados(neun).first(),
            cases.observeCaptura(neun).first(),
            List(2) { OfficialAcuerdoEntity(neun, it, LocalDate.of(2026, 3, 2 + it), null, "Principal", "Citatorio al defensor.\nNotifíquese.") },
        )
        dir.mkdirs()
        val documents = mutableListOf<BitmapPages>()

        val pages = CasePdf(context.resources) { BitmapPages(keep = documents.size == 1).also(documents::add) }.write(contents, File(dir, "x.pdf"))

        // General data and index first, then one page at least per acuerdo, and several for the long one.
        assertTrue("$pages pages", pages in texts.size + 8..texts.size + 25)
        // The index was laid out twice, the same both times.
        assertEquals(documents[0].count, documents[1].count)
        // The official file's go last, together on one page more.
        val without = CasePdf(context.resources) { BitmapPages(keep = false) }.write(contents.copy(official = emptyList()), File(dir, "y.pdf"))
        assertEquals(without + 1, pages)
        documents[1].saveSheet("expediente_pdf", listOf(1, 2, 3, 4, 5, 6, 7, 8, pages - 1, pages))
    }

    @Test
    fun `document types are told by their first bytes`() {
        dir.mkdirs()
        fun type(vararg bytes: Int) = DocumentType.of(File(dir, "x").apply { writeBytes(ByteArray(bytes.size) { bytes[it].toByte() }) })

        assertEquals(DocumentType.PDF, type(0x25, 0x50, 0x44, 0x46, 0x2D))
        assertEquals(DocumentType.DOC, type(0xD0, 0xCF, 0x11, 0xE0))
        assertEquals(DocumentType.DOCX, type(0x50, 0x4B, 0x03, 0x04))
        assertNull(type(0x3C, 0x68, 0x74, 0x6D))
        assertNull(type())
    }
}
