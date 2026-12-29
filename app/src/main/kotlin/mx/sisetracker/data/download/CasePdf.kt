package mx.sisetracker.data.download

import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withTranslation
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import mx.sisetracker.R
import mx.sisetracker.core.OrganoTitle
import mx.sisetracker.core.SiseDates
import mx.sisetracker.data.db.AcuerdoEntity
import mx.sisetracker.data.db.AsuntoRelacionadoEntity
import mx.sisetracker.data.db.CapturaEntryEntity
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.db.OfficialAcuerdoEntity
import mx.sisetracker.data.db.ResolucionEntity

/** An acuerdo with its text: [complete] is false when only the cut résumé could be had. */
data class AcuerdoText(val acuerdo: AcuerdoEntity, val text: String, val complete: Boolean)

/** A resolución and the name its document was saved under; null if there's none or it couldn't be downloaded. */
data class ResolucionFile(val resolucion: ResolucionEntity, val fileName: String?)

/** Where the official file's acuerdos start, among the pages by orden (which starts at 1). */
private const val OFFICIAL = -1

/** Everything the app has on one case, for its PDF. The user's own label and note aren't part of it. */
data class CaseContents(
    val case: CaseEntity,
    val acuerdos: List<AcuerdoText>,
    val resoluciones: List<ResolucionFile>,
    val relacionados: List<AsuntoRelacionadoEntity>,
    val captura: List<CapturaEntryEntity>,
    /** Those only the official file has. */
    val official: List<OfficialAcuerdoEntity> = emptyList(),
)

/** Pages to draw on, one at a time. */
interface PagedDocument : Closeable {
    fun startPage(number: Int, width: Int, height: Int): Canvas

    fun finishPage()

    fun writeTo(out: OutputStream)
}

/** Android's own PDF writer. */
class PdfPages : PagedDocument {
    private val document = PdfDocument()
    private var page: PdfDocument.Page? = null

    override fun startPage(number: Int, width: Int, height: Int): Canvas =
        document.startPage(PdfDocument.PageInfo.Builder(width, height, number).create()).also { page = it }.canvas

    override fun finishPage() {
        page?.let(document::finishPage)
        page = null
    }

    override fun writeTo(out: OutputStream) = document.writeTo(out)

    override fun close() = document.close()
}

/**
 * The case as one PDF, letter size: general data, "Captura de Información",
 * resoluciones, related cases and an index of acuerdos, then each acuerdo
 * from the oldest on, starting on its own page with its full síntesis.
 */
class CasePdf(private val res: Resources, private val newDocument: () -> PagedDocument = ::PdfPages) {

    /** Writes [contents] to [file]; returns the number of pages. */
    fun write(contents: CaseContents, file: File): Int {
        // The index comes before the pages it points to, so lay it all out
        // once to learn them. Page numbers don't change where anything goes.
        val draft = Pages(contents, emptyMap())
        val pages = try {
            draft.layOut()
            draft.acuerdoPages.toMap()
        } finally {
            draft.document.close()
        }
        val final = Pages(contents, pages)
        try {
            final.layOut()
            file.outputStream().buffered().use(final.document::writeTo)
            return final.pageNumber
        } finally {
            final.document.close()
        }
    }

    private inner class Pages(private val contents: CaseContents, private val index: Map<Int, Int>) {
        val document = newDocument()
        val acuerdoPages = mutableMapOf<Int, Int>()
        var pageNumber = 0
            private set
        private var page: Canvas? = null
        private var y = 0f

        private val title = paint(18f, GUINDA, Typeface.SERIF, bold = true)
        private val heading = paint(13f, GUINDA, Typeface.SERIF, bold = true)
        private val label = paint(8.5f, GRAY, Typeface.SANS_SERIF)
        private val body = paint(10.5f, Color.BLACK, Typeface.SERIF)
        private val strong = paint(10.5f, Color.BLACK, Typeface.SERIF, bold = true)
        private val warning = paint(9.5f, WARNING, Typeface.SANS_SERIF)
        private val footer = paint(8f, GRAY, Typeface.SANS_SERIF)
        private val rule = Paint().apply { color = GOLD; strokeWidth = 1.5f }

        fun layOut() {
            val case = contents.case
            newPage()
            text(res.getString(R.string.pdf_title, case.expediente), title, after = 4f)
            text(case.tipoAsuntoName, strong, after = 2f)
            text(case.organoName, body, after = 6f)
            canvas().drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, rule)
            y += 10f

            field(R.string.pdf_neun, case.neun)
            if (case.noControlOcc.isNotEmpty()) field(R.string.pdf_occ, case.noControlOcc)
            field(R.string.pdf_checked, time(case.lastCheckedAt))
            field(R.string.pdf_link, case.caseUrl)
            text(res.getString(R.string.pdf_disclaimer), label, before = 4f, after = 4f)
            if (contents.acuerdos.any { !it.complete }) text(res.getString(R.string.pdf_incomplete), warning, after = 4f)

            section(R.string.pdf_resoluciones)
            if (contents.resoluciones.isEmpty()) text(res.getString(R.string.case_no_resoluciones), body, after = 4f)
            contents.resoluciones.forEach { (resolucion, fileName) ->
                text(SiseDates.formatSpan(resolucion.fechaIngreso), strong, before = 2f, after = 1f)
                text(resolucion.tema, body, after = 1f)
                when {
                    fileName != null -> text(res.getString(R.string.pdf_document, fileName), label, after = 4f)
                    resolucion.archivoUrl != null -> text(res.getString(R.string.pdf_document_missing, resolucion.archivoUrl), warning, after = 4f)
                }
            }

            section(R.string.pdf_relacionados)
            if (contents.relacionados.isEmpty()) text(res.getString(R.string.case_no_relacionados), body, after = 4f)
            contents.relacionados.forEach {
                text("${it.expediente} · ${OrganoTitle.tipoAsunto(it.organo)}", strong, before = 2f, after = 1f)
                text("${OrganoTitle.organo(it.organo)} · ${SiseDates.formatSpan(it.fechaRelacion)}", body, after = 4f)
            }

            if (contents.captura.isNotEmpty()) {
                section(R.string.pdf_captura)
                contents.captura.groupBy { it.section }.forEach { (name, entries) ->
                    text(name, strong, before = 6f, after = 3f)
                    var group = entries.first().group
                    entries.forEach { entry ->
                        if (entry.group != group) y += 6f
                        group = entry.group
                        text(entry.label, label, after = 0f)
                        text(entry.value.ifEmpty { "—" }, body, after = 3f)
                    }
                }
            }

            section(R.string.pdf_index)
            if (contents.acuerdos.isEmpty()) text(res.getString(R.string.case_no_acuerdos), body)
            contents.acuerdos.forEach { (acuerdo) ->
                val line = res.getString(R.string.pdf_index_line, acuerdo.numero, SiseDates.formatSpan(acuerdo.fechaAuto), acuerdo.tipoCuaderno)
                indexLine(line, index[acuerdo.orden])
            }

            if (contents.official.isNotEmpty()) indexLine(res.getString(R.string.case_official_title), index[OFFICIAL])

            contents.acuerdos.forEach { (acuerdo, sintesis, complete) ->
                newPage()
                acuerdoPages[acuerdo.orden] = pageNumber
                text(res.getString(R.string.acuerdo_numero, acuerdo.numero), title, after = 4f)
                val published = acuerdo.fechaPublicacion
                val dates = listOf(
                    res.getString(R.string.acuerdo_chip_auto, SiseDates.formatSpan(acuerdo.fechaAuto)),
                    if (published != null) {
                        res.getString(R.string.acuerdo_chip_publicado, SiseDates.formatSpan(published))
                    } else {
                        res.getString(R.string.acuerdo_chip_sin_publicar)
                    },
                    acuerdo.tipoCuaderno,
                )
                text(dates.joinToString(" · "), label, after = 8f)
                if (!complete) text(res.getString(R.string.pdf_acuerdo_incomplete), warning, after = 6f)
                text(sintesis, body)
            }

            contents.official.forEachIndexed { index, acuerdo ->
                if (index == 0) {
                    newPage()
                    acuerdoPages[OFFICIAL] = pageNumber
                    text(res.getString(R.string.case_official_title), title, after = 4f)
                    text(res.getString(R.string.pdf_official_source), label, after = 4f)
                }
                val dates = listOfNotNull(
                    res.getString(R.string.acuerdo_chip_auto, SiseDates.formatSpan(acuerdo.fechaAuto)),
                    acuerdo.fechaPublicacion?.let { res.getString(R.string.acuerdo_chip_publicado, SiseDates.formatSpan(it)) },
                    acuerdo.tipoCuaderno,
                )
                text(dates.joinToString(" · "), heading, before = 14f, after = 5f)
                text(acuerdo.sintesis, body)
            }
            endPage()
        }

        private fun indexLine(line: String, page: Int?) {
            val pageText = page?.toString().orEmpty()
            val top = text(line, body, after = 2f, width = CONTENT_WIDTH - 40f)
            canvas().drawText(pageText, PAGE_WIDTH - MARGIN - body.measureText(pageText), top - body.ascent(), body)
        }

        private fun section(title: Int) = text(res.getString(title), heading, before = 14f, after = 5f)

        private fun field(name: Int, value: String) {
            text(res.getString(name), label, after = 0f)
            text(value, body, after = 4f)
        }

        /** Draws [content] from the current position, going on to new pages by whole lines; returns where it started. */
        private fun text(content: String, paint: TextPaint, before: Float = 0f, after: Float = 0f, width: Float = CONTENT_WIDTH): Float {
            y += before
            val layout = StaticLayout.Builder.obtain(content, 0, content.length, paint, width.toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(1.5f, 1f)
                .setIncludePad(false)
                .build()
            // Headings stay with the line after them.
            val needed = layout.getLineBottom(0) + if (paint === heading || paint === strong) 30f else 0f
            if (y + needed > BOTTOM) newPage()
            var startedAt = y
            var line = 0
            while (line < layout.lineCount) {
                val top = layout.getLineTop(line)
                var last = line
                while (last + 1 < layout.lineCount && y + layout.getLineBottom(last + 1) - top <= BOTTOM) last++
                if (y + layout.getLineBottom(last) - top > BOTTOM && y > MARGIN) {
                    newPage()
                    if (line == 0) startedAt = y
                    continue
                }
                val height = layout.getLineBottom(last) - top
                canvas().withTranslation(MARGIN, y - top) {
                    clipRect(0f, top.toFloat(), width, (top + height).toFloat())
                    layout.draw(this)
                }
                y += height
                line = last + 1
            }
            y += after
            return startedAt
        }

        private fun canvas(): Canvas = checkNotNull(page) { "No page open" }

        private fun newPage() {
            endPage()
            pageNumber++
            page = document.startPage(pageNumber, PAGE_WIDTH.toInt(), PAGE_HEIGHT.toInt())
            y = MARGIN
        }

        private fun endPage() {
            val canvas = page ?: return
            val case = contents.case
            val number = res.getString(R.string.pdf_page, pageNumber)
            canvas.drawText(res.getString(R.string.pdf_footer, case.expediente, case.neun), MARGIN, PAGE_HEIGHT - 30f, footer)
            canvas.drawText(number, PAGE_WIDTH - MARGIN - footer.measureText(number), PAGE_HEIGHT - 30f, footer)
            document.finishPage()
            page = null
        }
    }

    private fun paint(size: Float, color: Int, typeface: Typeface, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        this.typeface = if (bold) Typeface.create(typeface, Typeface.BOLD) else typeface
    }

    private fun time(epochMillis: Long): String =
        Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))

    private companion object {
        /** US letter, in points: what Mexican courts use. */
        const val PAGE_WIDTH = 612f
        const val PAGE_HEIGHT = 792f
        const val MARGIN = 54f
        const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN
        const val BOTTOM = PAGE_HEIGHT - MARGIN
        val GUINDA = Color.rgb(0x69, 0x1C, 0x32)
        val GOLD = Color.rgb(0xBC, 0x95, 0x5C)
        val GRAY = Color.rgb(0x53, 0x44, 0x48)
        val WARNING = Color.rgb(0xB3, 0x12, 0x17)
    }
}
