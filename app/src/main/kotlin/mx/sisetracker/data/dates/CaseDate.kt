package mx.sisetracker.data.dates

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import mx.sisetracker.core.Audiencia
import mx.sisetracker.core.Audiencias
import mx.sisetracker.core.CapturaEntry
import mx.sisetracker.core.TipoAudiencia
import mx.sisetracker.data.db.OwnDateEntity

/** What a date is. Stored by name (`case_dates.type`, and in backups): never rename one. */
enum class DateType {
    CONSTITUCIONAL,
    INCIDENTAL,
    AUDIENCIA,
    VENCIMIENTO,
    REUNION,
    OTRO,
    ;

    companion object {
        /** The ones the user can choose, in this order. */
        val OWN = listOf(VENCIMIENTO, AUDIENCIA, REUNION, OTRO)
    }
}

/** A date in a case: a hearing the portal gives, or one the user added ([own]). */
data class CaseDate(
    val type: DateType,
    val fecha: LocalDate,
    val hora: LocalTime? = null,
    val own: OwnDateEntity? = null,
) {
    constructor(audiencia: Audiencia) : this(audiencia.tipo.toDateType(), audiencia.fecha, audiencia.hora)

    constructor(own: OwnDateEntity) : this(own.type, own.fecha, own.hora, own)

    /** The user's own words for it, if any. */
    val description: String? get() = own?.description?.takeIf { it.isNotEmpty() }

    companion object {
        /** Soonest first; one with no hour goes first on its day. */
        val order: Comparator<CaseDate> = compareBy({ it.fecha }, { it.hora })
    }
}

private fun TipoAudiencia.toDateType(): DateType = when (this) {
    TipoAudiencia.CONSTITUCIONAL -> DateType.CONSTITUCIONAL
    TipoAudiencia.INCIDENTAL -> DateType.INCIDENTAL
    TipoAudiencia.OTRA -> DateType.AUDIENCIA
}

/** Where one case's dates come from: the portal's hearing entries, in page order, and the user's own. */
data class DateSources(val hearings: List<CapturaEntry> = emptyList(), val own: List<OwnDateEntity> = emptyList()) {
    /** Every date from [today] on, soonest first. */
    fun upcoming(today: LocalDate): List<CaseDate> =
        (Audiencias.upcoming(hearings, today).map(::CaseDate) + own.filter { it.fecha >= today }.map(::CaseDate))
            .sortedWith(CaseDate.order)
}

/** What the user fills in for a date of their own. */
data class DateDraft(
    val type: DateType,
    val fecha: LocalDate,
    val hora: LocalTime? = null,
    val description: String = "",
    /** Days before to remind: 0 is the same day, null never. */
    val remindDaysBefore: Int? = 1,
)

/** When a date is announced. */
object ReminderTime {
    val AT: LocalTime = LocalTime.of(9, 0)

    /**
     * At [AT], [daysBefore] the date; an hour ahead instead when it's the
     * same day and the date itself is that early.
     */
    fun of(fecha: LocalDate, hora: LocalTime?, daysBefore: Int): LocalDateTime {
        val usual = fecha.minusDays(daysBefore.toLong()).atTime(AT)
        if (daysBefore > 0 || hora == null) return usual
        return minOf(usual, fecha.atTime(hora).minusHours(1))
    }
}
