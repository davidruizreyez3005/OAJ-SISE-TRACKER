package mx.sisetracker.data.db

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import mx.sisetracker.data.dates.DateType
import mx.sisetracker.data.download.DocumentType
import mx.sisetracker.testing.ftsOrdenes
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * Saved cases are user data: an old database, built from its exported
 * schema (`schemas/…/1.json`, `2.json`), must open as the current version
 * with everything kept, full-text search included.
 */
@RunWith(RobolectricTestRunner::class)
class SiseDatabaseMigrationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val name = "migration-test.db"
    private var room: SiseDatabase? = null

    @After
    fun tearDown() {
        room?.close()
        context.deleteDatabase(name)
    }

    private fun createVersion1() = createVersion(1)

    private fun createVersion(version: Int) {
        val schema = JSONObject(File("schemas/mx.sisetracker.data.db.SiseDatabase/$version.json").readText())
            .getJSONObject("database")
        val callback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                val entities = schema.getJSONArray("entities")
                for (i in 0 until entities.length()) {
                    val entity = entities.getJSONObject(i)
                    db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
                    entity.optJSONArray("indices")?.let { indices ->
                        for (x in 0 until indices.length()) {
                            db.execSQL(indices.getJSONObject(x).getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
                        }
                    }
                    entity.optJSONArray("contentSyncTriggers")?.let { triggers ->
                        for (t in 0 until triggers.length()) db.execSQL(triggers.getString(t))
                    }
                }
                val setup = schema.getJSONArray("setupQueries")
                for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
                db.execSQL(
                    "INSERT INTO cases (neun, organismoId, tipoAsuntoId, tipoProcedimiento, expediente, organoName, " +
                        "tipoAsuntoName, noControlOcc, partyCount, caseUrl, addedAt, lastCheckedAt) VALUES " +
                        "('40612904', '767', '1', '0', '1183/2025', 'Juzgado Sexto', 'Amparo Indirecto', " +
                        "'20255739005400076/2025', 5, 'https://example/case', 1000, 1000)",
                )
                db.execSQL(
                    "INSERT INTO acuerdos (neun, orden, numero, fechaAuto, fechaPublicacion, tipoCuaderno, resumen, " +
                        "sintesis, verAcuerdoUrl, firstSeenAt, seen) VALUES ('40612904', 38, '28', 20696, 20697, " +
                        "'Principal', 'Tribunal colegiado acusa recibo', NULL, 'https://example/38', 1000, 1)",
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(callback).build(),
        )
        helper.writableDatabase.close()
    }

    @Test
    fun `version 1 migrates to 2 keeping cases, acuerdos and search`() = runTest {
        createVersion1()

        val db = Room.databaseBuilder(context, SiseDatabase::class.java, name)
            .addMigrations(*SiseDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
            .also { room = it }
        val dao = db.caseDao()

        assertEquals("1183/2025", dao.getCase("40612904")?.expediente)
        val acuerdo = checkNotNull(dao.getAcuerdo("40612904", 38))
        assertEquals(LocalDate.ofEpochDay(20697), acuerdo.fechaPublicacion)
        assertEquals(listOf(38), db.ftsOrdenes("colegiado"))

        // Version 2 takes an unpublished acuerdo.
        dao.insertAcuerdos(listOf(acuerdo.copy(orden = 40, fechaPublicacion = null, resumen = "Pieza postal devuelta")))
        assertNull(dao.getAcuerdo("40612904", 40)?.fechaPublicacion)
        assertEquals(listOf(40), db.ftsOrdenes("postal"))
    }

    @Test
    fun `version 2 migrates to 3 keeping everything and adding notes and imported links`() = runTest {
        createVersion(2)

        val db = Room.databaseBuilder(context, SiseDatabase::class.java, name)
            .addMigrations(*SiseDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
            .also { room = it }
        val dao = db.caseDao()

        assertEquals("1183/2025", dao.getCase("40612904")?.expediente)
        assertEquals(listOf(38), db.ftsOrdenes("colegiado"))
        dao.upsertNote(CaseNoteEntity("40612904", "Cliente A", "", updatedAt = 2000))
        dao.insertPending(listOf(PendingCaseEntity("https://example/293", "18", "11", "293/2026", addedAt = 2000, notFound = false)))
        assertEquals("Cliente A", dao.observeSummaries().first().single().label)
        assertEquals("293/2026", dao.getPending().single().expediente)
    }

    @Test
    fun `version 3 migrates to 4 keeping everything and adding dates and archived cases`() = runTest {
        createVersion(3)

        val db = Room.databaseBuilder(context, SiseDatabase::class.java, name)
            .addMigrations(*SiseDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
            .also { room = it }
        val dao = db.caseDao()

        assertEquals("1183/2025", dao.getCase("40612904")?.expediente)
        assertEquals(listOf(38), db.ftsOrdenes("colegiado"))
        assertEquals(1, dao.getActiveCases().size)
        dao.upsertDate(
            OwnDateEntity(
                neun = "40612904",
                type = DateType.VENCIMIENTO,
                fecha = LocalDate.of(2026, 1, 15),
                hora = LocalTime.of(14, 30),
                description = "Contestar",
                remindDaysBefore = 1,
                updatedAt = 2000,
            ),
        )
        assertEquals(LocalTime.of(14, 30), dao.getDates("40612904").single().hora)
        dao.archive(ArchivedCaseEntity("40612904", 3000))
        assertEquals(3000L, dao.observeSummaries().first().single().archivedAt)
        assertEquals(emptyList<CaseEntity>(), dao.getActiveCases())
        dao.deleteCase("40612904")
        assertEquals(emptyList<OwnDateEntity>(), dao.getDates("40612904"))
        assertNull(dao.getArchivedAt("40612904"))
    }

    @Test
    fun `version 4 migrates to 5 keeping everything and adding sentencias`() = runTest {
        createVersion(4)

        val db = Room.databaseBuilder(context, SiseDatabase::class.java, name)
            .addMigrations(*SiseDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
            .also { room = it }
        val dao = db.sentenciaDao()

        assertEquals("1183/2025", db.caseDao().getCase("40612904")?.expediente)
        assertEquals(listOf(38), db.ftsOrdenes("colegiado"))
        assertEquals(emptyList<OfficialAcuerdoEntity>(), db.caseDao().getOfficialAcuerdos("40612904"))
        val id = dao.insert(
            SentenciaEntity(
                neun = "40612904",
                expediente = "1183/2025",
                organoName = "Juzgado Sexto",
                tipoAsunto = "Amparo Indirecto",
                documentType = DocumentType.PDF,
                savedAt = 3000,
            ),
        )
        dao.insertPages(listOf(SentenciaPageEntity(id, 2, "La extradici\u00f3n es excepcional.")))
        dao.insertCaseLinks(listOf(SentenciaCaseEntity(id, "40612904")))
        // The migrated database keeps the search index up to date.
        assertEquals(listOf(2), dao.search("extradicion*", "[", "]", 10).map { it.page })
        dao.delete(id)
        assertTrue(dao.search("extradicion*", "[", "]", 10).isEmpty())
    }
}
