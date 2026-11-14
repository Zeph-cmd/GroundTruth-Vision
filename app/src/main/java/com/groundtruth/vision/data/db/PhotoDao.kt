package com.groundtruth.vision.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    @Insert
    suspend fun insert(photo: PhotoEntity): Long

    @Query("SELECT COUNT(*) FROM photos WHERE tripId = :tripId")
    fun observePhotoCountForTrip(tripId: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE isManual = 1")
    fun observeManualPhotoCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE synced = 0 AND isManual = 0")
    fun observeUnsyncedTripCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE synced = 0 AND isManual = 1")
    fun observeUnsyncedManualCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE isManual = 0")
    fun observeTotalTripPhotoCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE timestamp >= :since")
    fun observePhotoCountSince(since: Long): Flow<Int>

    @Query("UPDATE photos SET synced = 1 WHERE synced = 0 AND isManual = 0")
    suspend fun markAllTripAsSynced(): Int

    @Query("UPDATE photos SET synced = 1 WHERE synced = 0 AND isManual = 1")
    suspend fun markAllManualAsSynced(): Int

    @Query("SELECT * FROM photos WHERE tripId = :tripId ORDER BY timestamp ASC")
    suspend fun getPhotosForTrip(tripId: Long): List<PhotoEntity>
}
