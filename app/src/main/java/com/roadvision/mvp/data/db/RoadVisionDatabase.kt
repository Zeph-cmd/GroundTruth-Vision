package com.roadvision.mvp.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [TripEntity::class, PhotoEntity::class],
    version = 3,
    exportSchema = false
)
abstract class RoadVisionDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun photoDao(): PhotoDao
}
