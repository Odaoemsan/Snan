package com.example.core.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "messages")
data class ChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val text: String,
    val source: String,
    val timestamp: Long
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val content: String,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "privacy_audit")
data class PrivacyAuditEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val category: String,
    val detail: String,
    val isCloudCall: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)
