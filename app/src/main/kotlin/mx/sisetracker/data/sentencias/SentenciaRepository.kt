package mx.sisetracker.data.sentencias

import androidx.room.withTransaction
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import mx.sisetracker.core.FtsQuery
import mx.sisetracker.core.SearchText
import mx.sisetracker.core.SentenciaCita
import mx.sisetracker.data.db.SentenciaCaseEntity
import mx.sisetracker.data.db.SentenciaEntity
import mx.sisetracker.data.db.SentenciaHit
import mx.sisetracker.data.db.SentenciaPageEntity
import mx.sisetracker.data.db.SentenciaPassageEntity
import mx.sisetracker.data.db.SentenciaTagEntity
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.db.SnippetMarkers
import mx.sisetracker.data.download.DocumentType
import mx.sisetracker.data.net.SiseClient

/** A saved sentencia with everything the user added to it. */
data class SavedSentencia(
    val sentencia: SentenciaEntity,
    val tags: List<String> = emptyList(),
    val passages: List<SentenciaPassageEntity> = emptyList(),
    /** NEUNs of the saved cases it's for. */
    val cases: Set<String> = emptySet(),
)

/** One result of a search over the library, with the pages where its words are. */
data class SentenciaMatch(val saved: SavedSentencia, val hits: List<SentenciaHit>)

/** What came instead of the document wasn't one (an error page, an empty answer). */
class NotADocumentException : IOException()

/** How to cite it, without a page. */
val SentenciaEntity.reference: String get() = SentenciaCita.reference(organoName, tipoAsunto, expediente, fecha)

/** The documents, one file each in the app's private storage, out of the system's backups. */
class SentenciaFiles(private val dir: File) {
    fun of(id: Long): File = File(dir, id.toString())

    fun incoming(): File {
        dir.mkdirs()
        return File.createTempFile("nueva", null, dir)
    }
}

/**
 * "Sentencias": the ones the user saved to use in their cases, with their
 * document, its text and the user's work on it. Saving one makes a single
 * request, for its document, through the polite queue; the rest is local.
 */
class SentenciaRepository(
    private val db: SiseDatabase,
    private val client: SiseClient,
    private val documents: SentenciaDocument,
    private val files: SentenciaFiles,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val dao = db.sentenciaDao()

    fun observeAll(): Flow<List<SavedSentencia>> =
        combine(dao.observeAll(), dao.observeTags(), dao.observeAllPassages(), dao.observeCaseLinks()) { all, tags, passages, links ->
            val tagsOf = tags.groupBy({ it.sentenciaId }, { it.tag })
            val passagesOf = passages.groupBy { it.sentenciaId }
            val casesOf = links.groupBy({ it.sentenciaId }, { it.neun })
            all.map { SavedSentencia(it, tagsOf[it.id].orEmpty(), passagesOf[it.id].orEmpty(), casesOf[it.id].orEmpty().toSet()) }
        }

    fun observeForCase(neun: String): Flow<List<SentenciaEntity>> = dao.observeForCase(neun)

    fun observePages(id: Long): Flow<List<SentenciaPageEntity>> = dao.observePages(id)

    fun document(id: Long): File = files.of(id)

    /** The one saved before, if this is the same. */
    suspend fun find(found: FoundSentencia): SentenciaEntity? {
        (found.document as? SentenciaSource.Link)?.let { link -> dao.findByUrl(link.url)?.let { return it } }
        val orden = found.sintesisOrden ?: return null
        return dao.findByNeun(found.neun).firstOrNull { it.sintesisOrden == orden }
    }

    /**
     * Saves it with its document and text, for the case [forCase] if given,
     * and returns its id. Throws an IOException when the document doesn't
     * come: a sentencia is never saved without it.
     */
    suspend fun save(found: FoundSentencia, forCase: String? = null): Long {
        find(found)?.let { saved ->
            if (forCase != null) linkCase(saved.id, forCase)
            return saved.id
        }
        val file = withContext(Dispatchers.IO) { files.incoming() }
        try {
            when (val source = found.document) {
                is SentenciaSource.Link -> client.getDocument(source.url, file)
                is SentenciaSource.File -> withContext(Dispatchers.IO) { file.writeBytes(source.bytes) }
            }
            val type = withContext(Dispatchers.IO) { DocumentType.of(file) } ?: throw NotADocumentException()
            val text = documents.read(file, type)
            val sentencia = SentenciaEntity(
                neun = found.neun,
                sintesisOrden = found.sintesisOrden,
                expediente = found.expediente,
                organoName = found.organoName,
                tipoAsunto = found.tipoAsunto,
                materia = found.materia,
                circuito = found.circuito,
                fecha = found.fecha,
                tema = found.tema,
                sintesis = found.sintesis,
                documentUrl = (found.document as? SentenciaSource.Link)?.url,
                documentType = type,
                pageCount = text?.takeIf { it.paged }?.pages?.size ?: 0,
                savedAt = now(),
            )
            val pages = text?.pages.orEmpty().mapIndexedNotNull { index, paragraphs ->
                if (paragraphs.isEmpty()) null else SentenciaPageEntity(0, index + 1, paragraphs.joinToString(PARAGRAPH_BREAK))
            }
            return db.withTransaction {
                val id = dao.insert(sentencia)
                dao.insertPages(pages.map { it.copy(sentenciaId = id) })
                if (forCase != null) linkCase(id, forCase)
                // Last, so a failure undoes the rows too.
                if (!file.renameTo(files.of(id))) throw IOException("Could not keep the document")
                id
            }
        } finally {
            // Renamed when all went well.
            withContext(NonCancellable + Dispatchers.IO) { file.delete() }
        }
    }

    suspend fun delete(id: Long) {
        dao.delete(id)
        withContext(Dispatchers.IO) { files.of(id).delete() }
    }

    suspend fun setNote(id: Long, note: String) = dao.setNote(id, note.trim())

    suspend fun addTag(id: Long, tag: String) {
        val name = tag.trim()
        if (name.isEmpty()) return
        // The same tag written another way is the same tag.
        val known = dao.getAllTags().firstOrNull { it.equals(name, ignoreCase = true) } ?: name
        dao.insertTags(listOf(SentenciaTagEntity(id, known)))
    }

    suspend fun removeTag(id: Long, tag: String) = dao.deleteTag(id, tag)

    /** Only a case that's still saved: the link goes when the case does. */
    suspend fun linkCase(id: Long, neun: String) {
        if (db.caseDao().getCase(neun) != null) dao.insertCaseLinks(listOf(SentenciaCaseEntity(id, neun)))
    }

    suspend fun unlinkCase(id: Long, neun: String) = dao.deleteCaseLink(id, neun)

    /** Marks a paragraph to quote, or changes its comment. */
    suspend fun savePassage(sentenciaId: Long, page: Int, paragraph: Int, quote: String, comment: String) {
        val existing = dao.getPassages(sentenciaId).firstOrNull { it.page == page && it.paragraph == paragraph }
        dao.upsertPassage(
            existing?.copy(comment = comment.trim())
                ?: SentenciaPassageEntity(
                    sentenciaId = sentenciaId,
                    page = page,
                    paragraph = paragraph,
                    quote = quote,
                    comment = comment.trim(),
                    createdAt = now(),
                ),
        )
    }

    suspend fun deletePassage(id: Long) = dao.deletePassage(id)

    /**
     * Those of [all] that have every word of [input]: in what's known about
     * them and the user's own words, or together on a page of the text.
     */
    suspend fun search(all: List<SavedSentencia>, input: String): List<SentenciaMatch> {
        val match = FtsQuery.from(input) ?: return all.map { SentenciaMatch(it, emptyList()) }
        val hits = dao.search(match, SnippetMarkers.START, SnippetMarkers.END, MAX_HITS).groupBy { it.sentenciaId }
        return all.mapNotNull { saved ->
            val pages = hits[saved.sentencia.id].orEmpty()
            if (pages.isNotEmpty() || SearchText.matches(saved.described(), input)) SentenciaMatch(saved, pages) else null
        }
    }

    private fun SavedSentencia.described(): String = with(sentencia) {
        (listOf(expediente, organoName, tipoAsunto, materia, tema, sintesis, note, neun) + tags + passages.map { it.comment }).joinToString(" ")
    }

    companion object {
        /** Between the paragraphs of [SentenciaPageEntity.text]. */
        const val PARAGRAPH_BREAK = "\n\n"
        private const val MAX_HITS = 500

        fun paragraphs(page: SentenciaPageEntity): List<String> = page.text.split(PARAGRAPH_BREAK)
    }
}
