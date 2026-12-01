package com.example.pocketscanner.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanDao {
    @Query(
        """
        SELECT d.id AS id, d.name AS name, d.updatedAt AS updatedAt,
          (SELECT COUNT(*) FROM PageEntity p WHERE p.docId = d.id) AS pageCount,
          (SELECT p.id FROM PageEntity p WHERE p.docId = d.id ORDER BY p.position LIMIT 1) AS firstPageId,
          (SELECT p.version FROM PageEntity p WHERE p.docId = d.id ORDER BY p.position LIMIT 1) AS firstPageVersion
        FROM DocumentEntity d WHERE d.isDraft = 0 ORDER BY d.updatedAt DESC
        """
    )
    fun observeDocuments(): Flow<List<DocumentSummary>>

    @Query("SELECT * FROM DocumentEntity WHERE id = :id")
    fun observeDocument(id: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM DocumentEntity WHERE id = :id")
    suspend fun document(id: String): DocumentEntity?

    @Query("SELECT * FROM DocumentEntity WHERE isDraft = 1 ORDER BY updatedAt DESC LIMIT 1")
    fun observeDraft(): Flow<DocumentEntity?>

    @Query("SELECT * FROM DocumentEntity WHERE isDraft = 1")
    suspend fun drafts(): List<DocumentEntity>

    @Insert
    suspend fun insertDocument(doc: DocumentEntity)

    @Update
    suspend fun updateDocument(doc: DocumentEntity)

    @Query("DELETE FROM DocumentEntity WHERE id = :id")
    suspend fun deleteDocument(id: String)

    @Query("SELECT * FROM PageEntity WHERE docId = :docId ORDER BY position")
    fun observePages(docId: String): Flow<List<PageEntity>>

    @Query("SELECT * FROM PageEntity WHERE docId = :docId ORDER BY position")
    suspend fun pages(docId: String): List<PageEntity>

    @Query("SELECT * FROM PageEntity WHERE id = :id")
    suspend fun page(id: String): PageEntity?

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM PageEntity WHERE docId = :docId")
    suspend fun nextPosition(docId: String): Int

    @Insert
    suspend fun insertPage(page: PageEntity)

    @Update
    suspend fun updatePage(page: PageEntity)

    @Query("DELETE FROM PageEntity WHERE id = :id")
    suspend fun deletePage(id: String)

    @Query("UPDATE PageEntity SET position = :position WHERE id = :id")
    suspend fun setPosition(id: String, position: Int)

    @Query("UPDATE DocumentEntity SET updatedAt = :t WHERE id = :id")
    suspend fun touch(id: String, t: Long)

    @Query("UPDATE DocumentEntity SET name = :name, updatedAt = :t WHERE id = :id")
    suspend fun rename(id: String, name: String, t: Long)
}

@Database(entities = [DocumentEntity::class, PageEntity::class], version = 1, exportSchema = true)
abstract class ScanDatabase : RoomDatabase() {
    abstract fun dao(): ScanDao
}
