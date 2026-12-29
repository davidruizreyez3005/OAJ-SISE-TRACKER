package mx.sisetracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class CaseDao {
    // "Mis expedientes": cases with recent activity first.
    @Query(
        """
        SELECT c.*,
            (SELECT COUNT(*) FROM acuerdos a WHERE a.neun = c.neun) AS acuerdoCount,
            (SELECT COUNT(*) FROM acuerdos a WHERE a.neun = c.neun AND a.seen = 0) AS unseenCount,
            (SELECT MAX(a.fechaPublicacion) FROM acuerdos a WHERE a.neun = c.neun) AS latestPublicacion,
            n.label AS label, n.note AS note, ar.archivedAt AS archivedAt
        FROM cases c LEFT JOIN case_notes n ON n.neun = c.neun LEFT JOIN archived_cases ar ON ar.neun = c.neun
        ORDER BY latestPublicacion IS NULL, latestPublicacion DESC, c.addedAt DESC
        """,
    )
    abstract fun observeSummaries(): Flow<List<CaseSummary>>

    /** Every active case's hearing entries in "Captura de Información", in page order (see Audiencias). */
    @Query(
        """
        SELECT neun, section, group_index, label, value FROM captura
        WHERE label LIKE '%audiencia%' AND neun NOT IN (SELECT neun FROM archived_cases) ORDER BY neun, position
        """,
    )
    abstract fun observeHearingEntries(): Flow<List<HearingEntry>>

    @Query(
        """
        SELECT neun, section, group_index, label, value FROM captura
        WHERE label LIKE '%audiencia%' AND neun NOT IN (SELECT neun FROM archived_cases) ORDER BY neun, position
        """,
    )
    abstract suspend fun getHearingEntries(): List<HearingEntry>

    /** The dates the user added to active cases. */
    @Query("SELECT * FROM case_dates WHERE neun NOT IN (SELECT neun FROM archived_cases) ORDER BY fecha, hora, id")
    abstract fun observeActiveDates(): Flow<List<OwnDateEntity>>

    @Query("SELECT * FROM case_dates WHERE neun NOT IN (SELECT neun FROM archived_cases) ORDER BY fecha, hora, id")
    abstract suspend fun getActiveDates(): List<OwnDateEntity>

    @Query("SELECT * FROM case_dates WHERE neun = :neun ORDER BY fecha, hora, id")
    abstract fun observeDates(neun: String): Flow<List<OwnDateEntity>>

    @Query("SELECT * FROM case_dates WHERE neun = :neun ORDER BY fecha, hora, id")
    abstract suspend fun getDates(neun: String): List<OwnDateEntity>

    @Upsert
    abstract suspend fun upsertDate(date: OwnDateEntity)

    @Query("DELETE FROM case_dates WHERE id = :id")
    abstract suspend fun deleteDate(id: Long)

    @Query("SELECT archivedAt FROM archived_cases WHERE neun = :neun")
    abstract fun observeArchivedAt(neun: String): Flow<Long?>

    @Query("SELECT archivedAt FROM archived_cases WHERE neun = :neun")
    abstract suspend fun getArchivedAt(neun: String): Long?

    @Upsert
    abstract suspend fun archive(row: ArchivedCaseEntity)

    @Query("DELETE FROM archived_cases WHERE neun = :neun")
    abstract suspend fun unarchive(neun: String)

    @Query("SELECT * FROM case_notes WHERE neun = :neun")
    abstract suspend fun getNote(neun: String): CaseNoteEntity?

    @Query("SELECT * FROM case_notes WHERE neun = :neun")
    abstract fun observeNote(neun: String): Flow<CaseNoteEntity?>

    @Upsert
    abstract suspend fun upsertNote(note: CaseNoteEntity)

    @Query("DELETE FROM case_notes WHERE neun = :neun")
    abstract suspend fun deleteNote(neun: String)

    @Query("SELECT * FROM pending_cases ORDER BY addedAt, caseUrl")
    abstract fun observePending(): Flow<List<PendingCaseEntity>>

    @Query("SELECT * FROM pending_cases ORDER BY addedAt, caseUrl")
    abstract suspend fun getPending(): List<PendingCaseEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertPending(rows: List<PendingCaseEntity>)

    @Query("DELETE FROM pending_cases WHERE caseUrl = :caseUrl")
    abstract suspend fun deletePending(caseUrl: String)

    @Query("UPDATE pending_cases SET notFound = 1 WHERE caseUrl = :caseUrl")
    abstract suspend fun markPendingNotFound(caseUrl: String)

    @Query(
        """
        SELECT DISTINCT organismoId, organoName, tipoAsuntoId, tipoAsuntoName
        FROM cases ORDER BY addedAt DESC
        """,
    )
    abstract fun observeSavedOrganos(): Flow<List<SavedOrgano>>

    @Query("SELECT neun FROM cases")
    abstract fun observeNeuns(): Flow<List<String>>

    @Query("SELECT * FROM cases WHERE neun = :neun")
    abstract fun observeCase(neun: String): Flow<CaseEntity?>

    @Query("SELECT * FROM cases WHERE neun = :neun")
    abstract suspend fun getCase(neun: String): CaseEntity?

    @Query("SELECT * FROM cases ORDER BY addedAt")
    abstract suspend fun getCases(): List<CaseEntity>

    /** The cases the automatic check looks at. */
    @Query("SELECT * FROM cases WHERE neun NOT IN (SELECT neun FROM archived_cases) ORDER BY addedAt")
    abstract suspend fun getActiveCases(): List<CaseEntity>

    @Upsert
    abstract suspend fun upsertCase(case: CaseEntity)

    // Deleting a case cascades to its rows, and the FTS triggers follow.
    @Query("DELETE FROM cases WHERE neun = :neun")
    abstract suspend fun deleteCase(neun: String)

    @Query("SELECT * FROM acuerdos WHERE neun = :neun ORDER BY orden DESC")
    abstract fun observeAcuerdos(neun: String): Flow<List<AcuerdoEntity>>

    @Query("SELECT * FROM acuerdos WHERE neun = :neun AND orden = :orden")
    abstract fun observeAcuerdo(neun: String, orden: Int): Flow<AcuerdoEntity?>

    @Query("SELECT * FROM acuerdos WHERE neun = :neun AND orden = :orden")
    abstract suspend fun getAcuerdo(neun: String, orden: Int): AcuerdoEntity?

    @Query("SELECT * FROM acuerdos WHERE neun = :neun")
    abstract suspend fun getAcuerdos(neun: String): List<AcuerdoEntity>

    @Insert
    abstract suspend fun insertAcuerdos(acuerdos: List<AcuerdoEntity>)

    @Update
    abstract suspend fun updateAcuerdos(acuerdos: List<AcuerdoEntity>)

    @Query("UPDATE acuerdos SET sintesis = :sintesis WHERE neun = :neun AND orden = :orden")
    abstract suspend fun setSintesis(neun: String, orden: Int, sintesis: String)

    @Query("UPDATE acuerdos SET seen = 1 WHERE neun = :neun AND seen = 0")
    abstract suspend fun markSeen(neun: String)

    /** Full-text search over résumé and síntesis; [match] is an FTS4 expression (see FtsQuery). */
    @Query(
        """
        SELECT a.neun, a.orden, a.numero, a.fechaPublicacion, c.expediente, c.organoName,
            snippet(acuerdos_fts, :snippetStart, :snippetEnd, '…', -1, 24) AS snippet
        FROM acuerdos_fts
        JOIN acuerdos a ON a.rowid = acuerdos_fts.rowid
        JOIN cases c ON c.neun = a.neun
        WHERE acuerdos_fts MATCH :match
        ORDER BY a.fechaPublicacion IS NULL DESC, a.fechaPublicacion DESC, a.orden DESC
        LIMIT :limit
        """,
    )
    abstract suspend fun searchAcuerdos(
        match: String,
        snippetStart: String,
        snippetEnd: String,
        limit: Int,
    ): List<AcuerdoSearchResult>

    @Query("SELECT * FROM resoluciones WHERE neun = :neun ORDER BY position")
    abstract fun observeResoluciones(neun: String): Flow<List<ResolucionEntity>>

    @Query("SELECT * FROM asuntos_relacionados WHERE neun = :neun ORDER BY position")
    abstract fun observeRelacionados(neun: String): Flow<List<AsuntoRelacionadoEntity>>

    @Query("SELECT * FROM acuerdos_oficiales WHERE neun = :neun ORDER BY position")
    abstract fun observeOfficialAcuerdos(neun: String): Flow<List<OfficialAcuerdoEntity>>

    @Query("SELECT * FROM acuerdos_oficiales WHERE neun = :neun ORDER BY position")
    abstract suspend fun getOfficialAcuerdos(neun: String): List<OfficialAcuerdoEntity>

    @Insert
    abstract suspend fun insertOfficialAcuerdos(acuerdos: List<OfficialAcuerdoEntity>)

    @Query("DELETE FROM acuerdos_oficiales WHERE neun = :neun")
    abstract suspend fun deleteOfficialAcuerdos(neun: String)

    @Query("SELECT * FROM captura WHERE neun = :neun ORDER BY position")
    abstract fun observeCaptura(neun: String): Flow<List<CapturaEntryEntity>>

    @Query("SELECT * FROM resoluciones WHERE neun = :neun ORDER BY position")
    abstract suspend fun getResoluciones(neun: String): List<ResolucionEntity>

    @Query("SELECT * FROM asuntos_relacionados WHERE neun = :neun ORDER BY position")
    abstract suspend fun getRelacionados(neun: String): List<AsuntoRelacionadoEntity>

    @Query("SELECT * FROM captura WHERE neun = :neun ORDER BY position")
    abstract suspend fun getCaptura(neun: String): List<CapturaEntryEntity>

    @Query("DELETE FROM resoluciones WHERE neun = :neun")
    abstract suspend fun deleteResoluciones(neun: String)

    @Query("DELETE FROM asuntos_relacionados WHERE neun = :neun")
    abstract suspend fun deleteRelacionados(neun: String)

    @Query("DELETE FROM captura WHERE neun = :neun")
    abstract suspend fun deleteCaptura(neun: String)

    @Insert
    abstract suspend fun insertResoluciones(rows: List<ResolucionEntity>)

    @Insert
    abstract suspend fun insertRelacionados(rows: List<AsuntoRelacionadoEntity>)

    @Insert
    abstract suspend fun insertCaptura(rows: List<CapturaEntryEntity>)
}
