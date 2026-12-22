package com.example.data

import android.content.Context
import com.example.util.QrCodeEngine
import kotlinx.coroutines.flow.Flow

class QrRepository(private val dao: QrEntryDao) {
    val allEntries: Flow<List<QrEntryEntity>> = dao.observeAll()

    suspend fun recordScanned(content: String, batchTitle: String = ""): Long {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return -1L
        return dao.insert(
            QrEntryEntity(
                content = trimmed,
                entryType = QrEntryType.SCANNED,
                payloadFormat = QrCodeEngine.detectPayloadType(trimmed),
                timestamp = System.currentTimeMillis(),
                batchTitle = batchTitle.trim()
            )
        )
    }

    suspend fun recordCreated(content: String): Long {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return -1L
        return dao.insert(
            QrEntryEntity(
                content = trimmed,
                entryType = QrEntryType.CREATED,
                payloadFormat = QrCodeEngine.detectPayloadType(trimmed),
                timestamp = System.currentTimeMillis()
            )
        )
    }

    suspend fun togglePin(id: Long, currentPinned: Boolean) {
        dao.setPinned(id, !currentPinned)
    }

    suspend fun deleteById(id: Long) {
        dao.deleteById(id)
    }

    suspend fun clearAll() {
        dao.deleteAll()
    }

    companion object {
        fun from(context: Context): QrRepository {
            return QrRepository(AppDatabase.getInstance(context).qrEntryDao())
        }
    }
}
