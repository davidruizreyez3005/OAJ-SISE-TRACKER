package mx.sisetracker.data.download

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import mx.sisetracker.core.Resumen
import mx.sisetracker.core.SiseUrls
import mx.sisetracker.data.cases.CaseRepository
import mx.sisetracker.data.db.AcuerdoEntity
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.net.PortalError
import mx.sisetracker.data.net.PortalResult
import mx.sisetracker.data.net.SiseClient
import mx.sisetracker.data.net.portalCall

/** Requests done out of those the download needs. */
data class DownloadProgress(val done: Int, val total: Int)

/** A finished file, waiting in the app's cache to be handed to the user. */
data class DownloadedFile(val file: File, val mimeType: String)

sealed interface DownloadOutcome {
    /** The case PDF first, then the documents. [missing] counts the síntesis and documents it couldn't get. */
    data class Ready(val case: CaseEntity, val files: List<DownloadedFile>, val missing: Int) : DownloadOutcome

    /** The time ran out; síntesis read so far are stored, so running again goes on from there. */
    data object OutOfTime : DownloadOutcome

    data object NotSaved : DownloadOutcome
}

/**
 * "Descargar expediente completo": one saved case as files, only when the
 * user asks (hard rules 3 and 6). It re-reads the case page, gets the full
 * síntesis of each published acuerdo that isn't stored yet and the public
 * version of each resolución's document, one request at a time through the
 * polite queue, then writes the case's PDF. What the portal doesn't give is
 * marked in the PDF instead of failing the whole download.
 */
class CaseDownloader(
    private val cases: CaseRepository,
    private val client: SiseClient,
    private val pdf: CasePdf,
    private val dir: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** [resumed]: a previous run already re-read the case page. */
    suspend fun download(neun: String, resumed: Boolean, onProgress: suspend (DownloadProgress) -> Unit): DownloadOutcome {
        val deadline = now() + BUDGET_MILLIS
        var failuresInARow = 0
        var offline = false
        fun note(result: PortalResult<*>) {
            failuresInARow = if (result is PortalResult.Failed) failuresInARow + 1 else 0
            if (result is PortalResult.Failed && result.error in OFFLINE_ERRORS) offline = true
        }
        // Requests that can't work, or would only add to an overloaded portal, aren't made.
        fun givenUp() = offline || failuresInARow >= MAX_FAILURES_IN_A_ROW

        if (cases.observeCase(neun).first() == null) return DownloadOutcome.NotSaved
        if (!resumed) {
            onProgress(DownloadProgress(0, 1))
            // If this fails, what's stored is still worth downloading; the PDF says when it was read.
            note(portalCall { cases.refresh(neun) })
        }
        val case = cases.observeCase(neun).first() ?: return DownloadOutcome.NotSaved

        val acuerdos = cases.observeAcuerdos(neun).first().sortedBy { it.orden }
        val resoluciones = cases.observeResoluciones(neun).first()
        val toFetch = acuerdos.count { it.needsSintesis() }
        val total = 1 + toFetch + resoluciones.count { it.archivoUrl != null }
        var done = 1
        onProgress(DownloadProgress(done, total))

        for (acuerdo in acuerdos.filter { it.needsSintesis() }) {
            if (givenUp()) break
            if (now() >= deadline) return DownloadOutcome.OutOfTime
            note(portalCall { cases.sintesis(neun, acuerdo.orden) })
            onProgress(DownloadProgress(++done, total))
        }

        val folder = File(dir, "case-$neun")
        withContext(Dispatchers.IO) {
            folder.deleteRecursively()
            folder.mkdirs()
        }
        val name = case.expediente.replace(UNSAFE, "-")
        val documents = resoluciones.mapIndexed { index, resolucion ->
            val url = resolucion.archivoUrl?.let(SiseUrls::secureDocument)
            var saved: DownloadedFile? = null
            if (url != null && !givenUp()) {
                val number = if (resoluciones.size > 1) " (${index + 1})" else ""
                val raw = File(folder, "document-$index")
                val result = portalCall { client.getDocument(url, raw) }
                note(result)
                val type = (result as? PortalResult.Ok)?.let { withContext(Dispatchers.IO) { DocumentType.of(raw) } }
                if (type != null) {
                    val file = File(folder, "$name resolución ${resolucion.fechaIngreso}$number.${type.extension}")
                    if (withContext(Dispatchers.IO) { raw.renameTo(file) }) saved = DownloadedFile(file, type.mimeType)
                }
            }
            if (resolucion.archivoUrl != null) onProgress(DownloadProgress(++done, total))
            ResolucionFile(resolucion, saved?.file?.name) to saved
        }

        val texts = cases.observeAcuerdos(neun).first().sortedBy { it.orden }
            .map { AcuerdoText(it, it.sintesis ?: it.resumen, complete = !it.needsSintesis()) }
        val contents = CaseContents(
            case = case,
            acuerdos = texts,
            resoluciones = documents.map { it.first },
            relacionados = cases.observeRelacionados(neun).first(),
            captura = cases.observeCaptura(neun).first(),
            official = cases.observeOfficialAcuerdos(neun).first(),
        )
        val main = File(folder, "$name expediente completo.pdf")
        withContext(Dispatchers.Default) { pdf.write(contents, main) }
        val missing = texts.count { !it.complete } + documents.count { (item, _) -> item.resolucion.archivoUrl != null && item.fileName == null }
        return DownloadOutcome.Ready(case, listOf(DownloadedFile(main, DocumentType.PDF.mimeType)) + documents.mapNotNull { it.second }, missing)
    }

    /** Only the cut résumé is stored, and the portal has the rest (unpublished acuerdos have no síntesis page). */
    private fun AcuerdoEntity.needsSintesis(): Boolean =
        sintesis == null && Resumen.isTruncated(resumen) && fechaPublicacion != null

    companion object {
        /** WorkManager stops a job after 10 minutes. */
        const val BUDGET_MILLIS = 7 * 60_000L
        const val MAX_FAILURES_IN_A_ROW = 2
        private val OFFLINE_ERRORS = setOf(PortalError.NETWORK, PortalError.SECURE_CONNECTION)
        private val UNSAFE = Regex("[^\\p{L}\\p{N}._ -]")
    }
}

/** What a resolución's link returned, by its first bytes; anything else (an error page) isn't a document. */
enum class DocumentType(val extension: String, val mimeType: String, private vararg val magic: Int) {
    PDF("pdf", "application/pdf", 0x25, 0x50, 0x44, 0x46),
    DOC("doc", "application/msword", 0xD0, 0xCF, 0x11, 0xE0),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", 0x50, 0x4B, 0x03, 0x04),
    ;

    companion object {
        fun of(file: File): DocumentType? {
            val start = ByteArray(4)
            val read = file.inputStream().use { it.read(start) }
            if (read < start.size) return null
            return entries.firstOrNull { type -> type.magic.indices.all { type.magic[it].toByte() == start[it] } }
        }
    }
}
