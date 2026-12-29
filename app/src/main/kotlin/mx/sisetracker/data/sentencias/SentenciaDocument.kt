package mx.sisetracker.data.sentencias

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import mx.sisetracker.core.DocxText
import mx.sisetracker.core.PdfLine
import mx.sisetracker.core.SentenciaText
import mx.sisetracker.data.download.DocumentType

/**
 * A document's text: its paragraphs page by page, or all in one when the
 * format has no pages ([paged] false, Word).
 */
data class DocumentText(val pages: List<List<String>>, val paged: Boolean) {
    val isEmpty: Boolean get() = pages.all { it.isEmpty() }
}

/** Reads a saved sentencia's text, on the phone. */
class SentenciaDocument(private val context: Context) {

    /** Null when it can't be read: a scan with no text, an old .doc, a damaged file. The file is still kept. */
    suspend fun read(file: File, type: DocumentType): DocumentText? = withContext(Dispatchers.Default) {
        try {
            when (type) {
                DocumentType.PDF -> pdf(file) { ensureActive() }
                DocumentType.DOCX -> DocumentText(listOf(file.inputStream().use(DocxText::paragraphs)), paged = false)
                DocumentType.DOC -> null
            }?.takeUnless { it.isEmpty }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // PDFBox answers some damaged files with unchecked exceptions, not only IOException.
            null
        }
    }

    private fun pdf(file: File, checkActive: () -> Unit): DocumentText {
        // Its fonts and character maps come in the app's assets.
        if (!PDFBoxResourceLoader.isReady()) PDFBoxResourceLoader.init(context.applicationContext)
        return PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly().setTempDir(context.cacheDir)).use { document ->
            val pages = (1..document.numberOfPages).map { number ->
                checkActive()
                LineStripper().read(document, number)
            }
            DocumentText(SentenciaText.paragraphs(pages), paged = true)
        }
    }

    /** Collects one page's horizontal lines; the signature strip on the margin and the stamp are turned. */
    private class LineStripper : PDFTextStripper() {
        private val lines = mutableListOf<PdfLine>()
        private val text = StringBuilder()
        private var left = 0f
        private var right = 0f
        private var y = 0f

        init {
            sortByPosition = true
        }

        fun read(document: PDDocument, page: Int): List<PdfLine> {
            startPage = page
            endPage = page
            getText(document)
            endLine()
            return lines
        }

        override fun processTextPosition(position: TextPosition) {
            if (position.dir == 0f) super.processTextPosition(position)
        }

        override fun writeString(string: String, positions: List<TextPosition>) {
            val first = positions.firstOrNull() ?: return
            val last = positions.last()
            if (text.isEmpty()) {
                left = first.xDirAdj
                y = first.yDirAdj
            }
            right = last.xDirAdj + last.widthDirAdj
            text.append(string)
        }

        override fun writeWordSeparator() {
            text.append(' ')
        }

        override fun writeLineSeparator() = endLine()

        private fun endLine() {
            if (text.isNotBlank()) lines += PdfLine(text.toString(), left, right, y)
            text.clear()
        }
    }
}
