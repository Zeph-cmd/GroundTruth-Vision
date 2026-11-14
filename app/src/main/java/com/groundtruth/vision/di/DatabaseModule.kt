package com.groundtruth.vision.di

import android.content.Context
import androidx.room.Room
import com.groundtruth.vision.data.db.PhotoDao
import com.groundtruth.vision.data.db.GroundTruthDatabase
import com.groundtruth.vision.data.db.TripDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): GroundTruthDatabase {
        return Room.databaseBuilder(
            context,
            GroundTruthDatabase::class.java,
            "groundtruth.db"
        ).fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideTripDao(database: GroundTruthDatabase): TripDao {
        return database.tripDao()
    }

    @Provides
    fun providePhotoDao(database: GroundTruthDatabase): PhotoDao {
        return database.photoDao()
    }
}
