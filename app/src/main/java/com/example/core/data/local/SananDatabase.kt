package com.example.core.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ChatMessageEntity::class,
        NoteEntity::class,
        PrivacyAuditEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SananDatabase : RoomDatabase() {
    abstract fun sananDao(): SananDao

    companion object {
        @Volatile
        private var instance: SananDatabase? = null

        fun getInstance(context: Context): SananDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SananDatabase::class.java,
                    "sanan_local_vault.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
