package mx.sisetracker.data.backup

import android.content.Context
import android.database.SQLException
import android.net.Uri
import android.util.Base64
import androidx.room.withTransaction
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import mx.sisetracker.data.db.AcuerdoEntity
import mx.sisetracker.data.db.ArchivedCaseEntity
import mx.sisetracker.data.db.AsuntoRelacionadoEntity
import mx.sisetracker.data.db.CapturaEntryEntity
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.db.CaseNoteEntity
import mx.sisetracker.data.db.OfficialAcuerdoEntity
import mx.sisetracker.data.db.OwnDateEntity
import mx.sisetracker.data.db.PendingCaseEntity
import mx.sisetracker.data.db.ResolucionEntity
import mx.sisetracker.data.db.SentenciaCaseEntity
import mx.sisetracker.data.db.SentenciaEntity
import mx.sisetracker.data.db.SentenciaPageEntity
import mx.sisetracker.data.db.SentenciaPassageEntity
import mx.sisetracker.data.db.SentenciaTagEntity
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.sentencias.SentenciaFiles

/** What a restore did: cases it [added], and how many were on the phone [already]; the same for the sentencias. */
data class RestoreResult(val added: Int, val already: Int, val sentenciasAdded: Int = 0, val sentenciasAlready: Int = 0)

/**
 * "Respaldo": everything the user has saved, in one file only their password
 * opens (see [BackupCrypto]). It's the one way notes and labels leave the
 * phone (hard rule 6). Neither direction makes a portal request, and nothing
 * is ever written unencrypted.
 *
 * Inside: gzipped JSON, one [Line] per line. One case each, one sentencia
 * each with its document, then [End].
 */
class CaseBackup(
    private val context: Context,
    private val db: SiseDatabase,
    private val sentenciaFiles: SentenciaFiles,
    private val shareDir: File,
    private val iterations: Int = BackupCrypto.ITERATIONS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.caseDao()
    private val sentencias = db.sentenciaDao()

    /** Writes a backup to a file in [shareDir] (only the latest is kept); null when nothing is saved. */
    suspend fun create(password: CharArray): File? = withContext(Dispatchers.IO) {
        if (dao.getCases().isEmpty() && dao.getPending().isEmpty() && sentencias.getAll().isEmpty()) return@withContext null
        shareDir.mkdirs()
        shareDir.listFiles()?.filter { it.name.startsWith(FILE_PREFIX) }?.forEach(File::delete)
        val day = Instant.ofEpochMilli(now()).atZone(ZoneId.systemDefault()).toLocalDate()
        val file = File(shareDir, "$FILE_PREFIX${day.format(fileDate)}.$EXTENSION")
        try {
            file.outputStream().use { write(it, password) }
        } catch (e: IOException) {
            // Never leave half a backup where it could be taken for one.
            file.delete()
            throw e
        }
        file
    }

    internal suspend fun write(out: OutputStream, password: CharArray) {
        val library = sentencias.getAll()
        val version = if (library.isEmpty()) BackupCrypto.VERSION_CASES else BackupCrypto.VERSION
        GZIPOutputStream(BackupCrypto.encrypt(out, password, iterations, version)).bufferedWriter().use { writer ->
            suspend fun line(line: Line) {
                writer.write(json.encodeToString(line))
                writer.write("\n")
            }
            var count = 0
            // One case at a time, so a long list doesn't fill the memory.
            for (case in dao.getCases()) {
                val neun = case.neun
                line(
                    Line(
                        case = SavedCase(
                            case = case,
                            acuerdos = dao.getAcuerdos(neun),
                            resoluciones = dao.getResoluciones(neun),
                            relacionados = dao.getRelacionados(neun),
                            captura = dao.getCaptura(neun),
                            note = dao.getNote(neun),
                            dates = dao.getDates(neun),
                            archivedAt = dao.getArchivedAt(neun),
                            official = dao.getOfficialAcuerdos(neun),
                        ),
                    ),
                )
                count++
            }
            for (sentencia in library) {
                val id = sentencia.id
                val document = sentenciaFiles.of(id)
                line(
                    Line(
                        sentencia = BackedUpSentencia(
                            sentencia = sentencia,
                            pages = sentencias.getPages(id),
                            passages = sentencias.getPassages(id),
                            tags = sentencias.getTags(id),
                            cases = sentencias.getCaseLinks(id),
                            document = if (document.exists()) Base64.encodeToString(document.readBytes(), Base64.NO_WRAP) else null,
                        ),
                    ),
                )
            }
            line(Line(end = End(count, dao.getPending(), library.size)))
        }
    }

    /** Restores a picked file. Fails with an IOException, a [BackupException] when it says why. */
    suspend fun restore(uri: Uri, password: CharArray): RestoreResult = withContext(Dispatchers.IO) {
        val input = try {
            context.contentResolver.openInputStream(uri)
        } catch (e: SecurityException) {
            throw IOException(e)
        } ?: throw FileNotFoundException(uri.toString())
        input.use { restore(it, password) }
    }

    /**
     * Adds what the phone doesn't have, all or nothing: what's already saved
     * is never deleted or replaced, only completed.
     */
    internal suspend fun restore(input: InputStream, password: CharArray): RestoreResult {
        // Before the transaction: deriving the key takes a while.
        val decrypted = BackupCrypto.decrypt(input, password)
        // Written along the way; they go if the rest of the backup turns out to be bad.
        val written = mutableListOf<File>()
        var done = false
        try {
            return db.withTransaction {
                val reader = GZIPInputStream(decrypted).bufferedReader()
                var added = 0
                var already = 0
                var sentenciasAdded = 0
                var sentenciasAlready = 0
                var end: End? = null
                while (end == null) {
                    val text = reader.readLine() ?: throw BackupException(BackupException.Reason.DAMAGED)
                    val line = json.decodeFromString<Line>(text)
                    line.case?.let { saved ->
                        if (dao.getCase(saved.case.neun) == null) {
                            insert(saved)
                            added++
                        } else {
                            complete(saved)
                            already++
                        }
                        // An imported link for the same case has nothing left to load.
                        dao.deletePending(saved.case.caseUrl)
                    }
                    line.sentencia?.let { saved ->
                        val here = find(saved.sentencia)
                        if (here == null) {
                            written += insert(saved)
                            sentenciasAdded++
                        } else {
                            complete(here, saved)
                            sentenciasAlready++
                        }
                    }
                    end = line.end
                }
                if (added + already != end.cases || sentenciasAdded + sentenciasAlready != end.sentencias) throw BackupException(BackupException.Reason.DAMAGED)
                val saved = dao.getCases().mapTo(mutableSetOf()) { it.caseUrl }
                dao.insertPending(end.pending.filterNot { it.caseUrl in saved })
                RestoreResult(added, already, sentenciasAdded, sentenciasAlready)
            }.also { done = true }
        } catch (e: BackupException) {
            throw e
        } catch (e: SerializationException) {
            throw BackupException(BackupException.Reason.DAMAGED, e)
        } catch (e: IllegalArgumentException) {
            throw BackupException(BackupException.Reason.DAMAGED, e)
        } catch (e: SQLException) {
            // E.g. no space left: the transaction was undone.
            throw IOException(e)
        } finally {
            if (!done) written.forEach(File::delete)
        }
    }

    private suspend fun find(sentencia: SentenciaEntity): SentenciaEntity? =
        sentencia.documentUrl?.let { sentencias.findByUrl(it) }
            ?: sentencia.sintesisOrden?.let { orden -> sentencias.findByNeun(sentencia.neun).firstOrNull { it.sintesisOrden == orden } }

    /** Adds a sentencia and returns its document's file. The cases come first in a backup, so its links find them. */
    private suspend fun insert(saved: BackedUpSentencia): File {
        val id = sentencias.insert(saved.sentencia.copy(id = 0))
        sentencias.insertPages(saved.pages.map { it.copy(sentenciaId = id) })
        saved.passages.forEach { sentencias.upsertPassage(it.copy(id = 0, sentenciaId = id)) }
        addTagsAndCases(id, saved)
        val file = sentenciaFiles.of(id)
        file.parentFile?.mkdirs()
        saved.document?.let { file.writeBytes(Base64.decode(it, Base64.NO_WRAP)) }
        return file
    }

    /** For one that's on the phone too: tags, cases and marked passages it lacks, and the note if there's none. */
    private suspend fun complete(here: SentenciaEntity, saved: BackedUpSentencia) {
        val marked = sentencias.getPassages(here.id).mapTo(mutableSetOf()) { it.page to it.paragraph }
        saved.passages.filterNot { it.page to it.paragraph in marked }
            .forEach { sentencias.upsertPassage(it.copy(id = 0, sentenciaId = here.id)) }
        if (here.note.isEmpty() && saved.sentencia.note.isNotEmpty()) sentencias.setNote(here.id, saved.sentencia.note)
        addTagsAndCases(here.id, saved)
    }

    private suspend fun addTagsAndCases(id: Long, saved: BackedUpSentencia) {
        sentencias.insertTags(saved.tags.map { SentenciaTagEntity(id, it) })
        sentencias.insertCaseLinks(saved.cases.filter { dao.getCase(it) != null }.map { SentenciaCaseEntity(id, it) })
    }

    private suspend fun insert(saved: SavedCase) {
        dao.upsertCase(saved.case)
        dao.insertAcuerdos(saved.acuerdos)
        dao.insertResoluciones(saved.resoluciones)
        dao.insertRelacionados(saved.relacionados)
        dao.insertCaptura(saved.captura)
        dao.insertOfficialAcuerdos(saved.official)
        saved.note?.let { dao.upsertNote(it) }
        saved.dates.forEach { dao.upsertDate(it.copy(id = 0)) }
        saved.archivedAt?.let { dao.archive(ArchivedCaseEntity(saved.case.neun, it)) }
    }

    /** For a case that's on the phone too: only what it lacks there. */
    private suspend fun complete(saved: SavedCase) {
        val neun = saved.case.neun
        val stored = dao.getAcuerdos(neun).associateBy { it.orden }
        dao.insertAcuerdos(saved.acuerdos.filterNot { it.orden in stored })
        for (acuerdo in saved.acuerdos) {
            val sintesis = acuerdo.sintesis ?: continue
            val here = stored[acuerdo.orden] ?: continue
            if (here.sintesis == null && here.resumen == acuerdo.resumen) dao.setSintesis(neun, acuerdo.orden, sintesis)
        }
        if (dao.getResoluciones(neun).isEmpty()) dao.insertResoluciones(saved.resoluciones)
        if (dao.getRelacionados(neun).isEmpty()) dao.insertRelacionados(saved.relacionados)
        if (dao.getCaptura(neun).isEmpty()) dao.insertCaptura(saved.captura)
        if (dao.getOfficialAcuerdos(neun).isEmpty()) dao.insertOfficialAcuerdos(saved.official)
        if (dao.getNote(neun) == null) saved.note?.let { dao.upsertNote(it) }
        val dates = dao.getDates(neun).mapTo(mutableSetOf(), ::sameDate)
        saved.dates.filter { sameDate(it) !in dates }.forEach { dao.upsertDate(it.copy(id = 0)) }
    }

    private fun sameDate(date: OwnDateEntity) = listOf(date.type, date.fecha, date.hora, date.description)

    // The file's format: older backups must keep opening (CaseBackupTest reads one).

    @Serializable
    private data class Line(val case: SavedCase? = null, val sentencia: BackedUpSentencia? = null, val end: End? = null)

    @Serializable
    private data class SavedCase(
        val case: CaseEntity,
        val acuerdos: List<AcuerdoEntity>,
        val resoluciones: List<ResolucionEntity>,
        val relacionados: List<AsuntoRelacionadoEntity>,
        val captura: List<CapturaEntryEntity>,
        val note: CaseNoteEntity? = null,
        val dates: List<OwnDateEntity> = emptyList(),
        val archivedAt: Long? = null,
        val official: List<OfficialAcuerdoEntity> = emptyList(),
    )

    @Serializable
    private data class BackedUpSentencia(
        val sentencia: SentenciaEntity,
        val pages: List<SentenciaPageEntity>,
        val passages: List<SentenciaPassageEntity>,
        val tags: List<String>,
        val cases: List<String>,
        /** The file itself, in base64: the portal may stop publishing it. */
        val document: String? = null,
    )

    /** The last line: without it, or with another count, the file isn't whole. */
    @Serializable
    private data class End(val cases: Int, val pending: List<PendingCaseEntity>, val sentencias: Int = 0)

    companion object {
        const val MIME_TYPE = "application/octet-stream"
        const val EXTENSION = "sisebackup"
        const val MIN_PASSWORD_LENGTH = 10
        private const val FILE_PREFIX = "sise-respaldo-"
        private val fileDate = DateTimeFormatter.ofPattern("yyyyMMdd")

        @OptIn(ExperimentalSerializationApi::class)
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }
    }
}
