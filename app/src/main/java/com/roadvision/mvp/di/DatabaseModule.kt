package com.roadvision.mvp.di

import android.content.Context
import androidx.room.Room
import com.roadvision.mvp.data.db.PhotoDao
import com.roadvision.mvp.data.db.RoadVisionDatabase
import com.roadvision.mvp.data.db.TripDao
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
    fun provideDatabase(@ApplicationContext context: Context): RoadVisionDatabase {
        return Room.databaseBuilder(
            context,
            RoadVisionDatabase::class.java,
            "roadvision.db"
        ).fallbackToDestructiveMigration()
            .build()
    }

    @Provides
    fun provideTripDao(database: RoadVisionDatabase): TripDao {
        return database.tripDao()
    }

    @Provides
    fun providePhotoDao(database: RoadVisionDatabase): PhotoDao {
        return database.photoDao()
    }
}
