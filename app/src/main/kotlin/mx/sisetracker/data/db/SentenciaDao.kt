package mx.sisetracker.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
abstract class SentenciaDao {
    @Query("SELECT * FROM sentencias ORDER BY savedAt DESC, id DESC")
    abstract fun observeAll(): Flow<List<SentenciaEntity>>

    @Query("SELECT * FROM sentencias ORDER BY savedAt, id")
    abstract suspend fun getAll(): List<SentenciaEntity>

    @Query("SELECT * FROM sentencias WHERE id = :id")
    abstract fun observe(id: Long): Flow<SentenciaEntity?>

    @Query("SELECT * FROM sentencias WHERE documentUrl = :url")
    abstract suspend fun findByUrl(url: String): SentenciaEntity?

    @Query("SELECT * FROM sentencias WHERE neun = :neun")
    abstract suspend fun findByNeun(neun: String): List<SentenciaEntity>

    @Insert
    abstract suspend fun insert(sentencia: SentenciaEntity): Long

    @Query("UPDATE sentencias SET note = :note WHERE id = :id")
    abstract suspend fun setNote(id: Long, note: String)

    // Its pages, passages, tags and links go with it, and the FTS triggers follow.
    @Query("DELETE FROM sentencias WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Insert
    abstract suspend fun insertPages(pages: List<SentenciaPageEntity>)

    @Query("SELECT * FROM sentencia_pages WHERE sentenciaId = :id ORDER BY page")
    abstract fun observePages(id: Long): Flow<List<SentenciaPageEntity>>

    @Query("SELECT * FROM sentencia_pages WHERE sentenciaId = :id ORDER BY page")
    abstract suspend fun getPages(id: Long): List<SentenciaPageEntity>

    /** Pages where every word appears; [match] is an FTS4 expression (see FtsQuery). */
    @Query(
        """
        SELECT p.sentenciaId, p.page, snippet(sentencia_pages_fts, :snippetStart, :snippetEnd, '…', -1, 24) AS snippet
        FROM sentencia_pages_fts JOIN sentencia_pages p ON p.rowid = sentencia_pages_fts.rowid
        WHERE sentencia_pages_fts MATCH :match
        ORDER BY p.sentenciaId, p.page LIMIT :limit
        """,
    )
    abstract suspend fun search(match: String, snippetStart: String, snippetEnd: String, limit: Int): List<SentenciaHit>

    @Query("SELECT * FROM sentencia_passages ORDER BY sentenciaId, page, paragraph")
    abstract fun observeAllPassages(): Flow<List<SentenciaPassageEntity>>

    @Query("SELECT * FROM sentencia_passages WHERE sentenciaId = :id ORDER BY page, paragraph")
    abstract fun observePassages(id: Long): Flow<List<SentenciaPassageEntity>>

    @Query("SELECT * FROM sentencia_passages WHERE sentenciaId = :id ORDER BY page, paragraph")
    abstract suspend fun getPassages(id: Long): List<SentenciaPassageEntity>

    @Upsert
    abstract suspend fun upsertPassage(passage: SentenciaPassageEntity)

    @Query("DELETE FROM sentencia_passages WHERE id = :id")
    abstract suspend fun deletePassage(id: Long)

    @Query("SELECT * FROM sentencia_tags ORDER BY tag COLLATE NOCASE")
    abstract fun observeTags(): Flow<List<SentenciaTagEntity>>

    @Query("SELECT DISTINCT tag FROM sentencia_tags")
    abstract suspend fun getAllTags(): List<String>

    @Query("SELECT tag FROM sentencia_tags WHERE sentenciaId = :id ORDER BY tag COLLATE NOCASE")
    abstract suspend fun getTags(id: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertTags(tags: List<SentenciaTagEntity>)

    @Query("DELETE FROM sentencia_tags WHERE sentenciaId = :id AND tag = :tag")
    abstract suspend fun deleteTag(id: Long, tag: String)

    @Query("SELECT * FROM sentencia_cases")
    abstract fun observeCaseLinks(): Flow<List<SentenciaCaseEntity>>

    @Query("SELECT neun FROM sentencia_cases WHERE sentenciaId = :id ORDER BY neun")
    abstract suspend fun getCaseLinks(id: Long): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun insertCaseLinks(links: List<SentenciaCaseEntity>)

    @Query("DELETE FROM sentencia_cases WHERE sentenciaId = :id AND neun = :neun")
    abstract suspend fun deleteCaseLink(id: Long, neun: String)

    @Query(
        """
        SELECT s.* FROM sentencias s JOIN sentencia_cases l ON l.sentenciaId = s.id
        WHERE l.neun = :neun ORDER BY s.fecha DESC, s.id DESC
        """,
    )
    abstract fun observeForCase(neun: String): Flow<List<SentenciaEntity>>
}
