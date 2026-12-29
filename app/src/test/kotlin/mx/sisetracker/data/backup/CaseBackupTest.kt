package mx.sisetracker.data.backup

import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.dates.DateDraft
import mx.sisetracker.data.dates.DateType
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.data.sentencias.FoundSentencia
import mx.sisetracker.data.sentencias.SentenciaDocument
import mx.sisetracker.data.sentencias.SentenciaFiles
import mx.sisetracker.data.sentencias.SentenciaRepository
import mx.sisetracker.data.sentencias.SentenciaSource
import mx.sisetracker.testing.FakeSiseClient
import mx.sisetracker.testing.Fixtures
import mx.sisetracker.testing.ftsOrdenes
import mx.sisetracker.testing.inMemoryDatabase
import mx.sisetracker.testing.parseCase
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Two phones: what one backs up, the other restores. */
@RunWith(RobolectricTestRunner::class)
class CaseBackupTest {
    private val context = RuntimeEnvironment.getApplication()
    private val neun = "40612904"
    private val url = CaseUrl("1", "767", "1183/2025", "0")
    private val imported = CaseUrl("11", "18", "293/2026", "0")
    private val page = parseCase(Fixtures.CASE_1183)
    private val client = FakeSiseClient()
    private val password = "caballo pila grapa"
    private val dir = File(context.cacheDir, "backup-test")
    private lateinit var old: Phone
    private lateinit var new: Phone

    private inner class Phone(name: String) {
        val db: SiseDatabase = inMemoryDatabase()
        val files = SentenciaFiles(File(dir, name))
        val cases = CaseRepository(db, client, LookupRepository(client), now = { 1_000 })
        val backup = CaseBackup(context, db, files, dir, iterations = 1_000, now = { 1_798_000_000_000 })
        val dao = db.caseDao()

        suspend fun write(): ByteArray = ByteArrayOutputStream().also { backup.write(it, password.toCharArray()) }.toByteArray()

        suspend fun restore(file: ByteArray): RestoreResult = backup.restore(ByteArrayInputStream(file), password.toCharArray())
    }

    @Before
    fun setUp() {
        old = Phone("old")
        new = Phone("new")
    }

    @After
    fun tearDown() {
        old.db.close()
        new.db.close()
        dir.deleteRecursively()
    }

    private suspend fun Phone.fill() {
        cases.save(url, page)
        dao.setSintesis(neun, 38, "Texto completo.\n\nCon renglones y «comillas».")
        cases.setNote(neun, "Cliente A", "Llamar antes.")
        cases.saveDate(neun, DateDraft(DateType.VENCIMIENTO, LocalDate.of(2026, 1, 15), LocalTime.of(14, 0), "Contestar", 3))
        cases.setArchived(neun, true)
        cases.importLinks(listOf(imported))
    }

    private suspend fun Phone.everything() = listOf(
        dao.getCases(),
        dao.getAcuerdos(neun).sortedBy { it.orden },
        dao.getResoluciones(neun),
        dao.getRelacionados(neun),
        dao.getCaptura(neun),
        dao.getNote(neun),
        dao.getDates(neun).map { it.copy(id = 0) },
        dao.getArchivedAt(neun),
        dao.getPending(),
    )

    @Test
    fun `a new phone gets everything back, with no request`() = runTest {
        old.fill()

        val result = new.restore(old.write())

        assertEquals(RestoreResult(added = 1, already = 0), result)
        assertEquals(old.everything(), new.everything())
        // The text search works on what was restored.
        assertEquals(listOf(38), new.db.ftsOrdenes("comillas"))
        assertTrue(client.requests.isEmpty())
    }

    /** Bigger than one of the backup's chunks, compressed or not. */
    private val document = "%PDF-1.4 not really".toByteArray() + Random(7).nextBytes(100_000)

    private val ruling = FoundSentencia(
        neun = neun,
        sintesisOrden = 32,
        expediente = "1183/2025",
        organoName = "Juzgado Sexto",
        tipoAsunto = "Amparo Indirecto",
        document = SentenciaSource.File(document),
    )

    private fun Phone.sentencias() = SentenciaRepository(db, client, SentenciaDocument(context), files)

    private suspend fun Phone.fillLibrary(): Long = with(sentencias()) {
        val id = save(ruling, forCase = neun)
        addTag(id, "Extradición")
        setNote(id, "Citar en la revisión")
        savePassage(id, page = 14, paragraph = 2, quote = "Lo que dice.", comment = "Clave")
        id
    }

    private suspend fun Phone.library() = sentencias().observeAll().first().map { saved ->
        saved.copy(sentencia = saved.sentencia.copy(id = 0), passages = saved.passages.map { it.copy(id = 0, sentenciaId = 0) })
    }

    @Test
    fun `sentencias come back with their document, tags, passages and cases`() = runTest {
        old.fill()
        old.fillLibrary()
        new.cases.save(url, page)
        // Takes the first ids, so the restored one gets others.
        new.sentencias().save(ruling.copy(neun = "7", expediente = "7/2024"))

        val file = old.write()
        assertEquals(RestoreResult(added = 0, already = 1, sentenciasAdded = 1), new.restore(file))

        assertEquals(old.library().single(), new.library().single { it.sentencia.neun == neun })
        val id = new.db.sentenciaDao().findByNeun(neun).single().id
        assertArrayEquals(document, new.files.of(id).readBytes())
        assertEquals(RestoreResult(added = 0, already = 1, sentenciasAlready = 1), new.restore(file))
        assertEquals(2, new.library().size)
    }

    @Test
    fun `a cut backup leaves no document behind`() = runTest {
        old.fill()
        old.fillLibrary()
        val file = old.write()
        try {
            new.restore(file.copyOf(file.size - 20))
            fail()
        } catch (e: BackupException) {
            assertEquals(BackupException.Reason.DAMAGED, e.reason)
        }
        assertTrue(new.library().isEmpty())
        assertTrue(File(dir, "new").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `only a backup with sentencias needs this version of the app`() = runTest {
        old.fill()
        assertEquals(BackupCrypto.VERSION_CASES, old.write()[6].toInt())
        old.fillLibrary()
        assertEquals(BackupCrypto.VERSION, old.write()[6].toInt())
    }

    @Test
    fun `restoring twice changes nothing`() = runTest {
        old.fill()
        val file = old.write()
        new.restore(file)
        val once = new.everything()

        assertEquals(RestoreResult(added = 0, already = 1), new.restore(file))
        assertEquals(once, new.everything())
    }

    @Test
    fun `what the phone already has wins, and only what it lacks is added`() = runTest {
        old.fill()
        new.cases.save(url, page.copy(acuerdos = page.acuerdos.filterNot { it.orden == 1 }))
        new.cases.setNote(neun, "Cliente B", "")
        new.cases.saveDate(neun, DateDraft(DateType.REUNION, LocalDate.of(2026, 1, 10)))
        new.cases.importLinks(listOf(imported))

        assertEquals(RestoreResult(added = 0, already = 1), new.restore(old.write()))

        assertEquals(28, new.dao.getAcuerdos(neun).size)
        assertEquals("Texto completo.\n\nCon renglones y «comillas».", new.dao.getAcuerdo(neun, 38)?.sintesis)
        assertEquals("Cliente B", new.dao.getNote(neun)?.label)
        assertEquals(listOf(DateType.REUNION, DateType.VENCIMIENTO), new.dao.getDates(neun).map { it.type })
        // It's active here: the backup doesn't archive it.
        assertNull(new.dao.getArchivedAt(neun))
        assertEquals(1, new.dao.getPending().size)
    }

    @Test
    fun `an imported link whose case comes in the backup has nothing left to load`() = runTest {
        old.fill()
        new.cases.importLinks(listOf(url))

        new.restore(old.write())

        assertEquals(listOf(imported.toUrl()), new.cases.observePending().first().map { it.caseUrl })
    }

    @Test
    fun `a damaged file changes nothing at all`() = runTest {
        old.fill()
        // Enough cases, of text that doesn't compress, for several chunks: the first ones do open.
        repeat(8) { n ->
            val noise = kotlin.random.Random(n).nextBytes(20_000).joinToString("") { "%02x".format(it) }
            old.dao.upsertCase(checkNotNull(old.dao.getCase(neun)).copy(neun = "$n", caseUrl = "https://example/$n", organoName = noise))
        }
        val file = old.write()
        assertTrue(file.size > 2 * BackupCrypto.CHUNK_BYTES)

        for (broken in listOf(file.copyOf(file.size - 20), file.copyOf(file.size - 1), file.copyOf().also { it[file.size - 30]++ })) {
            try {
                new.restore(broken)
                fail("A damaged backup was restored")
            } catch (e: BackupException) {
                assertEquals(BackupException.Reason.DAMAGED, e.reason)
            }
            assertEquals(emptyList<CaseEntity>(), new.dao.getCases())
        }
    }

    @Test
    fun `the file is named by its day, and there is none without cases`() = runTest {
        assertNull(old.backup.create(password.toCharArray()))
        old.fill()

        val file = checkNotNull(old.backup.create(password.toCharArray()))

        assertTrue(file.name, Regex("sise-respaldo-\\d{8}\\.sisebackup").matches(file.name))
        assertEquals(RestoreResult(1, 0), new.backup.restore(Uri.fromFile(file), password.toCharArray()))
        assertTrue("1183/2025" !in file.readText(Charsets.ISO_8859_1))
    }

    /**
     * `backup/version1.sisebackup`, made by 0.5.0 with made-up data: every
     * later version must still open it. Never regenerate it.
     */
    @Test
    fun `a backup made by the first version still opens`() = runTest {
        val file = checkNotNull(javaClass.getResourceAsStream("/backup/version1.sisebackup")).use { it.readBytes() }

        assertEquals(RestoreResult(added = 1, already = 0), new.restore(file))

        assertEquals("7/2025", new.dao.getCase("1")?.expediente)
        val acuerdo = new.dao.getAcuerdos("1").single()
        assertEquals("Síntesis de prueba.", acuerdo.sintesis)
        assertEquals(LocalDate.of(2025, 3, 4), acuerdo.fechaAuto)
        assertNull(acuerdo.fechaPublicacion)
        assertEquals("Cliente", new.dao.getNote("1")?.label)
        val date = new.dao.getDates("1").single()
        assertEquals(DateType.VENCIMIENTO, date.type)
        assertEquals(LocalTime.of(14, 0), date.hora)
        assertEquals(3, date.remindDaysBefore)
        assertEquals(5_000L, new.dao.getArchivedAt("1"))
        assertEquals("Audiencia", new.dao.getCaptura("1").single().section)
        assertEquals("Tema", new.dao.getResoluciones("1").single().tema)
        assertEquals("8/2025", new.dao.getRelacionados("1").single().expediente)
        assertEquals("293/2026", new.dao.getPending().single().expediente)
    }
}
