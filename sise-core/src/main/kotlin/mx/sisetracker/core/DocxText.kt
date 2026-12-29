package mx.sisetracker.core

import java.io.InputStream
import java.util.zip.ZipInputStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/** The paragraphs of a Word document (.docx). It has no pages: Word lays them out when it opens. */
object DocxText {
    private const val BODY = "word/document.xml"

    /** Empty when it has no text, or isn't a .docx. */
    fun paragraphs(input: InputStream): List<String> {
        val xml = ZipInputStream(input).use { zip ->
            generateSequence { zip.nextEntry }.firstOrNull { it.name == BODY }?.let { zip.readBytes().toString(Charsets.UTF_8) }
        } ?: return emptyList()
        return Jsoup.parse(xml, "", Parser.xmlParser()).getElementsByTag("w:p")
            .map { SiseText.normalizeSpace(text(it)) }
            .filter { it.isNotEmpty() }
    }

    private fun text(paragraph: Element): String = buildString {
        for (run in paragraph.getAllElements()) {
            when (run.tagName()) {
                "w:t" -> append(run.wholeText())
                "w:tab", "w:br" -> append(' ')
            }
        }
    }
}
