package mx.sisetracker.core

import kotlin.math.abs
import kotlin.math.roundToInt

/** One horizontal line of a PDF page, with where it is on the page (points, y downwards). */
data class PdfLine(val text: String, val left: Float, val right: Float, val y: Float)

/**
 * Turns the lines of a sentencia's PDF into paragraphs to read, search and
 * quote. What isn't the ruling is left out: the running header and footer,
 * the page number, the "PJF - Versión Pública" stamp and the electronic
 * signature's codes. The words themselves are never changed.
 */
object SentenciaText {
    private const val MIN_REPEATS = 3
    private const val INDENT = 8f
    private const val SHORT_LINE = 0.12f
    private const val WIDE_GAP = 1.6f

    private const val PARAGRAPH_ENDS = ".:;?!»”\")*"

    private val digits = Regex("\\d+")
    private val noise = listOf(
        Regex("PJF\\s*-\\s*Versi[oó]n P[uú]blica", RegexOption.IGNORE_CASE),
        // The signature's certificate number and time.
        Regex("[0-9a-f]{24,}", RegexOption.IGNORE_CASE),
        Regex("\\d{2}/\\d{2}/\\d{2,4} \\d{2}:\\d{2}:\\d{2}"),
    )

    /** Only as a page's first or last line: elsewhere a lone number is part of the text ("página⏎15"). */
    private val pageNumber =
        Regex("(?:p[aá]gina\\s*)?-?\\s*\\d{1,4}\\s*-?(?:\\s*(?:de|/)\\s*\\d{1,4})?", RegexOption.IGNORE_CASE)

    /** The paragraphs of each page, in order; a page with no text gives an empty list. */
    fun paragraphs(pages: List<List<PdfLine>>): List<List<String>> {
        val clean = pages.map { lines ->
            lines.map { it.copy(text = SiseText.normalizeSpace(it.text.replace("\u00AD", ""))) }
                .filter { line -> line.text.isNotEmpty() && noise.none { it.matches(line.text) } }
        }
        val pagesWith = HashMap<String, Int>()
        clean.forEach { lines -> lines.mapTo(HashSet()) { key(it.text) }.forEach { pagesWith.merge(it, 1, Int::plus) } }
        // On at least half of the pages: a header or a footer.
        val repeats = maxOf(MIN_REPEATS, (pages.size + 1) / 2)
        return clean.map { lines -> join(withoutPageNumber(lines.filter { (pagesWith[key(it.text)] ?: 0) < repeats || isLoneNumber(it) })) }
    }

    /** Looks the same on every page once its digits are ignored, so it's judged by its place instead. */
    private fun isLoneNumber(line: PdfLine) = pageNumber.matches(line.text)

    private fun withoutPageNumber(lines: List<PdfLine>): List<PdfLine> {
        val rest = if (lines.isNotEmpty() && isLoneNumber(lines.first())) lines.drop(1) else lines
        return if (rest.isNotEmpty() && isLoneNumber(rest.last())) rest.dropLast(1) else rest
    }

    /** Headers differ only in their numbers ("Página 3", "Página 4"). */
    private fun key(text: String): String = text.replace(digits, "#")

    private fun join(lines: List<PdfLine>): List<String> {
        if (lines.isEmpty()) return emptyList()
        val rightEdge = lines.maxOf { it.right }
        val width = rightEdge - lines.minOf { it.left }
        // The leftmost edge that more than one line shares.
        val edges = lines.groupingBy { it.left.roundToInt() }.eachCount()
        val margin = (edges.filterValues { it > 1 }.keys.minOrNull() ?: edges.keys.min()).toFloat()
        val gaps = lines.zipWithNext { a, b -> b.y - a.y }.filter { it > 0 }.sorted()
        val usualGap = if (gaps.isEmpty()) 0f else gaps[gaps.size / 2]

        val paragraphs = mutableListOf<StringBuilder>()
        // Lines in a row with the same left edge as the last one, in this paragraph.
        var aligned = 0
        lines.forEachIndexed { index, line ->
            val previous = lines.getOrNull(index - 1)
            val starts = previous == null ||
                line.y - previous.y > usualGap * WIDE_GAP ||
                // A paragraph's last line. One that stops short with no punctuation is only ragged.
                (previous.right < rightEdge - width * SHORT_LINE && (previous.text.last() in PARAGRAPH_ENDS || isLoneNumber(previous))) ||
                line.left > previous.left + INDENT ||
                // Two one-line paragraphs in a row, both with a first line's indent.
                (aligned == 1 && previous.text.last() in PARAGRAPH_ENDS && line.left > margin + INDENT && previous.left > margin + INDENT) ||
                // Back to the margin: after a quoted block, not after a first line's indent.
                (line.left < previous.left - INDENT && aligned >= 2)
            if (starts) {
                paragraphs += StringBuilder(line.text)
                aligned = 1
            } else {
                val current = paragraphs.last()
                if (!current.endsWith("-")) current.append(' ')
                current.append(line.text)
                aligned = if (abs(line.left - previous.left) <= INDENT) aligned + 1 else 1
            }
        }
        return paragraphs.map { it.toString() }
    }
}
