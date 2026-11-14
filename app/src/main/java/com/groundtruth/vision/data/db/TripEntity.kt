package com.groundtruth.vision.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "trips")
data class TripEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val startTime: Long,
    val endTime: Long? = null,
    val distanceKm: Double = 0.0,
    val isActive: Boolean = true,
    val sourceType: String = "ANDROID_CAMERA"
)
