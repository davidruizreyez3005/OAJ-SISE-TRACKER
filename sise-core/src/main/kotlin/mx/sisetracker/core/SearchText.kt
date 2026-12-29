package mx.sisetracker.core

import java.text.Normalizer

/** Text matching for the app's filters: accent- and case-insensitive. */
object SearchText {
    private val marks = Regex("\\p{Mn}+")

    /** "Juzgado Sexto … México" → "juzgado sexto … mexico". */
    fun fold(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(marks, "")
            .lowercase()
            .let(SiseText::normalizeSpace)

    /**
     * The same name, compared exactly apart from whitespace runs: for matching
     * a name shown in one place of the portal against another (e.g. a related
     * case's órgano against a known órgano).
     */
    fun sameName(a: String, b: String): Boolean =
        SiseText.normalizeSpace(a) == SiseText.normalizeSpace(b)

    /** Whether every word of [query] appears in [text], ignoring accents and case. */
    fun matches(text: String, query: String): Boolean {
        val haystack = fold(text)
        return fold(query).split(' ').filter { it.isNotEmpty() }.all { it in haystack }
    }

    /** Marks too: PDFs often have an accent as a character of its own. */
    private val word = Regex("[\\p{L}\\p{N}\\p{M}]+")

    /** The words of [query] the full-text search looks for (see [FtsQuery]), folded. */
    fun words(query: String): List<String> =
        word.findAll(query).map { fold(it.value) }.filter { it.length >= 2 }.distinct().toList()

    /** Where words of [text] start with any of [words], to highlight them: the same matching as the full-text search. */
    fun ranges(text: String, words: List<String>): List<IntRange> {
        if (words.isEmpty()) return emptyList()
        return word.findAll(text).mapNotNull { found ->
            val folded = fold(found.value)
            val longest = words.filter { folded.startsWith(it) }.maxOfOrNull { it.length } ?: return@mapNotNull null
            // An accented letter written as two characters folds to one: then the whole word is marked.
            if (folded.length == found.value.length) found.range.first until found.range.first + longest else found.range
        }.toList()
    }
}

/** Expediente numbers have always been `n/yyyy` so far; other shapes only get a warning. */
object ExpedienteFormat {
    private val usual = Regex("^\\d+/\\d{4}$")
    private val numberAndYear = Regex("^(\\d{1,9})/(\\d{4})")

    fun isUsual(expediente: String): Boolean = usual.matches(expediente.trim())

    private data class Key(val year: Int, val number: Int)

    private fun key(expediente: String): Key? =
        numberAndYear.find(expediente.trim())?.destructured?.let { (number, year) -> Key(year.toInt(), number.toInt()) }

    /**
     * Orders expedientes by year, then number ("9/2025", "10/2025",
     * "1/2026"); other shapes go last, alphabetically.
     */
    val order: Comparator<String> =
        compareBy<String, Key?>(nullsLast(compareBy<Key>({ it.year }, { it.number }))) { key(it) }.thenBy { it.trim() }
}
