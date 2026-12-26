package com.example.core.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SananDao {

    // Messages
    @Query("SELECT * FROM messages ORDER BY timestamp ASC")
    fun observeMessages(): Flow<List<ChatMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(entity: ChatMessageEntity): Long

    @Query("UPDATE messages SET text = :text, source = :source WHERE id = :id")
    suspend fun updateMessage(id: Long, text: String, source: String)

    @Query("DELETE FROM messages")
    suspend fun clearMessages()

    // Notes
    @Query("SELECT * FROM notes ORDER BY isDone ASC, createdAt DESC")
    fun observeNotes(): Flow<List<NoteEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNote(entity: NoteEntity): Long

    @Query("UPDATE notes SET isDone = :isDone WHERE id = :id")
    suspend fun setNoteDone(id: Long, isDone: Boolean)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNoteById(id: Long)

    @Query("DELETE FROM notes")
    suspend fun clearNotes()

    // Privacy Audit
    @Query("SELECT * FROM privacy_audit ORDER BY timestamp DESC LIMIT 100")
    fun observeAuditLog(): Flow<List<PrivacyAuditEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAuditEntry(entity: PrivacyAuditEntity): Long

    @Query("DELETE FROM privacy_audit")
    suspend fun clearAuditLog()
}
