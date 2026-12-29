package mx.sisetracker.data.cases

import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import mx.sisetracker.core.Acuerdo
import mx.sisetracker.core.AcuerdoDiff
import mx.sisetracker.core.AcuerdoOficial
import mx.sisetracker.core.CapturaEntry
import mx.sisetracker.core.CaseLookup
import mx.sisetracker.core.CasePage
import mx.sisetracker.core.CaseUrl
import mx.sisetracker.core.ExpedienteOficial
import mx.sisetracker.core.FtsQuery
import mx.sisetracker.core.PageField
import mx.sisetracker.core.PageSection
import mx.sisetracker.core.ParseLocation
import mx.sisetracker.core.Resumen
import mx.sisetracker.core.SintesisPageParser
import mx.sisetracker.core.SiseParseException
import mx.sisetracker.core.VerAcuerdoUrl
import mx.sisetracker.data.dates.DateDraft
import mx.sisetracker.data.dates.DateSources
import mx.sisetracker.data.db.AcuerdoEntity
import mx.sisetracker.data.db.AcuerdoSearchResult
import mx.sisetracker.data.db.ArchivedCaseEntity
import mx.sisetracker.data.db.AsuntoRelacionadoEntity
import mx.sisetracker.data.db.CapturaEntryEntity
import mx.sisetracker.data.db.CaseEntity
import mx.sisetracker.data.db.CaseNoteEntity
import mx.sisetracker.data.db.CaseSummary
import mx.sisetracker.data.db.HearingEntry
import mx.sisetracker.data.db.OfficialAcuerdoEntity
import mx.sisetracker.data.db.OwnDateEntity
import mx.sisetracker.data.db.PendingCaseEntity
import mx.sisetracker.data.db.ResolucionEntity
import mx.sisetracker.data.db.SavedOrgano
import mx.sisetracker.data.db.SiseDatabase
import mx.sisetracker.data.db.SnippetMarkers
import mx.sisetracker.data.lookup.LookupRepository
import mx.sisetracker.data.net.PortalBusyException
import mx.sisetracker.data.net.SiseClient

sealed interface SaveResult {
    data class Saved(val neun: String) : SaveResult

    data object NotFound : SaveResult
}

/** What a case got from its official file: síntesis it was [filled] with, and acuerdos the case page doesn't list. */
data class OfficialFileResult(val filled: Int = 0, val unlisted: Int = 0)

sealed interface RefreshResult {
    /** The page was read; [newAcuerdos] are the ones published since the last check. */
    data class Updated(val newAcuerdos: List<AcuerdoEntity>) : RefreshResult

    /** The portal answered "not found" for a saved case: the saved data is kept as is. */
    data object NotFound : RefreshResult

    data object NotSaved : RefreshResult
}

/** Links to import, split into the ones not saved yet and how many already are. */
data class ImportPreview(val new: List<CaseUrl>, val alreadySaved: Int)

/** What the search screen needs from saved cases. */
interface SavedCases {
    /** Órganos (and tipos de asunto) of saved cases: known IDs for the search screen. */
    fun observeSavedOrganos(): Flow<List<SavedOrgano>>

    suspend fun isSaved(neun: String): Boolean

    /** Saves a case whose page was already fetched; makes no request. */
    suspend fun save(url: CaseUrl, page: CasePage)
}

/**
 * Saved cases. Each portal request here is one GET through the polite queue:
 * a case page (save from a link, refresh) or a síntesis page.
 */
class CaseRepository(
    private val db: SiseDatabase,
    private val client: SiseClient,
    private val lookup: LookupRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val parsing: CoroutineDispatcher = Dispatchers.Default,
) : SavedCases {
    private val dao = db.caseDao()

    fun observeSummaries(): Flow<List<CaseSummary>> = dao.observeSummaries()

    override fun observeSavedOrganos(): Flow<List<SavedOrgano>> = dao.observeSavedOrganos()

    fun observeSavedNeuns(): Flow<Set<String>> = dao.observeNeuns().map { it.toSet() }

    fun observeCase(neun: String): Flow<CaseEntity?> = dao.observeCase(neun)

    fun observeAcuerdos(neun: String): Flow<List<AcuerdoEntity>> = dao.observeAcuerdos(neun)

    fun observeAcuerdo(neun: String, orden: Int): Flow<AcuerdoEntity?> = dao.observeAcuerdo(neun, orden)

    fun observeResoluciones(neun: String): Flow<List<ResolucionEntity>> = dao.observeResoluciones(neun)

    fun observeRelacionados(neun: String): Flow<List<AsuntoRelacionadoEntity>> = dao.observeRelacionados(neun)

    fun observeCaptura(neun: String): Flow<List<CapturaEntryEntity>> = dao.observeCaptura(neun)

    /** Every active case's dates, by NEUN: the portal's hearings and the user's own. */
    fun observeDates(): Flow<Map<String, DateSources>> =
        combine(dao.observeHearingEntries(), dao.observeActiveDates(), ::dateSources)

    suspend fun getDates(): Map<String, DateSources> = dateSources(dao.getHearingEntries(), dao.getActiveDates())

    private fun dateSources(hearings: List<HearingEntry>, own: List<OwnDateEntity>): Map<String, DateSources> {
        val entries = hearings.groupBy({ it.neun }, { CapturaEntry(it.section, it.group, it.label, it.value) })
        val dates = own.groupBy { it.neun }
        return (entries.keys + dates.keys).associateWith { DateSources(entries[it].orEmpty(), dates[it].orEmpty()) }
    }

    /** The dates the user added to one case, archived or not. */
    fun observeOwnDates(neun: String): Flow<List<OwnDateEntity>> = dao.observeDates(neun)

    /** Adds a date to a case, or changes the one with [id]. */
    suspend fun saveDate(neun: String, draft: DateDraft, id: Long = 0) = dao.upsertDate(
        OwnDateEntity(
            id = id,
            neun = neun,
            type = draft.type,
            fecha = draft.fecha,
            hora = draft.hora,
            description = draft.description.trim(),
            remindDaysBefore = draft.remindDaysBefore,
            updatedAt = now(),
        ),
    )

    suspend fun deleteDate(id: Long) = dao.deleteDate(id)

    /** "Deshacer": puts a deleted date back as it was. */
    suspend fun restoreDate(date: OwnDateEntity) = dao.upsertDate(date)

    fun observeArchived(neun: String): Flow<Boolean> = dao.observeArchivedAt(neun).map { it != null }

    /** Archived cases stay saved and searchable; the check, the agenda and the reminders skip them. */
    suspend fun setArchived(neun: String, archived: Boolean) {
        if (archived) dao.archive(ArchivedCaseEntity(neun, now())) else dao.unarchive(neun)
    }

    fun observeNote(neun: String): Flow<CaseNoteEntity?> = dao.observeNote(neun)

    /** Sets the user's label and note for a saved case; both blank removes them. */
    suspend fun setNote(neun: String, label: String, note: String) {
        val cleanLabel = label.trim()
        val cleanNote = note.trim()
        if (cleanLabel.isEmpty() && cleanNote.isEmpty()) {
            dao.deleteNote(neun)
        } else {
            dao.upsertNote(CaseNoteEntity(neun, cleanLabel, cleanNote, updatedAt = now()))
        }
    }

    /** Imported links whose cases haven't loaded yet. */
    fun observePending(): Flow<List<PendingCaseEntity>> = dao.observePending()

    /** Imported links to load in the daily check: all but those the portal didn't find. */
    suspend fun getPendingToLoad(): List<PendingCaseEntity> = dao.getPending().filterNot { it.notFound }

    /**
     * Every saved link, for "Exportar": saved cases, oldest first, then the
     * imported ones not loaded yet. Links only, never case text (hard rule 6).
     */
    suspend fun exportLinks(): List<String> = dao.getCases().map { it.caseUrl } + dao.getPending().map { it.caseUrl }

    /** Which of [urls] aren't saved or imported yet. Makes no request. */
    suspend fun previewImport(urls: List<CaseUrl>): ImportPreview {
        val known = knownUrls()
        val new = urls.distinct().filterNot { it in known }
        return ImportPreview(new, alreadySaved = urls.distinct().size - new.size)
    }

    /**
     * Adds [urls] that aren't saved or imported yet as cases to load later
     * (on open, or in the daily check): no request now. Returns how many.
     */
    suspend fun importLinks(urls: List<CaseUrl>): Int = db.withTransaction {
        val new = previewImport(urls).new
        val now = now()
        dao.insertPending(
            new.map { PendingCaseEntity(it.toUrl(), it.organismo, it.tipoAsunto, it.expediente, addedAt = now, notFound = false) },
        )
        new.size
    }

    /** Loads an imported case: fetches its page once and saves it, or marks it not found. */
    suspend fun loadPending(caseUrl: String): SaveResult {
        val url = CaseUrl.parse(caseUrl) ?: run {
            dao.deletePending(caseUrl)
            return SaveResult.NotFound
        }
        val result = saveFromUrl(url)
        if (result == SaveResult.NotFound) dao.markPendingNotFound(caseUrl)
        return result
    }

    suspend fun removePending(caseUrl: String) = dao.deletePending(caseUrl)

    private suspend fun knownUrls(): Set<CaseUrl> =
        (dao.getCases().map { it.caseUrl } + dao.getPending().map { it.caseUrl }).mapNotNull(CaseUrl::parse).toSet()

    suspend fun getCases(): List<CaseEntity> = dao.getCases()

    /** Every saved case but the archived ones, oldest first. */
    suspend fun getActiveCases(): List<CaseEntity> = dao.getActiveCases()

    /** Full-text search over every saved résumé and síntesis, newest first. Empty for an empty query. */
    suspend fun searchAcuerdos(input: String, limit: Int = SEARCH_LIMIT): List<AcuerdoSearchResult> {
        val match = FtsQuery.from(input) ?: return emptyList()
        return dao.searchAcuerdos(match, SnippetMarkers.START, SnippetMarkers.END, limit)
    }

    override suspend fun isSaved(neun: String): Boolean = dao.getCase(neun) != null

    /**
     * Saves a case whose page was already fetched (the search preview), so it
     * makes no request. A case saved before is merged like a refresh.
     */
    override suspend fun save(url: CaseUrl, page: CasePage) {
        db.withTransaction {
            val existing = dao.getCase(page.neun)
            if (existing == null) insertNew(url, page) else merge(existing, url, page)
            // Saving a case again means following it again.
            dao.unarchive(page.neun)
            // An imported link for the same case has nothing left to load.
            dao.deletePending(url.toUrl())
        }
    }

    /** Saves a case from a link (portal WebView, share, paste): fetches its page once. */
    suspend fun saveFromUrl(url: CaseUrl): SaveResult =
        when (val result = lookup.lookup(url)) {
            is CaseLookup.Found -> {
                save(url, result.page)
                SaveResult.Saved(result.page.neun)
            }
            CaseLookup.NotFound -> SaveResult.NotFound
        }

    /** Fetches a saved case's page once and stores what changed. */
    suspend fun refresh(neun: String): RefreshResult {
        val case = dao.getCase(neun) ?: return RefreshResult.NotSaved
        val url = CaseUrl.parse(case.caseUrl) ?: throw SiseParseException("Stored case URL is invalid: ${case.caseUrl}")
        return when (val result = lookup.lookup(url)) {
            is CaseLookup.Found -> {
                if (result.page.neun != neun) {
                    throw SiseParseException(
                        "The case page returned NEUN ${result.page.neun}, expected $neun",
                        location = ParseLocation(PageSection.CASE_PAGE, field = PageField.NEUN),
                    )
                }
                // Published acuerdos don't disappear: the portal failed to load them.
                if (result.page.acuerdos.isEmpty() && dao.getAcuerdos(neun).isNotEmpty()) {
                    throw PortalBusyException("No acuerdos for a case that had them")
                }
                RefreshResult.Updated(db.withTransaction { merge(case, url, result.page) })
            }
            CaseLookup.NotFound -> {
                dao.upsertCase(case.copy(lastCheckedAt = now()))
                RefreshResult.NotFound
            }
        }
    }

    /**
     * Takes from a saved case's [official] file what the case page didn't
     * give: the síntesis still missing, so they're never asked for one by
     * one, and the acuerdos it doesn't list.
     */
    suspend fun useOfficialFile(neun: String, official: List<AcuerdoOficial>): OfficialFileResult = db.withTransaction {
        // An empty list is a file that couldn't be read, not a case with none.
        if (official.isEmpty() || dao.getCase(neun) == null) return@withTransaction OfficialFileResult()
        val listed = dao.getAcuerdos(neun)
        val filled = listed.filter { it.sintesis == null && Resumen.isTruncated(it.resumen) }.count { acuerdo ->
            val sintesis = ExpedienteOficial.sintesisFor(acuerdo.fechaAuto, acuerdo.resumen, official)
            if (sintesis != null) dao.setSintesis(neun, acuerdo.orden, sintesis)
            sintesis != null
        }
        val unlisted = official.filterNot { row -> listed.any { ExpedienteOficial.isSame(row, it.fechaAuto, it.resumen) } }
        dao.deleteOfficialAcuerdos(neun)
        dao.insertOfficialAcuerdos(
            unlisted.mapIndexed { index, row ->
                OfficialAcuerdoEntity(neun, index, row.fechaAuto, row.fechaPublicacion, row.tipoCuaderno, row.sintesis)
            },
        )
        OfficialFileResult(filled, unlisted.size)
    }

    /** The acuerdos only the official file has. One the page has listed since then is left out. */
    fun observeOfficialAcuerdos(neun: String): Flow<List<OfficialAcuerdoEntity>> =
        combine(dao.observeOfficialAcuerdos(neun), dao.observeAcuerdos(neun)) { official, listed ->
            official.filterNot { row ->
                val acuerdo = AcuerdoOficial(row.fechaAuto, row.fechaPublicacion, row.tipoCuaderno, row.sintesis)
                listed.any { ExpedienteOficial.isSame(acuerdo, it.fechaAuto, it.resumen) }
            }
        }

    /**
     * An acuerdo's full síntesis: the stored one, the résumé itself when it
     * isn't truncated (no request), or else fetched once, stored and indexed.
     */
    suspend fun sintesis(neun: String, orden: Int): String {
        val acuerdo = dao.getAcuerdo(neun, orden) ?: throw IllegalArgumentException("No acuerdo $orden in $neun")
        acuerdo.sintesis?.let { return it }
        if (!Resumen.isTruncated(acuerdo.resumen)) return acuerdo.resumen
        // Unpublished: the portal's síntesis page only answers "Error al recibir
        // los parámetros de consulta" until there's a publication date.
        if (acuerdo.fechaPublicacion == null) return acuerdo.resumen

        val html = client.getPage(acuerdo.verAcuerdoUrl)
        val sintesis = withContext(parsing) { SintesisPageParser.parse(html) }
        val expediente = dao.getCase(neun)?.expediente
        if (sintesis.expediente.isNotEmpty() && expediente != null && sintesis.expediente != expediente) {
            throw SiseParseException(
                "Síntesis page is for ${sintesis.expediente}, expected $expediente",
                location = ParseLocation(PageSection.SINTESIS, field = PageField.EXPEDIENTE),
            )
        }
        if (sintesis.text.isEmpty()) return acuerdo.resumen
        dao.setSintesis(neun, orden, sintesis.text)
        return sintesis.text
    }

    /** Ordenes still marked new, before [markSeen] clears them. */
    suspend fun unseenOrdenes(neun: String): Set<Int> =
        dao.getAcuerdos(neun).filterNot { it.seen }.map { it.orden }.toSet()

    suspend fun markSeen(neun: String) = dao.markSeen(neun)

    suspend fun delete(neun: String) = dao.deleteCase(neun)

    private suspend fun insertNew(url: CaseUrl, page: CasePage) {
        val now = now()
        dao.upsertCase(caseEntity(url, page, addedAt = now, checkedAt = now))
        // Acuerdos already published when the case is saved aren't "new".
        dao.insertAcuerdos(page.acuerdos.map { it.toEntity(page.neun, firstSeenAt = now, seen = true) })
        replaceDetails(page)
    }

    /** Stores a fresh read of a saved case; returns the acuerdos that weren't stored yet. */
    private suspend fun merge(existing: CaseEntity, url: CaseUrl, page: CasePage): List<AcuerdoEntity> {
        val now = now()
        val case = caseEntity(url, page, addedAt = existing.addedAt, checkedAt = now)
        dao.upsertCase(if (page.captura.entries.isEmpty()) case.copy(partyCount = existing.partyCount) else case)

        val stored = dao.getAcuerdos(page.neun).associateBy { it.orden }
        val added = AcuerdoDiff.newAcuerdos(stored.keys, page.acuerdos)
            .map { it.toEntity(page.neun, firstSeenAt = now, seen = false) }
        val changed = page.acuerdos.mapNotNull { acuerdo ->
            val old = stored[acuerdo.orden] ?: return@mapNotNull null
            val fresh = acuerdo.toEntity(page.neun, firstSeenAt = old.firstSeenAt, seen = old.seen)
                // A corrected résumé makes the stored síntesis stale.
                .copy(sintesis = old.sintesis.takeIf { old.resumen == acuerdo.resumen })
            fresh.takeIf { it != old }
        }
        // Acuerdos no longer on the page are kept: the app is a record of what was published.
        dao.insertAcuerdos(added)
        if (changed.isNotEmpty()) dao.updateAcuerdos(changed)
        replaceDetails(page)
        return added
    }

    /**
     * Each list replaces the stored one, unless it's empty: the portal also
     * shows a list as empty when it fails to load it, so what was stored stays.
     */
    private suspend fun replaceDetails(page: CasePage) {
        val neun = page.neun
        if (page.resoluciones.isNotEmpty()) dao.deleteResoluciones(neun)
        if (page.asuntosRelacionados.isNotEmpty()) dao.deleteRelacionados(neun)
        if (page.captura.entries.isNotEmpty()) dao.deleteCaptura(neun)
        dao.insertResoluciones(
            page.resoluciones.mapIndexed { position, it ->
                ResolucionEntity(neun, position, it.neun, it.fechaIngreso, it.tema, it.archivoUrl)
            },
        )
        dao.insertRelacionados(
            page.asuntosRelacionados.mapIndexed { position, it ->
                AsuntoRelacionadoEntity(neun, position, it.neun, it.expediente, it.organo, it.fechaRelacion)
            },
        )
        dao.insertCaptura(
            page.captura.entries.mapIndexed { position, it ->
                CapturaEntryEntity(neun, position, it.section, it.group, it.label, it.value)
            },
        )
    }

    private fun caseEntity(url: CaseUrl, page: CasePage, addedAt: Long, checkedAt: Long) = CaseEntity(
        neun = page.neun,
        organismoId = url.organismo,
        tipoAsuntoId = url.tipoAsunto,
        tipoProcedimiento = url.tipoProcedimiento,
        expediente = page.expediente.ifEmpty { url.expediente },
        organoName = page.organoName,
        tipoAsuntoName = page.tipoAsuntoName,
        noControlOcc = page.noControlOcc,
        partyCount = page.captura.partyCount,
        caseUrl = url.toUrl(),
        addedAt = addedAt,
        lastCheckedAt = checkedAt,
    )

    private fun Acuerdo.toEntity(neun: String, firstSeenAt: Long, seen: Boolean) = AcuerdoEntity(
        neun = neun,
        orden = orden,
        numero = numero,
        fechaAuto = fechaAuto,
        fechaPublicacion = fechaPublicacion,
        tipoCuaderno = tipoCuaderno,
        resumen = resumen,
        sintesis = null,
        verAcuerdoUrl = VerAcuerdoUrl.build(this),
        firstSeenAt = firstSeenAt,
        seen = seen,
    )

    private companion object {
        const val SEARCH_LIMIT = 100
    }
}
