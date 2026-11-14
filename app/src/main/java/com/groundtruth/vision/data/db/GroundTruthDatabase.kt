package com.groundtruth.vision.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [TripEntity::class, PhotoEntity::class],
    version = 4,
    exportSchema = false
)
abstract class GroundTruthDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun photoDao(): PhotoDao
}
