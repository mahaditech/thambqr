package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface QrEntryDao {
    @Query("SELECT * FROM qr_entries ORDER BY isPinned DESC, timestamp DESC")
    fun observeAll(): Flow<List<QrEntryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: QrEntryEntity): Long

    @Query("UPDATE qr_entries SET isPinned = :pinned WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM qr_entries WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM qr_entries")
    suspend fun deleteAll()
}
