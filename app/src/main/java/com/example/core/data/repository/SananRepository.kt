package com.example.core.data.repository

import com.example.core.data.local.ChatMessageEntity
import com.example.core.data.local.NoteEntity
import com.example.core.data.local.PrivacyAuditEntity
import com.example.core.data.local.SananDao
import com.example.core.model.ChatMessage
import com.example.core.model.MessageSender
import com.example.core.model.NoteItem
import com.example.core.model.PrivacyAuditEntry
import com.example.core.model.ProcessingSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SananRepository(private val dao: SananDao) {

    val messages: Flow<List<ChatMessage>> = dao.observeMessages().map { list ->
        list.map { entity ->
            ChatMessage(
                id = entity.id,
                sender = runCatching { MessageSender.valueOf(entity.sender) }
                    .getOrDefault(MessageSender.SANAN),
                text = entity.text,
                source = runCatching { ProcessingSource.valueOf(entity.source) }
                    .getOrDefault(ProcessingSource.LOCAL_OFFLINE),
                timestamp = entity.timestamp
            )
        }
    }

    val notes: Flow<List<NoteItem>> = dao.observeNotes().map { list ->
        list.map {
            NoteItem(
                id = it.id,
                content = it.content,
                isDone = it.isDone,
                createdAt = it.createdAt
            )
        }
    }

    val auditLog: Flow<List<PrivacyAuditEntry>> = dao.observeAuditLog().map { list ->
        list.map {
            PrivacyAuditEntry(
                id = it.id,
                category = it.category,
                detail = it.detail,
                isCloudCall = it.isCloudCall,
                timestamp = it.timestamp
            )
        }
    }

    suspend fun addMessage(
        sender: MessageSender,
        text: String,
        source: ProcessingSource
    ): Long {
        return dao.insertMessage(
            ChatMessageEntity(
                sender = sender.name,
                text = text,
                source = source.name,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateMessage(id: Long, text: String, source: ProcessingSource) {
        dao.updateMessage(id = id, text = text, source = source.name)
    }

    suspend fun addNote(content: String): Long {
        return dao.insertNote(NoteEntity(content = content.trim()))
    }

    suspend fun toggleNoteDone(id: Long, isDone: Boolean) {
        dao.setNoteDone(id, isDone)
    }

    suspend fun deleteNote(id: Long) {
        dao.deleteNoteById(id)
    }

    suspend fun logAudit(category: String, detail: String, isCloudCall: Boolean = false) {
        dao.insertAuditEntry(
            PrivacyAuditEntity(
                category = category,
                detail = detail,
                isCloudCall = isCloudCall,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun clearAllUserData() {
        dao.clearMessages()
        dao.clearNotes()
        dao.clearAuditLog()
    }

    suspend fun clearConversationOnly() {
        dao.clearMessages()
    }

    suspend fun clearAuditOnly() {
        dao.clearAuditLog()
    }
}
