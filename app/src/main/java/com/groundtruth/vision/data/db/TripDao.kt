package com.groundtruth.vision.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {
    @Insert
    suspend fun insert(trip: TripEntity): Long

    @Update
    suspend fun update(trip: TripEntity)

    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun getTripById(id: Long): TripEntity?

    @Query("SELECT * FROM trips WHERE isActive = 1 AND sourceType != 'EXTERNAL_UPLOAD' LIMIT 1")
    suspend fun getActiveTrip(): TripEntity?

    @Query("SELECT * FROM trips WHERE isActive = 1 AND sourceType = 'EXTERNAL_UPLOAD' LIMIT 1")
    suspend fun getActiveManualBatch(): TripEntity?

    @Query("SELECT * FROM trips WHERE isActive = 1 AND sourceType != 'EXTERNAL_UPLOAD' LIMIT 1")
    fun observeActiveTrip(): Flow<TripEntity?>

    @Query("SELECT * FROM trips WHERE isActive = 1 AND sourceType = 'EXTERNAL_UPLOAD' LIMIT 1")
    fun observeActiveManualBatch(): Flow<TripEntity?>

    @Query("SELECT * FROM trips ORDER BY startTime DESC")
    fun observeAllTrips(): Flow<List<TripEntity>>

    @Query("SELECT COUNT(*) FROM trips")
    fun observeTripCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM trips WHERE sourceType = 'EXTERNAL_UPLOAD'")
    fun observeManualBatchCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM trips WHERE sourceType != 'EXTERNAL_UPLOAD'")
    fun observeTripMetricCount(): Flow<Int>

    @Query("UPDATE trips SET isActive = 0, endTime = :endTime WHERE id = :tripId")
    suspend fun endTrip(tripId: Long, endTime: Long)

    @Query("UPDATE trips SET distanceKm = :distanceKm WHERE id = :tripId")
    suspend fun updateDistance(tripId: Long, distanceKm: Double)
}
