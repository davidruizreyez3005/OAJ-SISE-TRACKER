package mx.sisetracker.core

import java.time.LocalDate
import java.util.zip.ZipInputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.parser.Parser

/** One row of the official file's "sintesis_acuerdos" sheet. It has no orden, the acuerdo's key on the case page. */
data class AcuerdoOficial(
    val fechaAuto: LocalDate,
    val fechaPublicacion: LocalDate?,
    val tipoCuaderno: String,
    /** The whole síntesis, although its column is called "Resumen". */
    val sintesis: String,
)

/**
 * The Excel file the "Buscador de Sentencias" gives for a case ("Exportar
 * captura"): its sheets are registro_informacion (every party's captura),
 * sintesis_acuerdos, listado_resoluciones and asuntos_relacionados.
 */
object ExpedienteOficial {
    private const val SHEET = "sintesis_acuerdos"
    private const val COLUMNS = 5

    /** Every acuerdo in the file; empty if it isn't one of these files or its format changed. */
    fun acuerdos(xlsx: ByteArray): List<AcuerdoOficial> {
        val parts = parts(xlsx)
        val sheetId = parts["xl/workbook.xml"]?.getElementsByTag("sheet")?.firstOrNull { it.attr("name") == SHEET }?.attr("r:id")
        val target = parts["xl/_rels/workbook.xml.rels"]?.getElementsByTag("Relationship")
            ?.firstOrNull { it.attr("Id") == sheetId }?.attr("Target")
            ?: return emptyList()
        val sheet = parts["xl/" + target.removePrefix("/").removePrefix("xl/")] ?: return emptyList()
        return sheet.getElementsByTag("row").drop(1).mapNotNull { row ->
            // The text is inside each cell ("inlineStr"), with no shared table.
            val cells = row.getElementsByTag("c").associate { cell ->
                cell.attr("r").takeWhile(Char::isLetter) to cell.getElementsByTag("t").joinToString("") { it.wholeText() }
            }
            if (cells.size < COLUMNS) return@mapNotNull null
            try {
                AcuerdoOficial(
                    fechaAuto = SiseDates.parseGrid(cells["B"].orEmpty().trim()),
                    fechaPublicacion = SiseDates.parseGridOrNull(cells["D"].orEmpty()),
                    tipoCuaderno = SiseText.normalizeSpace(cells["C"].orEmpty()),
                    sintesis = cells["E"].orEmpty().replace("\r\n", "\n").trimEnd(),
                ).takeIf { it.sintesis.isNotBlank() }
            } catch (e: SiseParseException) {
                null
            }
        }
    }

    /**
     * The síntesis of the acuerdo of [fechaAuto] whose truncated résumé is
     * [resumen]: the one that starts with it. Null when none does, or when
     * several different ones do, rather than guess.
     */
    fun sintesisFor(fechaAuto: LocalDate, resumen: String, acuerdos: List<AcuerdoOficial>): String? {
        return acuerdos.filter { isSame(it, fechaAuto, resumen) }
            .map { it.sintesis }
            .distinct()
            .singleOrNull()
    }

    /**
     * Whether [official] is the acuerdo the case page lists with this auto
     * date and résumé. The page leaves some out: for 1183/2025 it lists 28,
     * and the official file has those and 6 more, all summonses to a defender
     * ("***Citatorio defensor…***").
     */
    fun isSame(official: AcuerdoOficial, fechaAuto: LocalDate, resumen: String): Boolean {
        if (official.fechaAuto != fechaAuto) return false
        val text = SiseText.normalizeSpace(official.sintesis)
        return if (Resumen.isTruncated(resumen)) {
            text.startsWith(SiseText.normalizeSpace(resumen.removeSuffix(Resumen.TRUNCATION_SUFFIX)))
        } else {
            text == SiseText.normalizeSpace(resumen)
        }
    }

    private fun parts(xlsx: ByteArray): Map<String, Document> = ZipInputStream(xlsx.inputStream()).use { zip ->
        generateSequence { zip.nextEntry }
            .filter { it.name.endsWith(".xml") || it.name.endsWith(".rels") }
            .associate { it.name to Jsoup.parse(zip.readBytes().toString(Charsets.UTF_8), "", Parser.xmlParser()) }
    }
}
