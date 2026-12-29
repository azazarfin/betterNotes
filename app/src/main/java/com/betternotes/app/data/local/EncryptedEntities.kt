package com.betternotes.app.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Every note is stored purely as AES-256-GCM ciphertext in Room.
 * Titles, body blocks, folders, and PDF annotations never touch SQLite in plaintext.
 */
@Entity(tableName = "encrypted_notes")
data class EncryptedNoteEntity(
    @PrimaryKey val id: String,
    val ownerScope: String, // "local" or account userId
    val ciphertext: String,
    val iv: String,
    val syncVersion: Long,
    val isDeleted: Boolean,
    val isDirty: Boolean,
    val updatedAt: Long
)

@Entity(tableName = "encrypted_folders")
data class EncryptedFolderEntity(
    @PrimaryKey val id: String,
    val ownerScope: String,
    val ciphertext: String,
    val iv: String,
    val syncVersion: Long,
    val isDeleted: Boolean,
    val isDirty: Boolean,
    val updatedAt: Long
)

@Dao
interface EncryptedNoteDao {
    @Query("SELECT * FROM encrypted_notes WHERE ownerScope = :scope AND isDeleted = 0 ORDER BY updatedAt DESC")
    fun observeByScope(scope: String): Flow<List<EncryptedNoteEntity>>

    @Query("SELECT * FROM encrypted_notes WHERE ownerScope = :scope")
    suspend fun getAllByScope(scope: String): List<EncryptedNoteEntity>

    @Query("SELECT * FROM encrypted_notes WHERE ownerScope = :scope AND isDirty = 1")
    suspend fun getDirtyByScope(scope: String): List<EncryptedNoteEntity>

    @Query("SELECT * FROM encrypted_notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): EncryptedNoteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EncryptedNoteEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<EncryptedNoteEntity>)

    @Query("UPDATE encrypted_notes SET isDirty = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    @Query("DELETE FROM encrypted_notes WHERE ownerScope = :scope")
    suspend fun deleteAllByScope(scope: String)

    @Query("DELETE FROM encrypted_notes WHERE id = :id")
    suspend fun hardDelete(id: String)
}

@Dao
interface EncryptedFolderDao {
    @Query("SELECT * FROM encrypted_folders WHERE ownerScope = :scope AND isDeleted = 0 ORDER BY updatedAt ASC")
    fun observeByScope(scope: String): Flow<List<EncryptedFolderEntity>>

    @Query("SELECT * FROM encrypted_folders WHERE ownerScope = :scope")
    suspend fun getAllByScope(scope: String): List<EncryptedFolderEntity>

    @Query("SELECT * FROM encrypted_folders WHERE ownerScope = :scope AND isDirty = 1")
    suspend fun getDirtyByScope(scope: String): List<EncryptedFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EncryptedFolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<EncryptedFolderEntity>)

    @Query("UPDATE encrypted_folders SET isDirty = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)

    @Query("DELETE FROM encrypted_folders WHERE ownerScope = :scope")
    suspend fun deleteAllByScope(scope: String)
}

@Database(
    entities = [EncryptedNoteEntity::class, EncryptedFolderEntity::class],
    version = 1,
    exportSchema = false
)
abstract class BetterNotesDatabase : RoomDatabase() {
    abstract fun noteDao(): EncryptedNoteDao
    abstract fun folderDao(): EncryptedFolderDao
}
