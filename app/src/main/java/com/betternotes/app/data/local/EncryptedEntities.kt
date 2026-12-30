package com.betternotes.app.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * Every note is stored purely as AES-256-GCM ciphertext in Room.
 * Titles, body blocks, folders, and PDF annotations never touch SQLite in plaintext.
 */
@Entity(
    tableName = "encrypted_notes",
    indices = [
        Index(value = ["ownerScope", "isDeleted", "updatedAt"], name = "idx_enc_notes_scope_deleted_updated"),
        Index(value = ["ownerScope", "isDirty"], name = "idx_enc_notes_scope_dirty")
    ]
)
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

@Entity(
    tableName = "encrypted_folders",
    indices = [
        Index(value = ["ownerScope", "isDeleted", "updatedAt"], name = "idx_enc_folders_scope_deleted_updated"),
        Index(value = ["ownerScope", "isDirty"], name = "idx_enc_folders_scope_dirty")
    ]
)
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

    /**
     * Clears `isDirty` ONLY if `syncVersion` still matches the version that was uploaded,
     * preventing newer local edits made while a sync request was in flight from being lost.
     */
    @Query("UPDATE encrypted_notes SET isDirty = 0 WHERE id = :id AND syncVersion = :syncVersion")
    suspend fun markSyncedIfVersion(id: String, syncVersion: Long)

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

    @Query("SELECT * FROM encrypted_folders WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): EncryptedFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: EncryptedFolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<EncryptedFolderEntity>)

    @Query("UPDATE encrypted_folders SET isDirty = 0 WHERE id = :id AND syncVersion = :syncVersion")
    suspend fun markSyncedIfVersion(id: String, syncVersion: Long)

    @Query("DELETE FROM encrypted_folders WHERE ownerScope = :scope")
    suspend fun deleteAllByScope(scope: String)
}

@Database(
    entities = [EncryptedNoteEntity::class, EncryptedFolderEntity::class],
    version = 2,
    exportSchema = false
)
abstract class BetterNotesDatabase : RoomDatabase() {
    abstract fun noteDao(): EncryptedNoteDao
    abstract fun folderDao(): EncryptedFolderDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_enc_notes_scope_deleted_updated " +
                        "ON encrypted_notes(ownerScope, isDeleted, updatedAt)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_enc_notes_scope_dirty " +
                        "ON encrypted_notes(ownerScope, isDirty)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_enc_folders_scope_deleted_updated " +
                        "ON encrypted_folders(ownerScope, isDeleted, updatedAt)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_enc_folders_scope_dirty " +
                        "ON encrypted_folders(ownerScope, isDirty)"
                )
            }
        }
    }
}
