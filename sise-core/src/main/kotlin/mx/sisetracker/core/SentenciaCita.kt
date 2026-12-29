package mx.sisetracker.core

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How a sentencia is identified in a brief: órgano, asunto, expediente and
 * date, only from what the portal shows. E.g. "Juzgado Sexto de Distrito en
 * Materia Penal en la Ciudad de México, amparo indirecto 1183/2025,
 * sentencia de 12 de junio de 2026".
 */
object SentenciaCita {
    private val longDate = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' uuuu", Locale.forLanguageTag("es-MX"))

    fun reference(organo: String, tipoAsunto: String, expediente: String, fecha: LocalDate?): String {
        val asunto = listOf(tipoAsunto.trim().trimEnd('.').lowercase(), expediente)
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        val sentencia = fecha?.let { "sentencia de ${longDate.format(it)}" }
        return listOfNotNull(organo.trim().trimEnd('.'), asunto, sentencia).filter { it.isNotEmpty() }.joinToString(", ")
    }

    /** [quote] word for word, then where it is; [page] is the public version's. */
    fun quote(quote: String, reference: String, page: Int?): String {
        val where = if (page == null) reference else "$reference, p. $page de la versión pública"
        return "«$quote» ($where)."
    }
}
