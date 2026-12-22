package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

object QrEntryType {
    const val SCANNED = "SCANNED"
    const val CREATED = "CREATED"
}

@Entity(tableName = "qr_entries")
data class QrEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val content: String,
    val entryType: String,
    val payloadFormat: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isPinned: Boolean = false,
    val batchTitle: String = ""
)
