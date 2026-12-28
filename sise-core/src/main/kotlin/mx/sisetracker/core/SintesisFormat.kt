package mx.sisetracker.core

/** Presentation hints for síntesis text. The text itself is always shown as published. */
object SintesisFormat {
    private const val MAX_HEADING_LENGTH = 80

    /** "Ciudad de México, treinta y uno de agosto de dos mil veintiséis." alone on its line. */
    private val placeAndDate = Regex(
        "^[^,\\n]{3,60}, (?:a )?[\\p{L} ]{3,40} de (?:enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|octubre|" +
            "noviembre|diciembre) de(?:l)? dos mil[\\p{L} ]{0,40}\\.?$",
        RegexOption.IGNORE_CASE,
    )

    /**
     * What a list row shows of a résumé: the text without its first line when
     * that's only the place and date, which the row already shows, and with
     * no blank lines. The acuerdo itself always shows the text whole.
     */
    fun preview(resumen: String): String {
        val lines = resumen.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val rest = if (lines.size > 1 && placeAndDate.matches(lines.first())) lines.drop(1) else lines
        return rest.joinToString("\n")
    }

    /** How long [preview]'s title is: a short first line with no final period, over more text ("Recurso de revisión"). 0 if none. */
    fun titleLength(preview: String): Int {
        val end = preview.indexOf('\n')
        val hasTitle = end in 1..MAX_HEADING_LENGTH && preview[end - 1] !in ".,;:"
        return if (hasTitle) end else 0
    }

    /**
     * Short ALL-CAPS lines are section headings in long síntesis
     * (`SUSPENSIÓN DE PLANO`, `HABILITACIÓN.`). Long all-caps lines are quoted
     * tesis titles, not headings, and lines without letters (`[.]`) aren't
     * either.
     */
    fun isHeading(line: String): Boolean {
        val text = line.trim()
        if (text.length > MAX_HEADING_LENGTH) return false
        val letters = text.filter { it.isLetter() }
        return letters.length >= 3 && letters.all { it.isUpperCase() }
    }
}
