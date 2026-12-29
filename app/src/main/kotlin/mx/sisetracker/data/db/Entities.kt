@file:UseSerializers(LocalDateSerializer::class, LocalTimeSerializer::class)

package mx.sisetracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import mx.sisetracker.data.dates.DateType
import mx.sisetracker.data.download.DocumentType

// Saved cases. Everything here is case text: it stays on the device (hard
// rule 6), which the manifest's backup rules enforce, except in the files
// the user makes: one case's PDF or official Excel, and the encrypted backup. The backup holds
// these classes as JSON (see CaseBackup), so renaming a property needs a
// @SerialName with the old name, and a new one needs a default.

@Serializable
@Entity(tableName = "cases")
data class CaseEntity(
    /** NEUN, the stable unique case ID. */
    @PrimaryKey val neun: String,
    val organismoId: String,
    val tipoAsuntoId: String,
    val tipoProcedimiento: String,
    val expediente: String,
    val organoName: String,
    val tipoAsuntoName: String,
    val noControlOcc: String,
    /** Number of party panels in "Captura de Información". */
    val partyCount: Int,
    /** The case page URL this case was saved from, used to refresh it. */
    val caseUrl: String,
    val addedAt: Long,
    val lastCheckedAt: Long,
)

@Serializable
@Entity(
    tableName = "acuerdos",
    primaryKeys = ["neun", "orden"],
    foreignKeys = [ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE)],
)
data class AcuerdoEntity(
    val neun: String,
    /** The acuerdo's key (DoVerAcuerdo's 2nd argument), with gaps. */
    val orden: Int,
    /** The displayed "No.". */
    val numero: String,
    val fechaAuto: LocalDate,
    /** Null while the acuerdo isn't published; a refresh fills it in (database version 2). */
    val fechaPublicacion: LocalDate?,
    val tipoCuaderno: String,
    val resumen: String,
    /** The full síntesis, once fetched. Null until then, or when the résumé is already complete. */
    val sintesis: String?,
    val verAcuerdoUrl: String,
    val firstSeenAt: Long,
    /** False for acuerdos found by a refresh until the user opens the case: the "Nuevo" badge. */
    val seen: Boolean,
)

/** Full-text index over résumé and síntesis, kept in sync with `acuerdos` by Room's triggers. */
@Fts4(
    contentEntity = AcuerdoEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    tokenizerArgs = ["remove_diacritics=1"],
)
@Entity(tableName = "acuerdos_fts")
data class AcuerdoFtsEntity(
    val resumen: String,
    val sintesis: String?,
)

/**
 * An acuerdo only the case's official file has (see `ExpedienteOficial`): the
 * case page doesn't list it, so it has no orden. All of a case's are replaced
 * each time the user exports that file.
 */
@Serializable
@Entity(
    tableName = "acuerdos_oficiales",
    primaryKeys = ["neun", "position"],
    foreignKeys = [ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE)],
)
data class OfficialAcuerdoEntity(
    val neun: String,
    /** In the file's order, newest first. */
    val position: Int,
    val fechaAuto: LocalDate,
    val fechaPublicacion: LocalDate?,
    val tipoCuaderno: String,
    val sintesis: String,
)

@Serializable
@Entity(
    tableName = "resoluciones",
    primaryKeys = ["neun", "position"],
    foreignKeys = [ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE)],
)
data class ResolucionEntity(
    val neun: String,
    val position: Int,
    /** The NEUN shown in the row (the case's own, so far). */
    val asuntoNeun: String,
    val fechaIngreso: LocalDate,
    val tema: String,
    /** Cleartext http:// document link, opened in the browser, never fetched. */
    val archivoUrl: String?,
)

@Serializable
@Entity(
    tableName = "asuntos_relacionados",
    primaryKeys = ["neun", "position"],
    foreignKeys = [ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE)],
)
data class AsuntoRelacionadoEntity(
    val neun: String,
    val position: Int,
    val relatedNeun: String,
    val expediente: String,
    /** `"{órgano} - {tipo asunto}"`, as shown. */
    val organo: String,
    val fechaRelacion: LocalDate,
)

@Serializable
@Entity(
    tableName = "captura",
    primaryKeys = ["neun", "position"],
    foreignKeys = [ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE)],
)
data class CapturaEntryEntity(
    val neun: String,
    val position: Int,
    val section: String,
    @ColumnInfo(name = "group_index") val group: Int,
    val label: String,
    val value: String,
)

/**
 * The user's own label and note for a saved case (database version 3). They
 * leave the device only inside the encrypted backup.
 */
@Serializable
@Entity(
    tableName = "case_notes",
    foreignKeys = [ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE)],
)
data class CaseNoteEntity(
    @PrimaryKey val neun: String,
    /** A short tag for the case's card, e.g. the client or an internal file number. Empty for none. */
    val label: String,
    val note: String,
    val updatedAt: Long,
)

/**
 * An imported link whose case hasn't loaded yet (database version 3). It
 * shows in "Mis expedientes" at once, from the link's own values and the
 * bundled catalog, and loads when opened or, one by one, in the next daily
 * check (hard rule 3).
 */
@Serializable
@Entity(tableName = "pending_cases")
data class PendingCaseEntity(
    /** The case page URL, as `CaseUrl.toUrl()` builds it. */
    @PrimaryKey val caseUrl: String,
    val organismoId: String,
    val tipoAsuntoId: String,
    val expediente: String,
    val addedAt: Long,
    /** The portal answered "not found": kept, not loaded again, until the user removes it. */
    val notFound: Boolean,
)

/**
 * A date the user added to a case: a deadline, a meeting, a hearing the
 * portal doesn't show (database version 4). Refreshes never touch it.
 */
@Serializable
@Entity(
    tableName = "case_dates",
    foreignKeys = [ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("neun")],
)
data class OwnDateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val neun: String,
    val type: DateType,
    val fecha: LocalDate,
    val hora: LocalTime?,
    /** What it's about, in the user's words. Empty for none. */
    val description: String,
    /** Days before to remind (0: the same day), or null for no reminder. */
    val remindDaysBefore: Int?,
    val updatedAt: Long,
)

/**
 * A finished case the user put away (database version 4): still saved and
 * searchable, but the automatic check, the agenda and the reminders skip it.
 */
@Entity(
    tableName = "archived_cases",
    foreignKeys = [ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE)],
)
data class ArchivedCaseEntity(
    @PrimaryKey val neun: String,
    val archivedAt: Long,
)

/**
 * A sentencia the user saved from the portal's "Buscador de Sentencias" to
 * use in their own cases (database version 5): what the portal says about
 * it, and the user's note. Its document is a file (see SentenciaFiles), its
 * text is in [SentenciaPageEntity].
 */
@Serializable
@Entity(tableName = "sentencias", indices = [Index("documentUrl", unique = true)])
data class SentenciaEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** The case it was given in. */
    val neun: String,
    /** The portal's number for this sentencia within its case; null when it didn't say. */
    val sintesisOrden: Int? = null,
    val expediente: String,
    val organoName: String,
    val tipoAsunto: String,
    val materia: String = "",
    val circuito: String = "",
    val fecha: LocalDate? = null,
    val tema: String = "",
    val sintesis: String = "",
    /** The public version's link, or null when the portal sent the file itself. */
    val documentUrl: String? = null,
    val documentType: DocumentType,
    /** Pages with numbers to quote, or 0: a Word document, or no readable text. */
    val pageCount: Int = 0,
    /** The user's own words. */
    val note: String = "",
    val savedAt: Long,
)

/** A page's text: its paragraphs, separated by blank lines. A document without pages is all in page 1. */
@Serializable
@Entity(
    tableName = "sentencia_pages",
    primaryKeys = ["sentenciaId", "page"],
    foreignKeys = [ForeignKey(SentenciaEntity::class, ["id"], ["sentenciaId"], onDelete = ForeignKey.CASCADE)],
)
data class SentenciaPageEntity(val sentenciaId: Long, val page: Int, val text: String)

/** Full-text index over [SentenciaPageEntity], as [AcuerdoFtsEntity] is over the acuerdos. */
@Fts4(
    contentEntity = SentenciaPageEntity::class,
    tokenizer = FtsOptions.TOKENIZER_UNICODE61,
    tokenizerArgs = ["remove_diacritics=1"],
)
@Entity(tableName = "sentencia_pages_fts")
data class SentenciaPageFtsEntity(val text: String)

/** A passage the user marked to quote: a paragraph word for word, and their comment. */
@Serializable
@Entity(
    tableName = "sentencia_passages",
    foreignKeys = [ForeignKey(SentenciaEntity::class, ["id"], ["sentenciaId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("sentenciaId", "page", "paragraph", unique = true)],
)
data class SentenciaPassageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sentenciaId: Long,
    val page: Int,
    /** Position in the page, from 0. */
    val paragraph: Int,
    val quote: String,
    val comment: String,
    val createdAt: Long,
)

/** The user's tags, to group sentencias by subject. */
@Entity(
    tableName = "sentencia_tags",
    primaryKeys = ["sentenciaId", "tag"],
    foreignKeys = [ForeignKey(SentenciaEntity::class, ["id"], ["sentenciaId"], onDelete = ForeignKey.CASCADE)],
)
data class SentenciaTagEntity(val sentenciaId: Long, val tag: String)

/** Which of the user's saved cases a sentencia is for. */
@Entity(
    tableName = "sentencia_cases",
    primaryKeys = ["sentenciaId", "neun"],
    foreignKeys = [
        ForeignKey(SentenciaEntity::class, ["id"], ["sentenciaId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(CaseEntity::class, ["neun"], ["neun"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("neun")],
)
data class SentenciaCaseEntity(val sentenciaId: Long, val neun: String)

/** A page with the words the user searched for. */
data class SentenciaHit(
    val sentenciaId: Long,
    val page: Int,
    /** As [AcuerdoSearchResult.snippet]. */
    val snippet: String,
)

/** A row of "Mis expedientes". */
data class CaseSummary(
    @Embedded val case: CaseEntity,
    val acuerdoCount: Int,
    val unseenCount: Int,
    val latestPublicacion: LocalDate?,
    /** The user's label and note (`case_notes`), null when there are none. */
    val label: String? = null,
    val note: String? = null,
    /** When the user archived it, or null for an active case. */
    val archivedAt: Long? = null,
) {
    val isArchived: Boolean get() = archivedAt != null
}

/** A "Captura de Información" entry about hearings, for the next-hearing dates. */
data class HearingEntry(
    val neun: String,
    val section: String,
    @ColumnInfo(name = "group_index") val group: Int,
    val label: String,
    val value: String,
)

/** One hit of the full-text search over saved acuerdos. */
data class AcuerdoSearchResult(
    val neun: String,
    val orden: Int,
    val numero: String,
    val fechaPublicacion: LocalDate?,
    val expediente: String,
    val organoName: String,
    /** A short excerpt, with each match between [SnippetMarkers.START] and [SnippetMarkers.END]. */
    val snippet: String,
)

/** Control characters around the matches in a search snippet; they never occur in case text. */
object SnippetMarkers {
    const val START = "\u0002"
    const val END = "\u0003"
}

/** An órgano known from a saved case, with the tipo de asunto it was saved under. */
data class SavedOrgano(
    val organismoId: String,
    val organoName: String,
    val tipoAsuntoId: String,
    val tipoAsuntoName: String,
)
